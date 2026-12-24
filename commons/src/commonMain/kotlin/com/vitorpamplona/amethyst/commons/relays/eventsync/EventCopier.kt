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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.ExplainedFilter
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.NegentropySyncException
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllPages
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllPagesFromPool
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropyReconcile
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropySync
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.tags.people.isTaggedUser
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.concurrent.ConcurrentMap
import com.vitorpamplona.quartz.utils.concurrent.ConcurrentSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.plusAssign

/** The three kinds of the user's events a copy carries, each to its own targets. */
enum class CopyCategory {
    /** `authors=[me]`: posts, lists, profile, drafts, key packages. */
    AUTHORED,

    /** `#p=[me]` that are not DMs: replies, mentions, reactions, zaps. */
    MENTIONS,

    /** Kinds 4, 1059 and 21059 that `#p` the user. */
    DMS,
}

/** Where each [CopyCategory] goes. An empty set skips the category. */
@Immutable
data class CopyTargets(
    val authored: Set<NormalizedRelayUrl> = emptySet(),
    val mentions: Set<NormalizedRelayUrl> = emptySet(),
    val dms: Set<NormalizedRelayUrl> = emptySet(),
) {
    fun of(category: CopyCategory): Set<NormalizedRelayUrl> =
        when (category) {
            CopyCategory.AUTHORED -> authored
            CopyCategory.MENTIONS -> mentions
            CopyCategory.DMS -> dms
        }

    val all: Set<NormalizedRelayUrl> get() = authored + mentions + dms

    fun isEmpty() = authored.isEmpty() && mentions.isEmpty() && dms.isEmpty()
}

/**
 * One copy: read the user's events from [sources] and send each to the [targets] of its category.
 *
 * [kinds], [since] and [until] narrow every filter. With [useNegentropy], each source and target
 * is first tried over NIP-77: a target's ids are reconciled up front so nothing it already holds
 * is sent again, and a source only downloads what some target lacks. A relay that cannot
 * reconcile falls back to paged REQs.
 */
@Immutable
data class CopySpec(
    val pubKey: HexKey,
    val sources: List<NormalizedRelayUrl>,
    val targets: CopyTargets,
    val kinds: List<Int>? = null,
    val since: Long? = null,
    val until: Long? = null,
    val useNegentropy: Boolean = false,
)

/** What a target did with one event. */
enum class CopyOutcome {
    /** OK true: stored as new. */
    COPIED,

    /** OK true with `duplicate:`, or known to be there from a NIP-77 reconcile. */
    ALREADY_THERE,

    /** OK false. */
    REFUSED,
}

/** Totals of one copy. Each (event, target) pair counts once. */
@Immutable
data class CopyResult(
    val found: Int,
    val sent: Int,
    val copied: Int,
    val alreadyThere: Int,
    val refused: Int,
)

/**
 * Hooks into a running copy. Called from the copy's coroutines and from relay reader threads, so
 * implementations must be thread-safe and cheap. Every method has a no-op default.
 */
interface CopyObserver {
    fun onSourceStart(relay: NormalizedRelayUrl) {}

    /** A REQ went out to [relay]. */
    fun onSourceQuerying(relay: NormalizedRelayUrl) {}

    /** [relay] could not be reached; [message] is the transport's text, kept as evidence. */
    fun onSourceError(
        relay: NormalizedRelayUrl,
        message: String,
    ) {}

    /** [relay] is being read through NIP-77 ([active]) or fell back to paging (not [active]). */
    fun onSourceNegentropy(
        relay: NormalizedRelayUrl,
        active: Boolean,
    ) {}

    fun onSourcePage(
        relay: NormalizedRelayUrl,
        until: Long,
    ) {}

    fun onSourceComplete(relay: NormalizedRelayUrl) {}

    /** [target]'s ids were reconciled over NIP-77 before the copy; [held] of them match. */
    fun onTargetReconciled(
        target: NormalizedRelayUrl,
        held: Int,
    ) {}

    /**
     * [source] served [event], which belongs to [categories]. [isNew] is false when another source
     * already delivered it.
     */
    fun onEventFound(
        event: Event,
        source: NormalizedRelayUrl,
        categories: Set<CopyCategory>,
        isNew: Boolean,
    ) {}

    /** A source's NIP-77 reconcile named [id], which every target already holds, so it was not downloaded. */
    fun onSkippedEverywhere(
        id: HexKey,
        source: NormalizedRelayUrl,
    ) {}

