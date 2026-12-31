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
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllPages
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
import kotlinx.coroutines.delay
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

/** Totals of one copy. A pair of event and target sent again in a later pass counts again. */
@Immutable
data class CopyResult(
    val found: Int,
    val sent: Int,
    val copied: Int,
    val alreadyThere: Int,
    val refused: Int,
    /** Targets that still lack events, because they stopped answering. [CopyProgress] knows which. */
    val missedTargets: Set<NormalizedRelayUrl> = emptySet(),
    /** Sources that stopped before the end of what they were sending. */
    val unfinishedSources: Set<NormalizedRelayUrl> = emptySet(),
    /** Not one source could be reached: the device is offline, more likely than all of them being gone. */
    val nothingAnswered: Boolean = false,
) {
    val complete: Boolean get() = missedTargets.isEmpty() && unfinishedSources.isEmpty() && !nothingAnswered
}

/** How a copy is getting along with one of its targets. */
enum class CopyTargetState {
    /** It gets events as they are found. */
    RECEIVING,

    /** Much slower than the others: it gets the rest on its own, after them. */
    LATER,

    /** It stopped answering. It gets one more chance at the end of the copy. */
    NOT_ANSWERING,
}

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
     * [target] would not take an event; [message] is its own words, maybe empty. For good, or just
     * [forNow]: over a rate limit, so the event is sent again if the copy gets to it.
     */
    fun onTurnedDown(
        target: NormalizedRelayUrl,
        message: String,
        forNow: Boolean,
    ) {}

    /**
     * [source] was reached and stopped serving before its end, as [end] says; [message] is what it said
     * about it, if anything. It may be read again later in the copy.
     */
    fun onSourceStopped(
        source: NormalizedRelayUrl,
        end: PagedFetchResult.End,
        message: String?,
    ) {}

    /**
     * Nothing more will be reported for [eventId], which [onPublished] announced: every target
     * answered it or was given up on. What an implementation keeps per event ends here, or a big
     * copy runs the device out of memory.
     */
    fun onSettled(eventId: HexKey) {}

    fun onTargetState(
        target: NormalizedRelayUrl,
        state: CopyTargetState,
    ) {}

    /** The rest is read again, from [sources] sources, for the [targets] that did not get it the first time. */
    fun onCatchUp(
        targets: Set<NormalizedRelayUrl>,
        sources: Int,
    ) {}
}

