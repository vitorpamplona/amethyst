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
package com.vitorpamplona.amethyst.commons.relays.eventsync

import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync.LiveSyncActivity.SourceRelayInfo
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.concurrent.ConcurrentMap
import com.vitorpamplona.quartz.utils.currentTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.coroutines.cancellation.CancellationException

/**
 * Relay Sync: copies the user's events across relays, through [EventCopier]:
 *  1. Downloads all events authored by the user and sends them to their outbox relays.
 *  2. Downloads all events that p-tag the user (non-DM) and sends them to their inbox relays.
 *  3. Downloads kind-4, kind-1059 and kind-21059 events that p-tag the user and sends them to DM relays.
 *
 * [start] runs that default over every relay in [relayDb]; [start] with a [CopySpec] runs a
 * narrower copy (chosen sources, targets per category, kinds, dates, NIP-77) through the same
 * state. Relay Move drives [copier] directly with its own state.
 *
 * Up to [EventCopier.MAX_CONCURRENT_RELAYS] relays are queried in parallel, each paginated on its
 * own (or reconciled over NIP-77 when [useNegentropy] is on). OK answers from destination relays
 * are attributed back to the source relay that contributed each event.
 *
 * Live activity is emitted via [liveActivity] so the UI can show a per-relay log of events
 * received and events accepted by destination relays.
 *
 * A sync that ends early, or that a relay did not answer to the end, leaves a [CopyCheckpoint]:
 * [resume] goes on from there, also after the app was closed.
 *
 * One per account, on its scope ([AccountEventSyncs]), so a sync outlives the screen that started it.
 */