    /** [event] is about to be sent to [targets] (the ones of its categories that lack it). */
    fun onPublished(
        event: Event,
        categories: Set<CopyCategory>,
        targets: Set<NormalizedRelayUrl>,
    ) {}

    /** [eventId] was written to [target]'s socket, once per pair. */
    fun onSent(
        eventId: HexKey,
        target: NormalizedRelayUrl,
    ) {}

    /** [target] answered [eventId]; [source] is the relay that first delivered it. Once per pair. */
    fun onTargetResult(
        eventId: HexKey,
        target: NormalizedRelayUrl,
        outcome: CopyOutcome,
        source: NormalizedRelayUrl?,
    ) {}
}

/**
 * The copy engine behind Relay Sync, Relay Move and the Checkup's "Copy missing": pages (or
 * reconciles) the user's events out of a set of source relays and publishes each to the targets of
 * its category, counting what every target answers.
 *
 * Stateless between runs: each [copy] builds its own client from [clientBuilder] and closes it.
 * [nip77Hint] answers from a relay's NIP-11 whether it speaks NIP-77 (null when unknown, then it is
 * tried); a relay that says no is paged right away.
 */
class EventCopier(
    private val clientBuilder: () -> INostrClient,
    private val nip77Hint: (NormalizedRelayUrl) -> Boolean? = { null },
    /** How long a relay may stay silent on a page before it is given up ([RELAY_TIMEOUT_MS] in the app). */
    private val relayTimeoutMs: Long = RELAY_TIMEOUT_MS,
    /** Idle window of a NIP-77 attempt ([NEGENTROPY_IDLE_MS] in the app). */
    private val negentropyIdleMs: Long = NEGENTROPY_IDLE_MS,
) {
    companion object {
        /** Maximum number of source relays read at the same time. */
        const val MAX_CONCURRENT_RELAYS = 50

        /** How long (ms) a relay may stay silent on a page before it is given up. */
        const val RELAY_TIMEOUT_MS = 30_000L

        /** Idle window of a NIP-77 attempt; a relay that does not speak it fails over to paging after it. */
        const val NEGENTROPY_IDLE_MS = 20_000L

        /** Poll interval while waiting for the last forwarded events to be acknowledged. */
        const val OUTBOX_DRAIN_POLL_MS = 100L

        /** How long (ms) to wait for answers the client already has to be counted. Local work, so normally instant. */
        const val SETTLE_TIMEOUT_MS = 5_000L

        /** Poll interval of that wait. */
        const val SETTLE_POLL_MS = 10L

        /** NIP-04 direct messages. */
        const val LEGACY_DM_KIND = 4

        val DM_KINDS = listOf(LEGACY_DM_KIND, GiftWrapEvent.KIND, EphemeralGiftWrapEvent.KIND)

        private const val TAG = "EventCopier"

        fun isDmKind(kind: Int) = kind == LEGACY_DM_KIND || kind == GiftWrapEvent.KIND || kind == EphemeralGiftWrapEvent.KIND
    }

    /** The filters [spec] reads from [relay], leaving out the categories [relay] is itself a target of. */
    fun filtersFor(
        spec: CopySpec,
        relay: NormalizedRelayUrl,
    ): List<Filter> {
        val t = spec.targets
        return buildList {
            if (t.authored.isNotEmpty() && relay !in t.authored) add(authoredFilter(spec))
            val wantsMentions = t.mentions.isNotEmpty() && relay !in t.mentions
            val wantsDms = t.dms.isNotEmpty() && relay !in t.dms
            // Today's Relay Sync behaviour: a relay that is an inbox or a DM relay is not read for `#p`.
            if ((t.mentions.isNotEmpty() || t.dms.isNotEmpty()) && relay !in t.mentions && relay !in t.dms) {
                add(mentionFilter(spec, onlyDms = !wantsMentions && wantsDms))
            }
        }
    }

    private fun authoredFilter(spec: CopySpec) =
        ExplainedFilter(
            authors = listOf(spec.pubKey),
            kinds = spec.kinds,
            since = spec.since,
            until = spec.until,
            purpose = SubPurpose.ACCOUNT_DATA,
            purposeDetail = "Event Sync",
        )

    private fun mentionFilter(
        spec: CopySpec,
        onlyDms: Boolean,
    ): Filter {
        val kinds =
            if (onlyDms) {
                spec.kinds?.filter { isDmKind(it) } ?: DM_KINDS
            } else {
                spec.kinds
            }
        return ExplainedFilter(
            kinds = kinds,
            tags = mapOf("p" to listOf(spec.pubKey)),
            since = spec.since,
            until = spec.until,
            purpose = SubPurpose.NOTIFICATIONS,
            purposeDetail = "Event Sync",
        )
    }

    /** The filter of one category, as a target is reconciled against it. */
    private fun categoryFilter(
        spec: CopySpec,
        category: CopyCategory,
    ): Filter =
        when (category) {
            CopyCategory.AUTHORED -> authoredFilter(spec)
            CopyCategory.MENTIONS -> mentionFilter(spec, onlyDms = false)
            CopyCategory.DMS -> mentionFilter(spec, onlyDms = true)
        }

    /** The categories [event] belongs to for [spec]'s targets. */
    fun categoriesOf(
        spec: CopySpec,
        event: Event,
    ): Set<CopyCategory> {
        val mine = event.pubKey == spec.pubKey
        val mentionsMe = event.tags.isTaggedUser(spec.pubKey)
        val dm = isDmKind(event.kind)
        val t = spec.targets
        return buildSet {
            if (mine && t.authored.isNotEmpty()) add(CopyCategory.AUTHORED)
            if (mentionsMe && dm && t.dms.isNotEmpty()) add(CopyCategory.DMS)
            if (mentionsMe && !dm && t.mentions.isNotEmpty()) add(CopyCategory.MENTIONS)
        }
    }

    /**
     * Runs [spec] to the end and returns its totals. Cancelling the caller stops it and closes the
     * client; what the targets already accepted stays there.
     */
    @OptIn(ExperimentalAtomicApi::class)
    suspend fun copy(
        spec: CopySpec,
        observer: CopyObserver,
    ): CopyResult {
        val found = ConcurrentSet<HexKey>()
        val routedTo = ConcurrentMap<HexKey, Set<NormalizedRelayUrl>>()
        val sourceOf = ConcurrentMap<HexKey, NormalizedRelayUrl>()
        val sentPairs = ConcurrentSet<String>()
        val answeredPairs = ConcurrentSet<String>()
        // Pairs that will change no total any more: their answer is counted, or the client gave up on them.
        val settledPairs = ConcurrentSet<String>()
        val targetHas = ConcurrentMap<NormalizedRelayUrl, ConcurrentSet<HexKey>>()
        val runningSources = ConcurrentMap<NormalizedRelayUrl, Boolean>()
        val skippedAnswered = ConcurrentSet<HexKey>()
        val counters = Counters()

        fun answer(
            id: HexKey,
            target: NormalizedRelayUrl,
            outcome: CopyOutcome,
        ) {
            if (!answeredPairs.add(id + target.url)) return
            when (outcome) {
                CopyOutcome.COPIED -> counters.copied.plusAssign(1)
                CopyOutcome.ALREADY_THERE -> counters.alreadyThere.plusAssign(1)
                CopyOutcome.REFUSED -> counters.refused.plusAssign(1)
            }
            observer.onTargetResult(id, target, outcome, sourceOf[id])
            settledPairs.add(id + target.url)
        }

        fun markSent(
            id: HexKey,
            target: NormalizedRelayUrl,
        ) {
            if (sentPairs.add(id + target.url)) observer.onSent(id, target)
        }

        val listener =
            object : RelayConnectionListener {
                override fun onCannotConnect(
                    relay: IRelayClient,
                    errorMessage: String,
                ) {
                    super.onCannotConnect(relay, errorMessage)
                    if (runningSources[relay.url] != null) observer.onSourceError(relay.url, errorMessage)
                }

                override fun onSent(
                    relay: IRelayClient,
                    cmdStr: String,
                    cmd: Command,
                    success: Boolean,
                ) {
                    super.onSent(relay, cmdStr, cmd, success)
                    // `success` is "written to the socket", not "OK received", and the outbox
                    // resends what is unacknowledged after a reconnect: count each pair once.
                    if (cmd is EventCmd) {
                        if (success && routedTo[cmd.event.id]?.contains(relay.url) == true) markSent(cmd.event.id, relay.url)
                    } else if (cmd is ReqCmd && runningSources[relay.url] != null) {
                        observer.onSourceQuerying(relay.url)
                    }
                }

                override suspend fun onIncomingMessage(
                    relay: IRelayClient,
                    msgStr: String,
                    msg: Message,
                ) {
                    if (msg is OkMessage && routedTo[msg.eventId]?.contains(relay.url) == true) {
                        val outcome =
                            when {
                                !msg.success -> CopyOutcome.REFUSED
                                msg.message.startsWith("duplicate") -> CopyOutcome.ALREADY_THERE
                                else -> CopyOutcome.COPIED
                            }
                        // The OK can get here before the socket's writer reports the send.
                        markSent(msg.eventId, relay.url)
                        answer(msg.eventId, relay.url, outcome)
                    }
                }

                override fun onEventGaveUp(
                    relay: IRelayClient,
                    event: Event,
                ) {
                    settledPairs.add(event.id + relay.url.url)
                }
            }

        clientBuilder().use { client ->
            client.addConnectionListener(listener)
            try {
                if (spec.useNegentropy) {
                    reconcileTargets(client, spec, targetHas, observer)
                }

                val allTargets = spec.targets.all

                fun targetsLacking(
                    id: HexKey,
                    targets: Set<NormalizedRelayUrl>,
                ): Set<NormalizedRelayUrl> = targets.filterTo(mutableSetOf()) { targetHas[it]?.contains(id) != true }

                val onEvent: suspend (Event, NormalizedRelayUrl) -> Unit = { event, source ->
                    val categories = categoriesOf(spec, event)
                    if (categories.isNotEmpty()) {
                        val isNew = found.add(event.id)
                        observer.onEventFound(event, source, categories, isNew)
                        if (isNew) {
                            sourceOf[event.id] = source
                            val targets = categories.flatMapTo(mutableSetOf()) { spec.targets.of(it) }
                            val lacking = targetsLacking(event.id, targets)
                            (targets - lacking).forEach { answer(event.id, it, CopyOutcome.ALREADY_THERE) }
                            if (lacking.isNotEmpty()) {
                                // Both before the publish: an open socket writes (and may answer) inside it.
                                routedTo[event.id] = lacking
                                observer.onPublished(event, categories, lacking)
                                client.publish(event, lacking)
                            }
                        }
                    }
                }

                val perRelayFilters =
                    spec.sources
                        .distinct()
                        .associateWith { filtersFor(spec, it) }

                if (spec.useNegentropy) {
                    val semaphore = Semaphore(MAX_CONCURRENT_RELAYS)
                    coroutineScope {
                        perRelayFilters.forEach { (relay, filters) ->
                            launch {
                                semaphore.withPermit {
                                    runningSources[relay] = true
                                    observer.onSourceStart(relay)
                                    readSource(client, relay, filters, observer, onEvent) { id ->
                                        when {
                                            id in found -> {
                                                false
                                            }

                                            allTargets.isNotEmpty() && targetsLacking(id, allTargets).isEmpty() -> {
                                                if (skippedAnswered.add(id)) {
                                                    found.add(id)
                                                    allTargets.forEach { answer(id, it, CopyOutcome.ALREADY_THERE) }
                                                    observer.onSkippedEverywhere(id, relay)
                                                }
                                                false
                                            }

                                            else -> {
                                                true
                                            }
                                        }
                                    }
                                    runningSources.remove(relay)
                                    observer.onSourceComplete(relay)
                                }
                            }
                        }
                    }
                } else {
                    client.fetchAllPagesFromPool(
                        filters = perRelayFilters,
                        idleTimeoutMs = relayTimeoutMs,
                        maxConcurrentRelays = MAX_CONCURRENT_RELAYS,
                        onNewPage = { until, relay -> observer.onSourcePage(relay, until) },
                        onRelayStart = { relay ->
                            runningSources[relay] = true
                            observer.onSourceStart(relay)
                        },
                        onRelayComplete = { relay, _ ->
                            runningSources.remove(relay)
                            observer.onSourceComplete(relay)
                        },
                        onEvent = onEvent,
                    )
                }

                // `publish` is fire-and-forget through the client's outbox, and `use` closes the
                // client as soon as this block returns: drain it first, or the last page's events
                // are dropped with the outbox.
                val routed = routedTo.snapshot()
                if (awaitOutboxDrain(client, routed.keys)) {
                    // The client empties its outbox before it tells its listeners why, so the last
                    // answers may still be on their way to being counted.
                    awaitSettled(routed.flatMapTo(mutableSetOf()) { (id, targets) -> targets.map { id + it.url } }, settledPairs)
                }
            } finally {
                client.removeConnectionListener(listener)
            }
        }

        return CopyResult(
            found = found.size(),
            sent = sentPairs.size(),
            copied = counters.copied.load(),
            alreadyThere = counters.alreadyThere.load(),
            refused = counters.refused.load(),
        )
    }

    /** Learns which of each target's category events it already holds, over NIP-77. A target that cannot reconcile stays unknown. */
    private suspend fun reconcileTargets(
        client: INostrClient,
        spec: CopySpec,
        targetHas: ConcurrentMap<NormalizedRelayUrl, ConcurrentSet<HexKey>>,
        observer: CopyObserver,
    ) {
        spec.targets.all.forEach { target ->
            if (nip77Hint(target) == false) return@forEach
            val held = ConcurrentSet<HexKey>()
            try {
                CopyCategory.entries.forEach { category ->
                    if (target in spec.targets.of(category)) {
                        client.negentropyReconcile(
                            relay = target,
                            filter = categoryFilter(spec, category),
                            idleTimeoutMs = negentropyIdleMs,
                        ) { ids -> ids.forEach { held.add(it) } }
                    }
                }
                targetHas[target] = held
                observer.onTargetReconciled(target, held.size())
            } catch (e: NegentropySyncException) {
                Log.d(TAG) { "Target $target cannot reconcile, sending everything: ${e.reason}" }
            }
        }
    }

    /** Reads one source: NIP-77 per filter where it can, paging what it cannot. */
    private suspend fun readSource(
        client: INostrClient,
        relay: NormalizedRelayUrl,
        filters: List<Filter>,
        observer: CopyObserver,
        onEvent: suspend (Event, NormalizedRelayUrl) -> Unit,
        wantId: (HexKey) -> Boolean,
    ) {
        val toPage =
            if (nip77Hint(relay) == false) {
                filters
            } else {
                observer.onSourceNegentropy(relay, true)
                filters.filter { filter ->
                    try {
                        client.negentropySync(
                            relay = relay,
                            filter = filter,
                            idleTimeoutMs = negentropyIdleMs,
                            wantId = wantId,
                        ) { event -> onEvent(event, relay) }
                        false
                    } catch (e: NegentropySyncException) {
                        Log.d(TAG) { "Source $relay cannot reconcile, paging: ${e.reason}" }
                        true
                    }
                }
            }

        if (toPage.isNotEmpty()) {
            observer.onSourceNegentropy(relay, false)
            try {
                client.fetchAllPages(
                    relay = relay,
                    filters = toPage,
                    idleTimeoutMs = relayTimeoutMs,
                    onNewPage = { until -> observer.onSourcePage(relay, until) },
                ) { event -> onEvent(event, relay) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not page $relay", e)
                observer.onSourceError(relay, e.message ?: e::class.simpleName.orEmpty())
            }
        }
    }

    /**
     * Waits until no forwarded event in [ids] has a relay left in the client's outbox, or until
     * [relayTimeoutMs] passes. Returns whether the outbox emptied.
     */
    private suspend fun awaitOutboxDrain(
        client: INostrClient,
        ids: Set<HexKey>,
    ): Boolean {
        val pending = ids.toMutableSet()
        return withTimeoutOrNull(relayTimeoutMs) {
            while (pending.isNotEmpty()) {
                pending.removeAll { client.pendingPublishRelaysFor(it).isNullOrEmpty() }
                if (pending.isNotEmpty()) delay(OUTBOX_DRAIN_POLL_MS)
            }
            true
        } ?: false
    }

    /** Waits until every one of [pairs] is in [settled], or until [SETTLE_TIMEOUT_MS] passes. */
    private suspend fun awaitSettled(
        pairs: Set<String>,
        settled: ConcurrentSet<String>,
    ) {
        val pending = pairs.toMutableSet()
        withTimeoutOrNull(SETTLE_TIMEOUT_MS) {
            while (pending.isNotEmpty()) {
                pending.removeAll { it in settled }
                if (pending.isNotEmpty()) delay(SETTLE_POLL_MS)
            }
        }
    }

    @OptIn(ExperimentalAtomicApi::class)
    private class Counters {
        val copied = AtomicInt(0)
        val alreadyThere = AtomicInt(0)
        val refused = AtomicInt(0)
    }
}