/**
 * The copy engine behind Relay Sync, Relay Move and the Checkup's "Copy missing": pages (or
 * reconciles) the user's events out of a set of source relays and publishes each to the targets of
 * its category, counting what every target answers.
 *
 * Its memory does not grow with what the user has on the relays, apart from a few bytes per event id
 * ([CompactIdSet]): sources are read in pages of [PAGE_SIZE], and a source waits while [CopyWindow]
 * is full of events the targets have not answered.
 *
 * It copies in passes. The first is for every target; one that stops answering, or is so slow that
 * the others wait for it, is left out of the rest of it and gets a later pass, which reads the
 * sources again from where that target got to ([CopyProgress]). The same record lets a caller save a
 * copy that was cut short and continue it later.
 *
 * Stateless between runs: each pass builds its own two clients from [clientBuilder], one that reads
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
    /** How long a slow target may keep the others waiting before it is left for later. */
    private val targetLagMs: Long = CopyWindow.LAG_MS,
    /** Events asked for at a time, which is also how often a lane's position moves. */
    private val pageSize: Int = PAGE_SIZE,
    /** How long a target that is over its rate limit is left alone at first. */
    private val putOffPauseMs: Long = CopyWindow.PUT_OFF_PAUSE_MS,
    /** How many relays may be connected at once, sources and targets, of the most it would like. */
    private val relaysAtOnce: (Int) -> Int = { it },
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

        /**
         * What a copy of DMs reads. Not kind 21059: it is ephemeral, so relays are not meant to store it, and next to it
         * some relays leave the gift wraps out without asking for a login (see `filterGiftWrapsToPubkey`).
         */
        val DM_KINDS = listOf(LEGACY_DM_KIND, GiftWrapEvent.KIND)

        /** How often it looks for events that were put off and can be sent again. */
        private const val RESEND_TICK_MS = 250L

        /** Only a bound: each pass after the second is for fewer targets than the one before. */
        private const val MAX_PASSES = 20

        private const val TAG = "EventCopier"
        private const val RATE_LIMITED = "rate-limited"

        fun isDmKind(kind: Int) = kind == LEGACY_DM_KIND || kind == GiftWrapEvent.KIND || kind == EphemeralGiftWrapEvent.KIND
    }

    /**
     * The targets [walk] reads [source] for: none when [source] is itself one of them. So a relay that
     * is an inbox or a DM relay is not read for `#p`.
     */
    private fun targetsOf(
        spec: CopySpec,
        walk: CopyWalk,
        source: NormalizedRelayUrl,
    ): Set<NormalizedRelayUrl> {
        val targets =
            when (walk) {
                CopyWalk.AUTHORED -> spec.targets.authored
                CopyWalk.TAGGED -> spec.targets.mentions + spec.targets.dms
            }
        return if (source in targets) emptySet() else targets
    }

    /** The filters a source can be asked for. */
    private enum class Ask {
        AUTHORED,

        /** Everything that tags the user. */
        TAGGED,

        /** Only the DMs, when no target takes the other mentions. */
        TAGGED_DMS,
    }

    /** What to ask a source for on behalf of [targets]; null when none of them wants anything of [walk]. */
    private fun askFor(
        spec: CopySpec,
        walk: CopyWalk,
        targets: Set<NormalizedRelayUrl>,
    ): Ask? =
        when (walk) {
            CopyWalk.AUTHORED -> Ask.AUTHORED.takeIf { targets.isNotEmpty() }
            CopyWalk.TAGGED -> if (targets.any { it in spec.targets.mentions }) Ask.TAGGED else Ask.TAGGED_DMS.takeIf { targets.any { it in spec.targets.dms } }
        }

    /** Null when the copy's kinds leave nothing to ask. */
    private fun filterOf(
        spec: CopySpec,
        ask: Ask,
    ): Filter? =
        when (ask) {
            Ask.AUTHORED -> authoredFilter(spec)
            Ask.TAGGED -> mentionFilter(spec, onlyDms = false)
            Ask.TAGGED_DMS -> mentionFilter(spec, onlyDms = true).takeIf { it.kinds?.isEmpty() != true }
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
     *
     * [progress] says where each source is read from for each target, and moves along with the copy:
     * its [CopyProgress.positions], taken at any time, continue it later.
     */
    suspend fun copy(
        spec: CopySpec,
        observer: CopyObserver,
        progress: CopyProgress = CopyProgress(),
    ): CopyResult = Run(spec, observer, progress).run()

    /** The source has to be asked for less: a target that was the only one for some of it is out. */
    private class Narrowed : Exception("Fewer targets")

    @OptIn(ExperimentalAtomicApi::class)
    private inner class Run(
        private val spec: CopySpec,
        private val observer: CopyObserver,
        private val progress: CopyProgress,
    ) {
        private val sent = AtomicInt(0)
        private val copied = AtomicInt(0)
        private val alreadyThere = AtomicInt(0)
        private val refused = AtomicInt(0)

        /** Every event of the run, over all its passes. */
        private val found = CompactIdSet()

        /**
         * Sources that never served anything. True when it may not be their doing: no other source
         * served anything meanwhile either, as when the device loses its network, or it was over a
         * rate limit. Those are tried once more.
         */
        private val deadSources = ConcurrentMap<NormalizedRelayUrl, Boolean>()

        /** Sources that served something, in this run or in the one it continues. */
        private val served = ConcurrentMap<NormalizedRelayUrl, Boolean>().also { map -> progress.positions().keys.forEach { map[it.source] = true } }

        /** Signs of life from the sources, all together. */
        private val answers = AtomicInt(0)

        /** Where a source last ended a walk by itself. */
        private val closedAt = ConcurrentMap<Pair<NormalizedRelayUrl, CopyWalk>, Long>()

        /** Per target, the events it once lost without going away. */
        private val lostBefore = ConcurrentMap<NormalizedRelayUrl, CompactIdSet>()

        /** Sources that stopped halfway. */
        private val cutSources = ConcurrentMap<NormalizedRelayUrl, Boolean>()

        private val sources = spec.sources.distinct()

        private fun isDown(source: NormalizedRelayUrl) = deadSources[source] != null || cutSources[source] != null

        fun answer(
            id: HexKey,
            target: NormalizedRelayUrl,
            outcome: CopyOutcome,
            source: NormalizedRelayUrl?,
        ) {
            when (outcome) {
                CopyOutcome.COPIED -> copied.plusAssign(1)
                CopyOutcome.ALREADY_THERE -> alreadyThere.plusAssign(1)
                CopyOutcome.REFUSED -> refused.plusAssign(1)
            }
            observer.onTargetResult(id, target, outcome, source)
        }

        private fun needs(
            source: NormalizedRelayUrl,
            target: NormalizedRelayUrl,
        ) = CopyWalk.entries.any { target in targetsOf(spec, it, source) && !progress.isDone(CopyLane(it, source, target)) }

        /** The targets that lack something a source would have served them. */
        private fun missedTargets(): Set<NormalizedRelayUrl> {
            val sound = sources.filter { !isDown(it) }
            return spec.targets.all.filterTo(HashSet()) { target -> sound.any { needs(it, target) } }
        }

        suspend fun run(): CopyResult {
            var targets = spec.targets.all
            var from = sources
            val retriedTargets = HashSet<NormalizedRelayUrl>()
            val retriedSources = HashSet<NormalizedRelayUrl>()
            val retriedDead = HashSet<NormalizedRelayUrl>()
            var number = 1
            while (true) {
                progress.startPass()
                val before = progress.positions()
                val behind = Pass(targets, from, number, retriedSources).run()

                val missed = missedTargets()
                val after = progress.positions()
                val moved = after.keys.filter { after[it] != before[it] }.mapTo(HashSet()) { it.target }
                // A slow one can always go on: each pass leaves the slowest behind and is done with the
                // others. So can one that got somewhere since. The rest get one more chance.
                val again = missed.filterTo(HashSet()) { it in behind || retriedTargets.add(it) || it in moved }
                val cut = cutSources.snapshot().keys.filterTo(HashSet()) { retriedSources.add(it) }
                // With no network at all, another try right away changes nothing.
                val unlucky =
                    if (answers.load() == 0) {
                        emptySet()
                    } else {
                        deadSources
                            .snapshot()
                            .filterValues { it }
                            .keys
                            .filterTo(HashSet()) { retriedDead.add(it) }
                    }
                val reread = cut + unlucky
                if ((again.isEmpty() && reread.isEmpty()) || number == MAX_PASSES) break

                targets = if (reread.isEmpty()) again else spec.targets.all - (missed - again)
                from = sources.filter { it in reread || (again.isNotEmpty() && !isDown(it)) }
                cut.forEach { cutSources.remove(it) }
                unlucky.forEach { deadSources.remove(it) }
                number++
                observer.onCatchUp(targets.filterTo(HashSet()) { target -> from.any { needs(it, target) } }, from.count { s -> targets.any { needs(s, it) } })
            }
            return CopyResult(
                found = found.size(),
                sent = sent.load(),
                copied = copied.load(),
                alreadyThere = alreadyThere.load(),
                refused = refused.load(),
                missedTargets = missedTargets(),
                unfinishedSources = cutSources.snapshot().keys,
                nothingAnswered = answers.load() == 0 && sources.any { isDown(it) },
            )
        }

        /** One reading of [from] for [targets], on its own pair of clients. */
        private inner class Pass(
            private val targets: Set<NormalizedRelayUrl>,
            private val from: List<NormalizedRelayUrl>,
            private val number: Int,
            /** Sources that were cut off before, and are read for a second time. */
            private val retried: Set<NormalizedRelayUrl>,
        ) {
            private val foundBy = CopyWalk.entries.associateWith { CompactIdSet() }
            private val targetHas = ConcurrentMap<NormalizedRelayUrl, CompactIdSet>()

            /**
             * Per target, events that came first from a source it is through with, and the ones of those
             * another source sent it after all. That source may be the one that owes them: being through
             * with the first only says it was not. Empty unless the copy continues an earlier one, and kept
             * only for [owed] targets: this grows with the events times the targets.
             */
            private val passedOver = CopyWalk.entries.associateWith { ConcurrentMap<NormalizedRelayUrl, CompactIdSet>() }

            /** The targets some source of this pass still owes events. */
            private val owed = CopyWalk.entries.associateWith { walk -> targets.filterTo(HashSet()) { target -> from.any { target in targetsOf(spec, walk, it) && !progress.isDone(CopyLane(walk, it, target)) } } }
            private val madeUp = CopyWalk.entries.associateWith { ConcurrentMap<NormalizedRelayUrl, CompactIdSet>() }

            /** Of [targets], the ones the first source to serve [id] had nothing to send to. */
            private fun passedOver(
                walk: CopyWalk,
                id: HexKey,
                targets: Set<NormalizedRelayUrl>,
            ): Set<NormalizedRelayUrl> =
                targets.filterTo(HashSet()) {
                    passedOver.getValue(walk)[it]?.contains(id) == true && madeUp.getValue(walk)[it]?.contains(id) != true
                }

            private val runningSources = ConcurrentMap<NormalizedRelayUrl, Boolean>()
            private val out = ConcurrentMap<NormalizedRelayUrl, CopyWindow.Out>()

            private fun targetsLacking(
                id: HexKey,
                targets: Set<NormalizedRelayUrl>,
            ): Set<NormalizedRelayUrl> = targets.filterTo(HashSet()) { targetHas[it]?.contains(id) != true }

            private val sourceListener =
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

            private val windowListener =
                object : CopyWindow.Listener {
                    override fun onSent(
                        id: HexKey,
                        target: NormalizedRelayUrl,
                    ) {
                        sent.plusAssign(1)
                        observer.onSent(id, target)
                    }

                    override fun onAnswer(
                        id: HexKey,
                        target: NormalizedRelayUrl,
                        outcome: CopyOutcome,
                        source: NormalizedRelayUrl,
                    ) = answer(id, target, outcome, source)

                    override fun onTurnedDown(
                        target: NormalizedRelayUrl,
                        message: String,
                        forNow: Boolean,
                    ) = observer.onTurnedDown(target, message, forNow)

                    override fun onSettled(id: HexKey) = observer.onSettled(id)

                    override fun onTargetOut(
                        target: NormalizedRelayUrl,
                        why: CopyWindow.Out,
                    ) {
                        out[target] = why
                        progress.close(target)
                        observer.onTargetState(
                            target,
                            when (why) {
                                CopyWindow.Out.BEHIND, CopyWindow.Out.THROTTLED -> CopyTargetState.LATER
                                CopyWindow.Out.SILENT -> CopyTargetState.NOT_ANSWERING
                            },
                        )
                    }
                }

            /** Reads everything and waits for the last answers. Returns the targets it left behind for being slow. */
            suspend fun run(): Set<NormalizedRelayUrl> {
                if (number > 1) targets.forEach { observer.onTargetState(it, CopyTargetState.RECEIVING) }
                clientBuilder().use { reader ->
                    clientBuilder().use { writer ->
                        val window = CopyWindow(silenceMs = relayTimeoutMs, owedTo = writer::pendingPublishRelaysFor, listener = windowListener, lagMs = targetLagMs, putOffPauseMs = putOffPauseMs)
                        val targetListener = targetListener(window, writer)

                        reader.addConnectionListener(sourceListener)
                        writer.addConnectionListener(targetListener)
                        try {
                            if (spec.useNegentropy) reconcileTargets(reader, spec, targets, targetHas, observer)

                            coroutineScope {
                                val resending =
                                    launch {
                                        while (true) {
                                            delay(minOf(RESEND_TICK_MS, putOffPauseMs))
                                            window.due().forEach { (target, events) -> events.forEach { writer.publish(it, setOf(target)) } }
                                        }
                                    }

                                val semaphore = Semaphore((relaysAtOnce(MAX_CONCURRENT_RELAYS + targets.size) - targets.size).coerceAtLeast(1))
                                coroutineScope {
                                    from.forEach { source ->
                                        if (number > 1 && targets.none { needs(source, it) }) return@forEach
                                        launch { semaphore.withPermit { read(source, reader, writer, window) } }
                                    }
                                }

                                // `publish` is fire-and-forget through the client's outbox, and `use` closes the
                                // client as soon as this block returns: wait for the last answers first, or the
                                // last events are dropped with the outbox.
                                window.drain()
                                resending.cancel()
                            }
                        } finally {
                            reader.removeConnectionListener(sourceListener)
                            writer.removeConnectionListener(targetListener)
                        }
                    }
                }
                return targets.filterTo(HashSet()) { out[it] == CopyWindow.Out.BEHIND }
            }

            private suspend fun read(
                source: NormalizedRelayUrl,
                reader: INostrClient,
                writer: INostrClient,
                window: CopyWindow,
            ) {
                runningSources[source] = true
                observer.onSourceStart(source)
                val answersBefore = answers.load()
                var alive = false
                for (walk in CopyWalk.entries) {
                    val wanted = targetsOf(spec, walk, source).filterTo(HashSet()) { it in targets }
                    while (true) {
                        val reading = progress.start(walk, source, wanted) ?: break
                        val ask = askFor(spec, walk, reading.targets())
                        val filter = ask?.let { filterOf(spec, it) }
                        if (filter == null) {
                            // Every target went out since it started, or none wants these kinds.
                            if (ask == null) reading.interrupted() else reading.finished()
                            break
                        }
                        try {
                            if (readOnce(walk, source, reading, ask, filter, reader, writer, window, answersBefore)) alive = true
                            break
                        } catch (_: Narrowed) {
                            alive = true
                            reading.interrupted()
                        }
                    }
                    // A relay that can't be reached is not dialled again for the other walk. One that turned
                    // this walk down may still serve the other.
                    if (isDown(source) && closedAt[source to walk] == null) break
                }
                if (alive) served[source] = true
                // Its other walk went through, or it was fine earlier: it was cut off.
                if (served[source] != null || source in retried) deadSources.remove(source)?.let { cutSources[source] = true }
                runningSources.remove(source)
                observer.onSourceComplete(source)
            }

            /**
             * Reads [filter] from [source] over NIP-77 where it can, paging where it cannot. Returns
             * whether the source answered at all.
             */
            private suspend fun readOnce(
                walk: CopyWalk,
                source: NormalizedRelayUrl,
                reading: CopyProgress.Reading,
                ask: Ask,
                filter: Filter,
                reader: INostrClient,
                writer: INostrClient,
                window: CopyWindow,
                answersBefore: Int,
            ): Boolean {
                val asked = filter.copy(until = reading.from ?: filter.until, limit = null)

                if (spec.useNegentropy && nip77Hint(source) != false) {
                    observer.onSourceNegentropy(source, true)
                    try {
                        val synced =
                            reader.negentropySync(
                                relay = source,
                                filter = asked,
                                maxConcurrentReqs = NEGENTROPY_FETCHES,
                                fetchBatch = NEGENTROPY_FETCH_BATCH,
                                idleTimeoutMs = negentropyIdleMs,
                                wantId = { id -> wants(id, walk, source, reading) },
                            ) { event -> forward(event, walk, source, reading, writer, window) }
                        answers.plusAssign(1)
                        if (synced.downloaded >= synced.needCount - synced.skipped) {
                            reading.finished()
                            return true
                        }
                        // It named them and did not send them all. Those that came are not sent again.
                        Log.d(TAG) { "Source $source sent ${synced.downloaded} of ${synced.needCount - synced.skipped} events, paging for the rest" }
                    } catch (e: NegentropySyncException) {
                        Log.d(TAG) { "Source $source cannot reconcile, paging: ${e.reason}" }
                    }
                }

                if (spec.useNegentropy) observer.onSourceNegentropy(source, false)
                var turnedAPage = false
                val result =
                    try {
                        reader.fetchAllPages(
                            relay = source,
                            filters = listOf(asked.copy(limit = WHOLE_HISTORY)),
                            idleTimeoutMs = relayTimeoutMs,
                            onNewPage = { until ->
                                turnedAPage = true
                                answers.plusAssign(1)
                                reading.pageEnded(until)
                                observer.onSourcePage(source, until)
                            },
                            pageSize = pageSize,
                        ) { event ->
                            // Suspends while the window is full, which holds this source's next page back.
                            forward(event, walk, source, reading, writer, window)
                            if (askFor(spec, walk, reading.targets()) != ask) throw Narrowed()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Narrowed) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not page $source", e)
                        observer.onSourceError(source, e.message ?: e::class.simpleName.orEmpty())
                        null
                    }

                when (result?.end) {
                    PagedFetchResult.End.CANNOT_CONNECT -> {
                        observer.onSourceError(source, result.message.orEmpty())
                    }

                    PagedFetchResult.End.IDLE, PagedFetchResult.End.CLOSED, PagedFetchResult.End.AUTH_REQUIRED -> {
                        observer.onSourceStopped(source, result.end, result.message)
                    }

                    PagedFetchResult.End.DRAINED, PagedFetchResult.End.LIMIT_REACHED, PagedFetchResult.End.UNPAGEABLE, null -> {}
                }

                val isThrottled = result?.end == PagedFetchResult.End.CLOSED && result.message?.startsWith(RATE_LIMITED) == true
                val underWay = turnedAPage || reading.from != null || (result?.downloaded ?: 0) > 0
                val over =
                    when (result?.end) {
                        // An AUTH it wants for more is not something a later try changes.
                        PagedFetchResult.End.DRAINED, PagedFetchResult.End.LIMIT_REACHED, PagedFetchResult.End.AUTH_REQUIRED -> true

                        // With nothing delivered, the page was lost on the way here.
                        PagedFetchResult.End.UNPAGEABLE -> result.downloaded > 0

                        // Closing on the same page twice is as far as it goes, unless it only wants a pause.
                        PagedFetchResult.End.CLOSED -> !isThrottled && closedAt[source to walk] == reading.at

                        PagedFetchResult.End.IDLE, PagedFetchResult.End.CANNOT_CONNECT, null -> false
                    }
                val isReached = over || underWay || result?.end == PagedFetchResult.End.CLOSED
                val isAlone = answers.load() == answersBefore
                if (isReached) answers.plusAssign(1)
                if (result?.end == PagedFetchResult.End.CLOSED) closedAt[source to walk] = reading.at
                if (over) {
                    reading.finished()
                } else {
                    reading.interrupted()
                    if (underWay) cutSources[source] = true else deadSources[source] = isThrottled || (!isReached && isAlone)
                }
                return over || underWay
            }

            /** Whether [id], which [source] holds, has to be downloaded from it. */
            private fun wants(
                id: HexKey,
                walk: CopyWalk,
                source: NormalizedRelayUrl,
                reading: CopyProgress.Reading,
            ): Boolean {
                val foundHere = foundBy.getValue(walk)
                val open = reading.targets()
                if (open.isEmpty() || (id in foundHere && passedOver(walk, id, open).isEmpty())) return false
                if (targets.isEmpty() || targetsLacking(id, targets).isNotEmpty()) return true
                foundHere.add(id)
                if (found.add(id)) {
                    targets.forEach { answer(id, it, CopyOutcome.ALREADY_THERE, null) }
                    observer.onSkippedEverywhere(id, source)
                }
                return false
            }

            private suspend fun forward(
                event: Event,
                walk: CopyWalk,
                source: NormalizedRelayUrl,
                reading: CopyProgress.Reading,
                writer: INostrClient,
                window: CopyWindow,
            ) {
                answers.plusAssign(1)
                val categories = categoriesOf(spec, event)
                if (categories.isEmpty()) return
                val isNew = found.add(event.id)
                // The user's own events that tag them come in both walks, and count in the first.
                val inBoth = walk == CopyWalk.TAGGED && CopyCategory.AUTHORED in categories && targetsOf(spec, CopyWalk.AUTHORED, source).isNotEmpty()
                if (isNew || (number == 1 && !inBoth)) observer.onEventFound(event, source, categories, isNew)
                val wanted =
                    when (walk) {
                        CopyWalk.AUTHORED -> {
                            if (CopyCategory.AUTHORED in categories) spec.targets.authored else emptySet()
                        }

                        CopyWalk.TAGGED -> {
                            val tagged =
                                if (CopyCategory.DMS in categories) {
                                    spec.targets.dms
                                } else if (CopyCategory.MENTIONS in categories) {
                                    spec.targets.mentions
                                } else {
                                    emptySet()
                                }
                            // The other walk took care of these.
                            if (event.id in foundBy.getValue(CopyWalk.AUTHORED)) tagged - spec.targets.authored else tagged
                        }
                    }
                val mine = wanted.filterTo(HashSet()) { it in targets }
                var needed = reading.lacking(event.createdAt, mine)
                if (event.id !in foundBy.getValue(walk)) {
                    // Before the event counts as found, so that a source serving it at the same time sees it.
                    mine.forEach { if (it !in needed && it in owed.getValue(walk) && !progress.isClosed(it)) passedOver.getValue(walk).getOrPut(it) { CompactIdSet() }.add(event.id) }
                }
                if (!foundBy.getValue(walk).add(event.id)) {
                    needed = passedOver(walk, event.id, needed).filterTo(HashSet()) { madeUp.getValue(walk).getOrPut(it) { CompactIdSet() }.add(event.id) }
                }
                val lacking = targetsLacking(event.id, needed)
                (needed - lacking).forEach { answer(event.id, it, CopyOutcome.ALREADY_THERE, source) }
                if (lacking.isEmpty()) return

                val ticket = reading.open(lacking)
                val sendTo =
                    try {
                        window.admit(event, source, lacking) { target, end ->
                            // Lost a second time by a relay that still answers the others: it is the event.
                            val hopeless = end == CopyWindow.End.LOST && out[target] == null && !lostBefore.getOrPut(target) { CompactIdSet() }.add(event.id)
                            if (hopeless) answer(event.id, target, CopyOutcome.REFUSED, source)
                            ticket.end(target, delivered = end == CopyWindow.End.ANSWERED || hopeless)
                        }
                    } catch (e: Throwable) {
                        // The socket this came in on was replaced while it waited. It is served again, and
                        // has to be sent then.
                        lacking.forEach {
                            passedOver.getValue(walk).getOrPut(it) { CompactIdSet() }.add(event.id)
                            ticket.end(it, delivered = false)
                        }
                        throw e
                    }
                (lacking - sendTo).forEach { ticket.end(it, delivered = false) }
                if (sendTo.isNotEmpty()) {
                    // Before the publish: an open socket writes (and may answer) inside it.
                    observer.onPublished(event, categories, sendTo)
                    val now = sendTo - window.hold(event.id, sendTo)
                    if (now.isNotEmpty()) writer.publish(event, now)
                }
            }
        }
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
                    window.refusedForNow(msg.eventId, relay.url, msg.retryAfterMs ?: 0, throttled = msg.message.startsWith(RATE_LIMITED), message = msg.message)
                }

                // Without a back-off, or after too many of them, the client drops the event. It is still
                // no verdict on it.
                !msg.success && msg.message.startsWith(RATE_LIMITED) -> {
                    window.putOff(msg.eventId, relay.url, msg.message)
                }

                !msg.success -> {
                    window.answered(msg.eventId, relay.url, CopyOutcome.REFUSED, msg.message)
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
        targets: Set<NormalizedRelayUrl>,
        targetHas: ConcurrentMap<NormalizedRelayUrl, CompactIdSet>,
        observer: CopyObserver,
    ) {
        targets.forEach { target ->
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
}