@OptIn(ExperimentalAtomicApi::class)
@Stable
class EventSync(
    private val accountPubKey: HexKey,
    private val relayDb: () -> List<NormalizedRelayUrl>,
    private val outboxTargets: () -> Set<NormalizedRelayUrl>,
    private val inboxTargets: () -> Set<NormalizedRelayUrl>,
    private val dmTargets: () -> Set<NormalizedRelayUrl>,
    clientBuilder: () -> INostrClient,
    private val scope: CoroutineScope,
    /** Whether a relay's NIP-11 lists NIP-77; null when unknown (it is then tried). */
    nip77Hint: (NormalizedRelayUrl) -> Boolean? = { null },
    /** Where a sync that was cut short is kept; null keeps it in memory only, until the app closes. */
    private val checkpoints: CopyCheckpoints? = null,
    /** The copy engine. Relay Move and the Checkup's "Copy missing" run their own [CopySpec]s on it. */
    val copier: EventCopier = EventCopier(clientBuilder, nip77Hint),
) {
    companion object {
        /** Maximum number of relays queried at the same time. */
        const val MAX_CONCURRENT_RELAYS = EventCopier.MAX_CONCURRENT_RELAYS

        /** How long (ms) to wait for a single relay to reply per page before giving up. */
        const val RELAY_TIMEOUT_MS = EventCopier.RELAY_TIMEOUT_MS

        /** Maximum number of completed-relay entries kept in the activity log. */
        const val MAX_ACTIVITY_LOG = 5000

        /** How often a running sync writes down how far it got. */
        const val CHECKPOINT_MS = 10_000L
    }

    // -------------------------------------------------------------------------
    // Public state
    // -------------------------------------------------------------------------

    sealed class SyncState {
        object Idle : SyncState()

        data class Running(
            val relaysCompleted: MutableStateFlow<Int>,
            val totalRelays: MutableStateFlow<Int>,
            val eventsSent: MutableStateFlow<Int>,
            val eventsReceived: MutableStateFlow<Int>,
            val eventsAccepted: MutableStateFlow<Int>,
            val sinceFilter: Long? = null,
            val untilFilter: Long? = null,
            /** Reading a second time, for the relays that could not keep up or stopped answering. */
            val catchingUp: MutableStateFlow<Boolean> = MutableStateFlow(false),
        ) : SyncState() {
            constructor(relaysCompleted: Int, totalRelays: Int, eventsSent: Int, eventsReceived: Int, eventsAccepted: Int, sinceFilter: Long? = null, untilFilter: Long? = null) :
                this(
                    relaysCompleted = MutableStateFlow(relaysCompleted),
                    totalRelays = MutableStateFlow(totalRelays),
                    eventsSent = MutableStateFlow(eventsSent),
                    eventsReceived = MutableStateFlow(eventsReceived),
                    eventsAccepted = MutableStateFlow(eventsAccepted),
                    sinceFilter = sinceFilter,
                    untilFilter = untilFilter,
                )
        }

        data class Done(
            val totalEventsReceived: Int,
            val totalEventsSent: Int,
            val totalEventsAccepted: Int,
            val durationMs: Long,
            val sinceFilter: Long? = null,
            val untilFilter: Long? = null,
            /** It was stopped before it got to the end. */
            val interrupted: Boolean = false,
            /** Destinations that still lack events, because they stopped answering. */
            val missedTargets: Set<NormalizedRelayUrl> = emptySet(),
            /** Sources that stopped answering before they had sent everything. */
            val unfinishedSources: Set<NormalizedRelayUrl> = emptySet(),
            /** No relay could be reached, so nothing was read. */
            val isOffline: Boolean = false,
        ) : SyncState() {
            val isComplete: Boolean get() = !interrupted && !isOffline && missedTargets.isEmpty() && unfinishedSources.isEmpty()
        }

        data class Error(
            val message: String,
            val sinceFilter: Long? = null,
            val untilFilter: Long? = null,
        ) : SyncState()
    }

    /**
     * Per-relay activity snapshot emitted continuously while the sync runs.
     *
     * @param completedRelays  Last [MAX_ACTIVITY_LOG] relays that finished, sorted by most events
     *                         found (descending) so the most productive sources appear first.
     * @param outboxTargets  Relays receiving events authored by the user.
     * @param inboxTargets  Relays receiving events that mention the user.
     * @param dmTargets  Relays receiving DMs addressed to the user.
     */
    @Stable
    data class LiveSyncActivity(
        val runningRelays: Map<NormalizedRelayUrl, SourceRelayInfo> = emptyMap(),
        val completedRelays: Map<NormalizedRelayUrl, SourceRelayInfo> = emptyMap(),
        val outboxTargets: Map<NormalizedRelayUrl, DestinationRelayInfo> = emptyMap(),
        val inboxTargets: Map<NormalizedRelayUrl, DestinationRelayInfo> = emptyMap(),
        val dmTargets: Map<NormalizedRelayUrl, DestinationRelayInfo> = emptyMap(),
    ) {
        /** Sorted only when a screen asks: this class is copied twice per relay, and there can be thousands. */
        val sortedCompletedRelays: List<SourceRelayInfo> by lazy {
            // The counts still move while it sorts, so each relay is compared by the ones it had here.
            completedRelays.values
                .map { Triple(it, it.eventsFound.value, rank(it.status.value)) }
                .sortedWith(compareByDescending<Triple<SourceRelayInfo, Int, Int>> { it.second }.thenByDescending { it.third })
                .map { it.first }
        }

        // Among those that gave nothing, the ones that said why come first.
        private fun rank(status: ConnectionStatus) =
            when (status) {
                is ConnectionStatus.Stopped -> 2
                is ConnectionStatus.Completed -> 1
                else -> 0
            }

        constructor(
            runningRelays: List<SourceRelayInfo>,
            completedRelays: List<SourceRelayInfo>,
            outboxTargets: List<DestinationRelayInfo>,
            inboxTargets: List<DestinationRelayInfo>,
            dmTargets: List<DestinationRelayInfo>,
        ) : this(
            runningRelays.associateBy { it.relay },
            completedRelays.associateBy { it.relay },
            outboxTargets.associateBy { it.relay },
            inboxTargets.associateBy { it.relay },
            dmTargets.associateBy { it.relay },
        )

        sealed interface ConnectionStatus {
            object Connecting : ConnectionStatus

            object Querying : ConnectionStatus

            class Error(
                val msg: String,
            ) : ConnectionStatus

            /** It was reached, and stopped serving before the end. */
            class Stopped(
                val why: Why,
                /** Its own words, if it said something. */
                val msg: String?,
            ) : ConnectionStatus {
                enum class Why {
                    /** It went quiet. */
                    SILENT,

                    /** It ended the request itself: a rate limit, a policy, a filter it won't serve. */
                    CLOSED,

                    /** It wants a login the app could not or may not give. */
                    LOGIN,
                }
            }

            object Completed : ConnectionStatus
        }

        /**
         * @param eventsFound  Total events received from this relay across all pages.
         * @param eventsAccepted  Events from this relay that destination relays accepted as new
         *                        (OK true). Reflects the count at relay-completion time; late
         *                        OK responses may not be included.
         */
        @Stable
        data class SourceRelayInfo(
            val relay: NormalizedRelayUrl,
            val status: MutableStateFlow<ConnectionStatus>,
            val eventsFound: MutableStateFlow<Int>,
            val eventsAccepted: MutableStateFlow<Int>,
            val pageUntil: MutableStateFlow<Long?> = MutableStateFlow(null),
        ) {
            constructor(relay: NormalizedRelayUrl, status: ConnectionStatus, eventsFound: Int, eventsAccepted: Int, untilPage: Long? = null) :
                this(
                    relay = relay,
                    status = MutableStateFlow(status),
                    eventsFound = MutableStateFlow(eventsFound),
                    eventsAccepted = MutableStateFlow(eventsAccepted),
                    pageUntil = MutableStateFlow(untilPage),
                )
        }

        /**
         * @param relay  The destination relay URL.
         * @param eventsSent  Number of events sent to this relay.
         * @param eventsAccepted  Number of OK=true responses received from this relay.
         * @param state  Whether it keeps up with the sync.
         * @param refusals  The events it would not take. For the relay, not for this list of it.
         */
        @Stable
        data class DestinationRelayInfo(
            val relay: NormalizedRelayUrl,
            val eventsSent: MutableStateFlow<Int>,
            val eventsAccepted: MutableStateFlow<Int>,
            val state: MutableStateFlow<CopyTargetState> = MutableStateFlow(CopyTargetState.RECEIVING),
            val refusals: MutableStateFlow<CopyRefusals> = MutableStateFlow(CopyRefusals()),
        ) {
            constructor(
                relay: NormalizedRelayUrl,
                eventsSent: Int,
                eventsAccepted: Int,
                state: CopyTargetState = CopyTargetState.RECEIVING,
                refusals: CopyRefusals = CopyRefusals(),
            ) : this(relay, MutableStateFlow(eventsSent), MutableStateFlow(eventsAccepted), MutableStateFlow(state), MutableStateFlow(refusals))
        }
    }

    /** An event sent to targets that have not all answered yet. */
    private class InFlight(
        /** What it went out for, so a send or an OK is credited to the right destination section. */
        val categories: Set<CopyCategory>,
    ) {
        /** The source relay is credited once per event, on its first acceptance anywhere. */
        val creditedToSource = AtomicBoolean(false)
    }

    private val _syncState = MutableStateFlow<SyncState>(SyncState.Idle)
    val syncState: StateFlow<SyncState> = _syncState

    private val _liveActivity = MutableStateFlow(LiveSyncActivity())
    val liveActivity: StateFlow<LiveSyncActivity> = _liveActivity

    private val _checkpoint = MutableStateFlow<CopyCheckpoint?>(null)

    /** The last sync, when it left something to do. Null until [loadCheckpoint] for one of an earlier session. */
    val checkpoint: StateFlow<CopyCheckpoint?> = _checkpoint

    private val checkpointLock = Mutex()
    private var checkpointLoaded = false

    /** Looks for a sync an earlier session left unfinished. Only the first call reads the disk. */
    suspend fun loadCheckpoint(): CopyCheckpoint? =
        checkpointLock.withLock {
            if (!checkpointLoaded) {
                val stored = withContext(Dispatchers.IO) { checkpoints?.load() }
                checkpointLoaded = true
                if (stored?.spec?.pubKey == accountPubKey) _checkpoint.compareAndSet(null, stored)
            }
            _checkpoint.value
        }

    private suspend fun keep(checkpoint: CopyCheckpoint?) =
        checkpointLock.withLock {
            checkpointLoaded = true
            if (_checkpoint.value == checkpoint) return@withLock
            _checkpoint.value = checkpoint
            withContext(Dispatchers.IO) {
                if (checkpoint == null) checkpoints?.clear() else checkpoints?.save(checkpoint)
            }
        }

    private fun emitLiveSnapshot(
        runningRelays: Set<NormalizedRelayUrl> = emptySet(),
        completedRelays: Set<NormalizedRelayUrl> = emptySet(),
        liveOutboxTargets: Set<NormalizedRelayUrl> = emptySet(),
        liveInboxTargets: Set<NormalizedRelayUrl> = emptySet(),
        liveDmTargets: Set<NormalizedRelayUrl> = emptySet(),
    ) {
        _liveActivity.value =
            LiveSyncActivity(
                runningRelays =
                    runningRelays.associateWith {
                        SourceRelayInfo(
                            relay = it,
                            status = MutableStateFlow(LiveSyncActivity.ConnectionStatus.Connecting),
                            eventsFound = MutableStateFlow<Int>(0),
                            eventsAccepted = MutableStateFlow<Int>(0),
                        )
                    },
                completedRelays =
                    completedRelays.associateWith {
                        SourceRelayInfo(
                            relay = it,
                            status = MutableStateFlow(LiveSyncActivity.ConnectionStatus.Connecting),
                            eventsFound = MutableStateFlow<Int>(0),
                            eventsAccepted = MutableStateFlow<Int>(0),
                        )
                    },
                outboxTargets =
                    liveOutboxTargets.associateWith { relay ->
                        LiveSyncActivity.DestinationRelayInfo(
                            relay = relay,
                            eventsSent = MutableStateFlow<Int>(0),
                            eventsAccepted = MutableStateFlow<Int>(0),
                        )
                    },
                inboxTargets =
                    liveInboxTargets.associateWith { relay ->
                        LiveSyncActivity.DestinationRelayInfo(
                            relay = relay,
                            eventsSent = MutableStateFlow<Int>(0),
                            eventsAccepted = MutableStateFlow<Int>(0),
                        )
                    },
                dmTargets =
                    liveDmTargets.associateWith { relay ->
                        LiveSyncActivity.DestinationRelayInfo(
                            relay = relay,
                            eventsSent = MutableStateFlow<Int>(0),
                            eventsAccepted = MutableStateFlow<Int>(0),
                        )
                    },
            )
    }

    // -------------------------------------------------------------------------
    // Control functions
    // -------------------------------------------------------------------------

    /** The dates the next [start] covers. */
    val dates = MutableStateFlow<SyncDates>(SyncDates.ALL_TIME)

    /** Only these kinds, or every kind when null. */
    val kindsFilter = MutableStateFlow<List<Int>?>(null)

    /** Try NIP-77 with every source and target before paging (see [EventCopier]). */
    val useNegentropy = MutableStateFlow(false)

    // Started by one view model and maybe cancelled by another.
    @Volatile private var syncJob: Job? = null

    /** Set from a press of Start until the sync shows as running, which takes a moment on another thread. */
    private val starting = AtomicReference<Any?>(null)

    /** Runs [block], unless a sync is running or about to. */
    private fun launchSync(block: suspend () -> Unit): Boolean {
        val token = Any()
        if (!starting.compareAndSet(expectedValue = null, newValue = token)) return false
        if (_syncState.value is SyncState.Running) {
            starting.store(null)
            return false
        }
        syncJob =
            scope.launch(Dispatchers.IO) { block() }.also { job ->
                // It may have ended before it got to run.
                job.invokeOnCompletion { val _ = starting.compareAndSet(expectedValue = token, newValue = null) }
            }
        return true
    }

    /**
     * The default sync: every known relay to every outbox, inbox and DM relay of the account, for
     * [within]. False when one is running already.
     */
    fun start(within: SyncDates = dates.value): Boolean {
        val (since, until) = within.resolve()
        return launchSync { runSync(since, until) }
    }

    /** Runs a narrower copy ([CopySpec]'s own sources and targets) through this screen's state. */
    fun start(spec: CopySpec): Boolean = launchSync { runCopy(spec) }

    /** Goes on with the sync that was cut short; does nothing when there is none. */
    fun resume(): Boolean = launchSync { resumeSync() }

    fun cancel() {
        syncJob?.cancel()
    }

    /** [cancel], and waits until it is over, so that another one can start. */
    suspend fun stop() {
        syncJob?.cancelAndJoin()
    }

    /** A sync is running or about to. */
    val isUnderWay: Boolean get() = starting.load() != null || _syncState.value is SyncState.Running

    /** The spec [start] runs: today's Relay Sync, every known relay to every target. */
    fun defaultSpec(
        filterSince: Long? = null,
        filterUntil: Long? = null,
    ) = CopySpec(
        pubKey = accountPubKey,
        sources = relayDb(),
        targets = CopyTargets(authored = outboxTargets(), mentions = inboxTargets(), dms = dmTargets()),
        kinds = kindsFilter.value,
        since = filterSince,
        until = filterUntil,
        useNegentropy = useNegentropy.value,
    )

    // -------------------------------------------------------------------------
    // Sync logic
    // -------------------------------------------------------------------------
    suspend fun runSync(
        filterSince: Long? = null,
        filterUntil: Long? = null,
    ) = run(defaultSpec(filterSince, filterUntil), emptyMap(), followsLists = true)

    suspend fun runCopy(spec: CopySpec) = run(spec, emptyMap(), followsLists = false)

    suspend fun resumeSync() {
        val saved = loadCheckpoint() ?: return
        val spec =
            if (saved.followsLists) {
                saved.spec.copy(targets = CopyTargets(authored = outboxTargets(), mentions = inboxTargets(), dms = dmTargets()))
            } else {
                saved.spec
            }
        run(spec, saved.positionsFor(spec.targets), saved.followsLists)
    }

    private suspend fun run(
        spec: CopySpec,
        positions: Map<CopyLane, Long>,
        followsLists: Boolean,
    ) {
        val filterSince = spec.since
        val filterUntil = spec.until
        val startTime = currentTimeMillis()

        _liveActivity.value = LiveSyncActivity()

        if (spec.sources.isEmpty()) {
            _syncState.value =
                SyncState.Error("No known relays found. Browse some content first to discover relays.", filterSince, filterUntil)
            return
        }

        if (spec.targets.isEmpty()) {
            _syncState.value = SyncState.Error("No outbox, inbox, or DM relays configured.", filterSince, filterUntil)
            return
        }

        emitLiveSnapshot(
            emptySet(),
            emptySet(),
            spec.targets.authored,
            spec.targets.mentions,
            spec.targets.dms,
        )

        // Dropped once an event settles: a sync can forward hundreds of thousands of them.
        val inFlight = ConcurrentMap<HexKey, InFlight>()

        val runningState =
            SyncState.Running(
                relaysCompleted = 0,
                totalRelays = spec.sources.distinct().size,
                eventsSent = 0,
                eventsReceived = 0,
                eventsAccepted = 0,
                sinceFilter = filterSince,
                untilFilter = filterUntil,
            )

        fun destinations(category: CopyCategory): Map<NormalizedRelayUrl, LiveSyncActivity.DestinationRelayInfo> {
            val live = _liveActivity.value
            return when (category) {
                CopyCategory.AUTHORED -> live.outboxTargets
                CopyCategory.MENTIONS -> live.inboxTargets
                CopyCategory.DMS -> live.dmTargets
            }
        }

        // Why each source stopped, for the end of its reading: its other walk may still go through.
        val stopped = ConcurrentMap<NormalizedRelayUrl, LiveSyncActivity.ConnectionStatus.Stopped>()

        val observer =
            object : CopyObserver {
                override fun onSourceStart(relay: NormalizedRelayUrl) {
                    stopped.remove(relay)
                    _liveActivity.update {
                        // Read a second time, it goes on counting.
                        val info = it.completedRelays[relay] ?: SourceRelayInfo(relay, LiveSyncActivity.ConnectionStatus.Connecting, 0, 0)
                        it.copy(runningRelays = it.runningRelays + (relay to info), completedRelays = it.completedRelays - relay)
                    }
                    _liveActivity.value.runningRelays[relay]?.let {
                        it.status.value = LiveSyncActivity.ConnectionStatus.Connecting
                        it.pageUntil.value = null
                    }
                }

                override fun onSourceQuerying(relay: NormalizedRelayUrl) {
                    val currentStatus = _liveActivity.value.runningRelays[relay]?.status
                    if (currentStatus?.value != LiveSyncActivity.ConnectionStatus.Querying) {
                        currentStatus?.tryEmit(LiveSyncActivity.ConnectionStatus.Querying)
                    }
                }

                override fun onSourceError(
                    relay: NormalizedRelayUrl,
                    message: String,
                ) {
                    val currentStatus = _liveActivity.value.runningRelays[relay]?.status
                    if (currentStatus?.value !is LiveSyncActivity.ConnectionStatus.Error) {
                        currentStatus?.tryEmit(LiveSyncActivity.ConnectionStatus.Error(message))
                    }
                }

                override fun onSourceStopped(
                    source: NormalizedRelayUrl,
                    end: PagedFetchResult.End,
                    message: String?,
                ) {
                    val why =
                        when (end) {
                            PagedFetchResult.End.AUTH_REQUIRED -> LiveSyncActivity.ConnectionStatus.Stopped.Why.LOGIN
                            PagedFetchResult.End.CLOSED -> LiveSyncActivity.ConnectionStatus.Stopped.Why.CLOSED
                            else -> LiveSyncActivity.ConnectionStatus.Stopped.Why.SILENT
                        }
                    stopped[source] = LiveSyncActivity.ConnectionStatus.Stopped(why, message?.let { CopyRefusals.tidy(it) }?.ifEmpty { null })
                }

                override fun onTurnedDown(
                    target: NormalizedRelayUrl,
                    message: String,
                    forNow: Boolean,
                ) {
                    CopyCategory.entries.forEach { category ->
                        destinations(category)[target]?.refusals?.update { it.plus(message, forNow) }
                    }
                }

                override fun onSourcePage(
                    relay: NormalizedRelayUrl,
                    until: Long,
                ) {
                    _liveActivity.value.runningRelays[relay]
                        ?.pageUntil
                        ?.tryEmit(until)
                }

                override fun onSourceComplete(relay: NormalizedRelayUrl) {
                    _liveActivity.update {
                        val newCompleted = it.runningRelays[relay]
                        it.copy(
                            runningRelays = it.runningRelays.minus(relay),
                            completedRelays =
                                if (newCompleted != null) {
                                    it.completedRelays.plus(relay to newCompleted)
                                } else {
                                    it.completedRelays
                                },
                        )
                    }

                    val status = _liveActivity.value.completedRelays[relay]?.status

                    if (status?.value !is LiveSyncActivity.ConnectionStatus.Error) {
                        status?.tryEmit(stopped[relay] ?: LiveSyncActivity.ConnectionStatus.Completed)
                    }

                    runningState.relaysCompleted.update { it + 1 }
                }

                override fun onEventFound(
                    event: Event,
                    source: NormalizedRelayUrl,
                    categories: Set<CopyCategory>,
                    isNew: Boolean,
                ) {
                    runningState.eventsReceived.update { it + 1 }
                    val live = _liveActivity.value
                    live.runningRelays[source]?.eventsFound?.update { it + 1 }
                    live.completedRelays[source]?.eventsFound?.update { it + 1 }
                }

                override fun onPublished(
                    event: Event,
                    categories: Set<CopyCategory>,
                    targets: Set<NormalizedRelayUrl>,
                ) {
                    inFlight[event.id] = InFlight(categories)
                }

                override fun onSent(
                    eventId: HexKey,
                    target: NormalizedRelayUrl,
                ) {
                    val categories = inFlight[eventId]?.categories ?: return
                    categories.forEach { category ->
                        destinations(category)[target]?.eventsSent?.update { it + 1 }
                    }
                    runningState.eventsSent.update { it + 1 }
                }

                override fun onTargetResult(
                    eventId: HexKey,
                    target: NormalizedRelayUrl,
                    outcome: CopyOutcome,
                    source: NormalizedRelayUrl?,
                ) {
                    if (outcome != CopyOutcome.COPIED) return
                    val event = inFlight[eventId] ?: return
                    if (source != null && event.creditedToSource.compareAndSet(expectedValue = false, newValue = true)) {
                        // The last answers arrive after the source has been read to the end.
                        val live = _liveActivity.value
                        (live.runningRelays[source] ?: live.completedRelays[source])
                            ?.eventsAccepted
                            ?.update { it + 1 }
                    }
                    // A relay can be a destination of two categories. It still took the event once.
                    runningState.eventsAccepted.update { it + 1 }
                    event.categories.forEach { category ->
                        destinations(category)[target]?.eventsAccepted?.update { it + 1 }
                    }
                }

                override fun onSettled(eventId: HexKey) {
                    inFlight.remove(eventId)
                }

                override fun onTargetState(
                    target: NormalizedRelayUrl,
                    state: CopyTargetState,
                ) {
                    CopyCategory.entries.forEach { destinations(it)[target]?.state?.value = state }
                }

                override fun onCatchUp(
                    targets: Set<NormalizedRelayUrl>,
                    sources: Int,
                ) {
                    runningState.relaysCompleted.value = 0
                    runningState.totalRelays.value = sources
                    runningState.catchingUp.value = true
                }
            }

        val progress = CopyProgress(positions)

        // The one there was stays until this sync has something of its own: one started without a network
        // must not cost the user a half-done one.
        var before: CopyCheckpoint? = null

        fun checkpoint(): CopyCheckpoint {
            val now = progress.positions()
            return before?.takeIf { now == positions } ?: CopyCheckpoint(spec, now, followsLists)
        }

        fun done(
            interrupted: Boolean,
            result: CopyResult?,
        ) = SyncState.Done(
            totalEventsReceived = runningState.eventsReceived.value,
            totalEventsSent = runningState.eventsSent.value,
            totalEventsAccepted = runningState.eventsAccepted.value,
            durationMs = currentTimeMillis() - startTime,
            sinceFilter = filterSince,
            untilFilter = filterUntil,
            interrupted = interrupted,
            missedTargets = result?.missedTargets.orEmpty(),
            unfinishedSources = result?.unfinishedSources.orEmpty(),
            isOffline = result?.nothingAnswered == true,
        )

        _syncState.emit(runningState)
        starting.store(null)

        // From here on it shows as running, so every way out has to end that.
        try {
            before = withContext(NonCancellable) { loadCheckpoint() }
            keep(checkpoint())
            val result =
                coroutineScope {
                    val saving =
                        launch {
                            while (true) {
                                delay(CHECKPOINT_MS)
                                keep(checkpoint())
                            }
                        }
                    copier.copy(spec, observer, progress).also { saving.cancelAndJoin() }
                }
            val done = done(interrupted = false, result)
            keep(if (done.isComplete) null else checkpoint())
            _syncState.value = done
        } catch (e: Throwable) {
            _liveActivity.update { it.copy(runningRelays = emptyMap(), completedRelays = it.completedRelays + it.runningRelays) }
            // With the scope gone the account may be too, and its files with it: the last save has to do.
            try {
                if (scope.isActive) withContext(NonCancellable) { keep(checkpoint()) }
            } catch (failure: Throwable) {
                Log.w("EventSync", "Could not keep where the sync stopped", failure)
            }
            if (e is CancellationException) {
                _syncState.value = done(interrupted = true, null)
                throw e
            }
            _syncState.value = SyncState.Error(e.message ?: e::class.simpleName ?: "Unknown error", filterSince, filterUntil)
            // Out of memory, for one: not for this class to hide, but it must not stay "running" either.
            if (e !is Exception) throw e
        }
    }
}
