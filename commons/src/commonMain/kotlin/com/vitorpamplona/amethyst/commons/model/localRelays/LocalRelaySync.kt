/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.amethyst.commons.model.localRelays

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.relayClient.LocalRelayCopyClient
import com.vitorpamplona.amethyst.commons.util.ConcurrentSet
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllPages
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropySyncOrFetch
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthenticator
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.store.IdAndTime
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.fetchAndIncrement

/**
 * Copies the account's data from its own relays to its local relays:
 *
 *  - from the outbox relays (NIP-65 write + private storage): everything the account authored,
 *  - from the inbox relays (NIP-65 read): everything that tags the account,
 *  - from the DM relays (kind 10050): the gift wraps and NIP-04 DMs addressed to the account.
 *
 * Each source relay is reconciled with NIP-77 against what the local relay already holds, so a
 * later sync only downloads what is missing; a source without NIP-77 is paged over REQ instead
 * (the local relay drops the copies it already has). What the local relay holds is read from it
 * first, with the same filters, so no local store is needed. An event that one source already
 * delivered is not downloaded again from another.
 *
 * Runs on a side client from [clientBuilder], so the history does not land in the in-memory
 * cache. [authenticate] answers NIP-42 on it as the account.
 */
@OptIn(ExperimentalAtomicApi::class)
class LocalRelaySync(
    private val pubKey: HexKey,
    private val localRelays: () -> Set<NormalizedRelayUrl>,
    private val outboxRelays: () -> Set<NormalizedRelayUrl>,
    private val inboxRelays: () -> Set<NormalizedRelayUrl>,
    private val dmRelays: () -> Set<NormalizedRelayUrl>,
    private val blockedRelays: () -> Set<NormalizedRelayUrl>,
    private val clientBuilder: (() -> INostrClient)?,
    private val authenticate: ((INostrClient, CoroutineScope) -> RelayAuthenticator)?,
    private val scope: CoroutineScope,
) {
    enum class Source { OUTBOX, INBOX, DM }

    @Immutable
    sealed interface RelayStatus {
        data object Waiting : RelayStatus

        data object Syncing : RelayStatus

        /** [paged] when the relay had no NIP-77 and was paged over REQ. */
        data class Done(
            val paged: Boolean,
        ) : RelayStatus

        data class Failed(
            val message: String,
        ) : RelayStatus
    }

    /** One source relay copied into one local relay, for one [source] filter. */
    @Immutable
    data class RelayProgress(
        val relay: NormalizedRelayUrl,
        val target: NormalizedRelayUrl,
        val source: Source,
        val status: RelayStatus = RelayStatus.Waiting,
        val downloaded: Int = 0,
    )

    @Immutable
    sealed interface State {
        /** Nothing ran yet in this session. */
        data object Idle : State

        data class Running(
            val startedAt: Long,
            val relays: List<RelayProgress>,
        ) : State {
            val downloaded = relays.sumOf { it.downloaded }
            val finishedRelays = relays.count { it.status is RelayStatus.Done || it.status is RelayStatus.Failed }
        }

        data class Finished(
            val startedAt: Long,
            val finishedAt: Long,
            val relays: List<RelayProgress>,
        ) : State {
            val downloaded = relays.sumOf { it.downloaded }
            val failedRelays = relays.count { it.status is RelayStatus.Failed }
        }

        data class Failed(
            val at: Long,
            val reason: Reason,
            val detail: String? = null,
        ) : State
    }

    enum class Reason {
        /** No local relay is configured. */
        NO_LOCAL_RELAY,

        /** No outbox, inbox or DM relay to copy from. */
        NO_SOURCE_RELAYS,

        /** The app was built without side clients. */
        UNAVAILABLE,

        /** Every local relay refused or could not be reached. */
        LOCAL_RELAY_UNREACHABLE,

        CANCELLED,
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    // Swapped atomically: Sync now (main thread), a new local relay and the periodic check (IO)
    // can all ask at once, and only one of them may start a run.
    private val job = AtomicReference<Job?>(null)

    /**
     * When the last run that reached its end finished, epoch seconds; 0 if none did. Written by the
     * run (IO), read by the worker, the periodic check and the screens.
     */
    @Volatile
    var lastFinishedAt: Long = 0
        private set

    val isRunning get() = job.load()?.isLive() == true

    /**
     * Running, or swapped in and about to start: [start] puts a LAZY job in [job] before starting it,
     * and a LAZY job is not [Job.isActive] until then. A caller that took that for "none running"
     * would swap in and start a second run. A cancelled one being torn down is not live.
     */
    private fun Job.isLive() = isActive || !(isCompleted || isCancelled)

    /** Per-row event counts, written once per event and published to [state] a few times a second. */
    private val counters = HashMap<RowKey, AtomicInt>()

    private data class RowKey(
        val relay: NormalizedRelayUrl,
        val target: NormalizedRelayUrl,
        val source: Source,
    )

    /** Starts a sync unless one is running. */
    fun syncNow() {
        start()
    }

    fun cancel() {
        job.load()?.cancel()
    }

    /** The running sync, or a new one when none is. */
    private fun start(): Job {
        while (true) {
            val current = job.load()
            if (current != null && current.isLive()) return current
            val next = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) { run() }
            if (job.compareAndSet(current, next)) {
                next.start()
                return next
            }
            next.cancel()
        }
    }

    /**
     * Runs a sync if a local relay is configured and the last one finished more than
     * [maxAgeSecs] ago, and waits for it (or for the one already running).
     */
    suspend fun syncIfStale(maxAgeSecs: Long = STALE_AFTER_SECS) {
        if (localRelays().isEmpty()) return
        val running = job.load()
        if (running != null && running.isLive()) {
            running.join()
            return
        }
        if (TimeUtils.now() - lastFinishedAt < maxAgeSecs) return
        start().join()
    }

    private fun filterFor(source: Source): Filter =
        when (source) {
            Source.OUTBOX -> Filter(authors = listOf(pubKey))
            Source.INBOX -> Filter(tags = mapOf("p" to listOf(pubKey)))
            Source.DM -> Filter(kinds = listOf(GiftWrapEvent.KIND, EncryptedDmEvent.KIND), tags = mapOf("p" to listOf(pubKey)))
        }

    /** The source relays per filter, never a local or blocked relay. */
    fun plan(): Map<Source, Set<NormalizedRelayUrl>> {
        val skip = localRelays() + blockedRelays()
        return mapOf(
            Source.OUTBOX to outboxRelays() - skip,
            Source.INBOX to inboxRelays() - skip,
            Source.DM to dmRelays() - skip,
        ).filterValues { it.isNotEmpty() }
    }

    private suspend fun run() {
        val startedAt = TimeUtils.now()
        val targets = localRelays() - blockedRelays()
        val builder = clientBuilder
        val plan = plan()

        when {
            builder == null -> return fail(Reason.UNAVAILABLE)
            targets.isEmpty() -> return fail(Reason.NO_LOCAL_RELAY)
            plan.isEmpty() -> return fail(Reason.NO_SOURCE_RELAYS)
        }

        val initial =
            targets.flatMap { target ->
                plan.flatMap { (source, relays) -> relays.map { RelayProgress(it, target, source) } }
            }
        counters.clear()
        initial.forEach { counters[RowKey(it.relay, it.target, it.source)] = AtomicInt(0) }
        _state.value = State.Running(startedAt, initial)

        val client = builder()
        val authScope = CoroutineScope(scope.coroutineContext + Job(scope.coroutineContext[Job]))
        val auth = authenticate?.invoke(client, authScope)
        // One state per event would rebuild every row and redraw the screen thousands of times a
        // second on a big sync: the counts reach the screen a few times a second instead.
        val ticker =
            scope.launch {
                while (true) {
                    delay(PROGRESS_MS)
                    publishCounts()
                }
            }
        try {
            client.connect()
            var reachedAnyTarget = false
            for (target in targets) {
                if (syncInto(client, target, plan)) reachedAnyTarget = true
            }
            awaitPublishes(client, targets)
            ticker.cancel()
            publishCounts()

            val finishedAt = TimeUtils.now()
            val relays = (_state.value as? State.Running)?.relays ?: initial
            if (!reachedAnyTarget) {
                fail(Reason.LOCAL_RELAY_UNREACHABLE, targets.joinToString { it.url })
            } else {
                lastFinishedAt = finishedAt
                _state.value = State.Finished(startedAt, finishedAt, relays)
            }
        } catch (e: CancellationException) {
            _state.value = State.Failed(TimeUtils.now(), Reason.CANCELLED)
            throw e
        } finally {
            ticker.cancel()
            auth?.destroy()
            authScope.coroutineContext[Job]?.cancel()
            client.close()
        }
    }

    /**
     * Copies every planned source into [target]. False when [target] could not be read, so
     * nothing was copied to it.
     */
    private suspend fun syncInto(
        client: INostrClient,
        target: NormalizedRelayUrl,
        plan: Map<Source, Set<NormalizedRelayUrl>>,
    ): Boolean {
        // What the local relay already has, per filter. The local relay is on this device or
        // network, so paging its copy of the account's data is cheap.
        val haves = mutableMapOf<Source, List<IdAndTime>>()
        for (source in plan.keys) {
            val entries = ArrayList<IdAndTime>()
            val result =
                client.fetchAllPages(target, listOf(filterFor(source)), idleTimeoutMs = LOCAL_TIMEOUT_MS) {
                    entries.add(IdAndTime(it.createdAt, it.id))
                }
            if (result.end == PagedFetchResult.End.CANNOT_CONNECT || result.end == PagedFetchResult.End.AUTH_REQUIRED) {
                Log.w(TAG) { "Could not read ${target.url} (${result.end}): ${result.message}" }
                markTarget(target, RelayStatus.Failed(result.message ?: result.end.name))
                return false
            }
            haves[source] = entries
        }

        // Ids already on the local relay: never copied again. A paged source (no NIP-77) sends
        // them anyway, so they are dropped on arrival instead of rewritten and counted.
        val onTarget = HashSet<HexKey>()
        haves.values.forEach { list -> list.forEach { onTarget.add(it.id) } }
        // Ids a source is downloading in this run: the other NIP-77 sources skip them. Held only
        // while that source runs; what it did not deliver is released for the others when it ends.
        val claimed = ConcurrentSet<HexKey>()
        // Ids copied in this run, by any source: each is written once.
        val copied = ConcurrentSet<HexKey>()

        val permits = Semaphore(MAX_CONCURRENT_SOURCES)
        coroutineScope {
            plan
                .flatMap { (source, relays) -> relays.map { source to it } }
                .map { (source, relay) ->
                    async {
                        permits.withPermit {
                            syncOne(client, relay, target, source, haves[source].orEmpty(), onTarget, claimed, copied)
                        }
                    }
                }.awaitAll()
        }
        return true
    }

    private suspend fun syncOne(
        client: INostrClient,
        relay: NormalizedRelayUrl,
        target: NormalizedRelayUrl,
        source: Source,
        localEntries: List<IdAndTime>,
        onTarget: Set<HexKey>,
        claimed: ConcurrentSet<HexKey>,
        copied: ConcurrentSet<HexKey>,
    ) {
        // What this source claimed: released at the end unless it arrived, so a source that
        // failed or idled out does not keep the others from fetching those ids.
        val mine = ConcurrentSet<HexKey>()
        val counter = counters[RowKey(relay, target, source)]
        update(relay, target, source) { it.copy(status = RelayStatus.Syncing) }
        try {
            val result =
                client.negentropySyncOrFetch(
                    relay = relay,
                    filter = filterFor(source),
                    idleTimeoutMs = SOURCE_TIMEOUT_MS,
                    localEntries = localEntries,
                    wantId = { id -> id !in onTarget && claimed.add(id) && mine.add(id) },
                ) { event ->
                    if (event.id !in onTarget && copied.add(event.id) && copy(client, event, target)) {
                        val n = counter?.fetchAndIncrement() ?: 0
                        if (n % BACKPRESSURE_EVERY == 0) awaitRoom(client, target)
                    }
                }
            update(relay, target, source) { it.copy(status = RelayStatus.Done(paged = result.pagedFallback)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Sync of ${relay.url} into ${target.url} failed", e)
            update(relay, target, source) { it.copy(status = RelayStatus.Failed(e.message ?: e::class.simpleName ?: "error")) }
        } finally {
            mine.snapshot().forEach { if (it !in copied) claimed.remove(it) }
        }
    }

    private fun copy(
        client: INostrClient,
        event: Event,
        target: NormalizedRelayUrl,
    ): Boolean {
        if (LocalRelayCopyClient.isEphemeral(event.kind)) return false
        client.publish(event, setOf(target))
        return true
    }

    /**
     * Holds the download while the local relay is behind: a source can send events faster than
     * the local relay stores them, and each one waits in the client's outbox until acknowledged.
     * Bounded, so a local relay that stops answering cannot hold the sync forever.
     */
    private suspend fun awaitRoom(
        client: INostrClient,
        target: NormalizedRelayUrl,
    ) {
        withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
            while (client.activeOutboxCache(target).size > MAX_PENDING_PUBLISHES) delay(DRAIN_POLL_MS)
        }
    }

    /** Copies the per-row counters into [state], when any changed. */
    private fun publishCounts() {
        _state.update { state ->
            if (state !is State.Running) return@update state
            var changed = false
            val relays =
                state.relays.map {
                    val n = counters[RowKey(it.relay, it.target, it.source)]?.load() ?: it.downloaded
                    if (n != it.downloaded) {
                        changed = true
                        it.copy(downloaded = n)
                    } else {
                        it
                    }
                }
            if (changed) state.copy(relays = relays) else state
        }
    }

    /** Waits, bounded, for the local relays to acknowledge what was sent to them. */
    private suspend fun awaitPublishes(
        client: INostrClient,
        targets: Set<NormalizedRelayUrl>,
    ) {
        withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
            while (targets.any { client.activeOutboxCache(it).isNotEmpty() }) {
                delay(DRAIN_POLL_MS)
            }
        }
    }

    private fun markTarget(
        target: NormalizedRelayUrl,
        status: RelayStatus,
    ) {
        _state.update { state ->
            if (state is State.Running) {
                state.copy(relays = state.relays.map { if (it.target == target) it.copy(status = status) else it })
            } else {
                state
            }
        }
    }

    private fun update(
        relay: NormalizedRelayUrl,
        target: NormalizedRelayUrl,
        source: Source,
        change: (RelayProgress) -> RelayProgress,
    ) {
        _state.update { state ->
            if (state is State.Running) {
                state.copy(
                    relays =
                        state.relays.map {
                            if (it.relay == relay && it.target == target && it.source == source) change(it) else it
                        },
                )
            } else {
                state
            }
        }
    }

    private fun fail(
        reason: Reason,
        detail: String? = null,
    ) {
        _state.value = State.Failed(TimeUtils.now(), reason, detail)
    }

    companion object {
        private const val TAG = "LocalRelaySync"

        /** Background syncs skip a run when the last one finished this recently. */
        const val STALE_AFTER_SECS = 6 * 60 * 60L

        const val MAX_CONCURRENT_SOURCES = 4
        const val LOCAL_TIMEOUT_MS = 15_000L
        const val SOURCE_TIMEOUT_MS = 30_000L
        const val DRAIN_POLL_MS = 200L
        const val PROGRESS_MS = 250L

        /** Copies in flight to one local relay before the download waits for it. */
        const val MAX_PENDING_PUBLISHES = 2_000
        const val BACKPRESSURE_EVERY = 250
    }
}
