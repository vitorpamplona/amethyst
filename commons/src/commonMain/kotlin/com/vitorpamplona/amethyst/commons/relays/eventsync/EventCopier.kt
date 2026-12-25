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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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

    /**
     * Nothing more will be reported for [eventId], which [onPublished] announced: every target
     * answered it or was given up on. What an implementation keeps per event ends here, or a big
     * copy runs the device out of memory.
     */
    fun onSettled(eventId: HexKey) {}
}

/**
 * The copy engine behind Relay Sync, Relay Move and the Checkup's "Copy missing": pages (or
 * reconciles) the user's events out of a set of source relays and publishes each to the targets of
 * its category, counting what every target answers.
 *
 * Its memory does not grow with what the user has on the relays, apart from a few bytes per event id
 * ([CompactIdSet]): sources are read in pages of [PAGE_SIZE], and a source waits while [CopyWindow]
 * is full of events the targets have not answered. So a copy goes at the pace of its slowest target
 * that still answers.
 *
 * Stateless between runs: each [copy] builds its own two clients from [clientBuilder], one that reads
 * and one that writes, and closes them. A relay is often both a source and a target, and on one socket
 * its answers would queue behind the events it sends, which wait for those very answers.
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

        /**
         * Events asked for per page. A page a relay already sent waits in memory while its source is
         * held back, once per source, and without a limit some relays answer with everything they have.
         */
        const val PAGE_SIZE = 200

        /** The same bound for a NIP-77 source: how many ids one download asks for, and how many run at once. */
        const val NEGENTROPY_FETCH_BATCH = 100
        const val NEGENTROPY_FETCHES = 2

        /**
         * The walk's total, which is no cap: [fetchAllPages] sends a `limit` (of [PAGE_SIZE]) only for
         * a filter that has one.
         */
        private const val WHOLE_HISTORY = 1_000_000_000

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
        val found = CompactIdSet()
        val targetHas = ConcurrentMap<NormalizedRelayUrl, CompactIdSet>()
        val runningSources = ConcurrentMap<NormalizedRelayUrl, Boolean>()
        val counters = Counters()

        fun answer(
            id: HexKey,
            target: NormalizedRelayUrl,
            outcome: CopyOutcome,
            source: NormalizedRelayUrl?,
        ) {
            when (outcome) {
                CopyOutcome.COPIED -> counters.copied.plusAssign(1)
                CopyOutcome.ALREADY_THERE -> counters.alreadyThere.plusAssign(1)
                CopyOutcome.REFUSED -> counters.refused.plusAssign(1)
            }
            observer.onTargetResult(id, target, outcome, source)
        }

        val allTargets = spec.targets.all

        fun targetsLacking(
            id: HexKey,
            targets: Set<NormalizedRelayUrl>,
        ): Set<NormalizedRelayUrl> = targets.filterTo(mutableSetOf()) { targetHas[it]?.contains(id) != true }

        val perRelayFilters =
            spec.sources
                .distinct()
                .associateWith { filtersFor(spec, it) }

        val sourceListener =
            object : RelayConnectionListener {
                override fun onCannotConnect(
                    relay: IRelayClient,
                    errorMessage: String,
                ) {
                    if (runningSources[relay.url] != null) observer.onSourceError(relay.url, errorMessage)
                }

                override fun onSent(
                    relay: IRelayClient,
                    cmdStr: String,
                    cmd: Command,
                    success: Boolean,
                ) {
                    if (cmd is ReqCmd && runningSources[relay.url] != null) observer.onSourceQuerying(relay.url)
                }
            }

        clientBuilder().use { reader ->
            clientBuilder().use { writer ->
                val window =
                    CopyWindow(
                        silenceMs = relayTimeoutMs,
                        owedTo = writer::pendingPublishRelaysFor,
                        listener =
                            object : CopyWindow.Listener {
                                override fun onSent(
                                    id: HexKey,
                                    target: NormalizedRelayUrl,
                                ) {
                                    counters.sent.plusAssign(1)
                                    observer.onSent(id, target)
                                }

                                override fun onAnswer(
                                    id: HexKey,
                                    target: NormalizedRelayUrl,
                                    outcome: CopyOutcome,
                                    source: NormalizedRelayUrl,
                                ) = answer(id, target, outcome, source)

                                override fun onSettled(id: HexKey) = observer.onSettled(id)
                            },
                    )
                val targetListener = targetListener(window, writer)

                reader.addConnectionListener(sourceListener)
                writer.addConnectionListener(targetListener)
                try {
                    if (spec.useNegentropy) reconcileTargets(reader, spec, targetHas, observer)

                    // Suspends while the window is full, which holds this source's next page back.
                    val onEvent: suspend (Event, NormalizedRelayUrl) -> Unit = { event, source ->
                        val categories = categoriesOf(spec, event)
                        if (categories.isNotEmpty()) {
                            val isNew = found.add(event.id)
                            observer.onEventFound(event, source, categories, isNew)
                            if (isNew) {
                                val targets = categories.flatMapTo(mutableSetOf()) { spec.targets.of(it) }
                                val lacking = targetsLacking(event.id, targets)
                                (targets - lacking).forEach { answer(event.id, it, CopyOutcome.ALREADY_THERE, source) }
                                val sendTo = if (lacking.isEmpty()) lacking else window.admit(event, source, lacking)
                                if (sendTo.isNotEmpty()) {
                                    // Before the publish: an open socket writes (and may answer) inside it.
                                    observer.onPublished(event, categories, sendTo)
                                    writer.publish(event, sendTo)
                                }
                            }
                        }
                    }

                    if (spec.useNegentropy) {
                        val semaphore = Semaphore(MAX_CONCURRENT_RELAYS)
                        coroutineScope {
                            perRelayFilters.forEach { (relay, filters) ->
                                launch {
                                    semaphore.withPermit {
                                        runningSources[relay] = true
                                        observer.onSourceStart(relay)
                                        readSource(reader, relay, filters, observer, onEvent) { id ->
                                            when {
                                                id in found -> {
                                                    false
                                                }

                                                allTargets.isNotEmpty() && targetsLacking(id, allTargets).isEmpty() -> {
                                                    if (found.add(id)) {
                                                        allTargets.forEach { answer(id, it, CopyOutcome.ALREADY_THERE, null) }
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
                        reader.fetchAllPagesFromPool(
                            filters = perRelayFilters.mapValues { (_, filters) -> filters.map { it.copy(limit = WHOLE_HISTORY) } },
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
                            pageSize = PAGE_SIZE,
                            onEvent = onEvent,
                        )
                    }

                    // `publish` is fire-and-forget through the client's outbox, and `use` closes the
                    // client as soon as this block returns: wait for the last answers first, or the
                    // last events are dropped with the outbox.
                    window.drain()
                } finally {
                    reader.removeConnectionListener(sourceListener)
                    writer.removeConnectionListener(targetListener)
                }
            }
        }

        return CopyResult(
            found = found.size(),
            sent = counters.sent.load(),
            copied = counters.copied.load(),
            alreadyThere = counters.alreadyThere.load(),
            refused = counters.refused.load(),
        )
    }

    /** Tells [window] what the targets do with the events [writer] sends them. */
    private fun targetListener(
        window: CopyWindow,
        writer: INostrClient,
    ) = object : RelayConnectionListener {
        override fun onSent(
            relay: IRelayClient,
            cmdStr: String,
            cmd: Command,
            success: Boolean,
        ) {
            // `success` is "written to the socket", not "OK received".
            if (cmd is EventCmd && success) window.sent(cmd.event.id, relay.url)
        }

        override suspend fun onIncomingMessage(
            relay: IRelayClient,
            msgStr: String,
            msg: Message,
        ) {
            if (msg !is OkMessage) return
            when {
                // The client still owes it after the answer: it sends the event again once an AUTH
                // lands or the rate limit's back-off passes, and that answer is the verdict.
                !msg.success && writer.pendingPublishRelaysFor(msg.eventId)?.contains(relay.url) == true -> {
                    window.refusedForNow(msg.eventId, relay.url, msg.retryAfterMs ?: 0)
                }

                !msg.success -> {
                    window.answered(msg.eventId, relay.url, CopyOutcome.REFUSED)
                }

                msg.message.startsWith("duplicate") -> {
                    window.answered(msg.eventId, relay.url, CopyOutcome.ALREADY_THERE)
                }

                else -> {
                    window.answered(msg.eventId, relay.url, CopyOutcome.COPIED)
                }
            }
        }

        override fun onEventGaveUp(
            relay: IRelayClient,
            event: Event,
        ) = window.gaveUp(event.id, relay.url)
    }

    /** Learns which of each target's category events it already holds, over NIP-77. A target that cannot reconcile stays unknown. */
    private suspend fun reconcileTargets(
        client: INostrClient,
        spec: CopySpec,
        targetHas: ConcurrentMap<NormalizedRelayUrl, CompactIdSet>,
        observer: CopyObserver,
    ) {
        spec.targets.all.forEach { target ->
            if (nip77Hint(target) == false) return@forEach
            val held = CompactIdSet()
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
                            maxConcurrentReqs = NEGENTROPY_FETCHES,
                            fetchBatch = NEGENTROPY_FETCH_BATCH,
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
                    filters = toPage.map { it.copy(limit = WHOLE_HISTORY) },
                    idleTimeoutMs = relayTimeoutMs,
                    onNewPage = { until -> observer.onSourcePage(relay, until) },
                    pageSize = PAGE_SIZE,
                ) { event -> onEvent(event, relay) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not page $relay", e)
                observer.onSourceError(relay, e.message ?: e::class.simpleName.orEmpty())
            }
        }
    }

    @OptIn(ExperimentalAtomicApi::class)
    private class Counters {
        val sent = AtomicInt(0)
        val copied = AtomicInt(0)
        val alreadyThere = AtomicInt(0)
        val refused = AtomicInt(0)
    }
}
