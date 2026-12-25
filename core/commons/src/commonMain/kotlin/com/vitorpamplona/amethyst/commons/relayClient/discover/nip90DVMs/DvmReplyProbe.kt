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
package com.vitorpamplona.amethyst.commons.relayClient.discover.nip90DVMs

import com.vitorpamplona.amethyst.commons.model.DVM_REPLY_MAX_AGE_SECONDS
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.hasFreshDvmHeartbeat
import com.vitorpamplona.amethyst.commons.model.nip90DVMs.DvmReplyRegistry
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.taggedAs
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryResponse.DvmContentDiscoveryResponseEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Several relays refuse a REQ with more filters than this (`max_filters: 10`, or 21 refused). */
private const val MAX_FILTERS_PER_REQ = 10

/** The wall-clock bound of one round: a relay that never answers costs this, not the whole pass. */
private const val ROUND_TIMEOUT_MS = 8_000L

/** How long a round waits on silence before it gives up on the relays that have not answered. */
private const val ROUND_IDLE_TIMEOUT_MS = 3_000L

/** How often the probe runs while the DVM tab is shown, and how long a key asked on a relay is not asked there again. */
private const val PASS_INTERVAL_SECONDS = 300L

/**
 * How long the announcement set and the relay lists must stay still before a pass runs for the
 * keys they made askable. The first seconds on the tab bring dozens of changes.
 */
private const val CHANGE_SETTLE_MS = 1_500L

/**
 * What one probe pass asks: [rounds] are sent one after the other, each holding at most one
 * chunk per relay, so no relay ever sees more than one probe REQ at a time.
 */
class DvmReplyProbePlan(
    val rounds: List<Map<NormalizedRelayUrl, List<Filter>>>,
    /** DVM keys that are in some round. */
    val asked: Set<HexKey>,
    /** DVM keys with no known relay (no outbox list, no hint): in no round. */
    val withoutRelay: Set<HexKey>,
    /** DVM keys whose relays all fell outside the relay cap: in no round. */
    val beyondRelayCap: Set<HexKey>,
    /** DVM keys left out because they were asked on each of their relays within the interval. */
    val askedRecently: Set<HexKey>,
)

/**
 * Plans one pass of the reply probe: for each content-discovery DVM with no fresh heartbeat, ask
 * its relays for its newest result (kind 6300) within [DVM_REPLY_MAX_AGE_SECONDS], one filter per DVM key with
 * `limit 1`. A shared filter with a summed limit would not do: a result is not replaceable, and
 * a busy DVM (Primal answers several requests a second) would fill it and starve the others. A key
 * whose reply is already known is asked only for a newer one ([latestReplyAt]).
 *
 * Relays and their cap are the heartbeat fetcher's ([rankedDvmRelays]). A key already asked on a
 * relay within the interval ([askedRecently]) is not asked there again, so a pass run because a
 * relay list arrived asks only what became askable. Each relay's remaining keys go in chunks of
 * [maxFiltersFor] that relay; round `i` holds every relay's chunk `i`. Equal input gives equal
 * rounds, so two passes over an unchanged list send equal REQs. Sends nothing when every DVM has a
 * fresh beat or was just asked.
 */
fun dvmReplyProbePlan(
    announcements: List<AppDefinitionEvent>,
    hasFreshBeat: (AppDefinitionEvent) -> Boolean,
    outboxRelaysFor: (HexKey) -> Collection<NormalizedRelayUrl>,
    now: Long,
    latestReplyAt: (HexKey) -> Long? = { null },
    maxFiltersFor: (NormalizedRelayUrl) -> Int = { MAX_FILTERS_PER_REQ },
    askedRecently: (NormalizedRelayUrl, HexKey) -> Boolean = { _, _ -> false },
): DvmReplyProbePlan {
    // One key may announce several DVMs; a beat is per announcement, a reply per key. Ask for a
    // key while any of its announcements lacks a fresh beat.
    val keys = announcements.filterNot(hasFreshBeat).map { it.pubKey }.distinct()

    val windowStart = now - DVM_REPLY_MAX_AGE_SECONDS
    // Ranked over every key, before the recently asked ones are left out, so the relay set a pass
    // uses does not shift with what the previous pass happened to ask.
    val ranked = rankedDvmRelays(keys, outboxRelaysFor)
    val chunksByRelay =
        ranked.mapNotNull { (relay, relayKeys) ->
            relayKeys
                .filterNot { askedRecently(relay, it) }
                .ifEmpty { null }
                ?.let { relay to it.chunked(maxFiltersFor(relay).coerceIn(1, MAX_FILTERS_PER_REQ)) }
        }

    val rounds =
        (0 until (chunksByRelay.maxOfOrNull { it.second.size } ?: 0)).map { round ->
            chunksByRelay
                .mapNotNull { (relay, chunks) ->
                    chunks.getOrNull(round)?.let { chunk ->
                        relay to chunk.map { newestReplyFilter(it, maxOf(windowStart, (latestReplyAt(it) ?: 0L) + 1)) }
                    }
                }.toMap()
        }

    val asked = chunksByRelay.flatMapTo(mutableSetOf()) { (_, chunks) -> chunks.flatten() }
    val withoutRelay = keys.filterTo(mutableSetOf()) { outboxRelaysFor(it).isEmpty() }
    val onRankedRelays = ranked.flatMapTo(mutableSetOf()) { it.second }
    return DvmReplyProbePlan(
        rounds = rounds,
        asked = asked,
        withoutRelay = withoutRelay,
        beyondRelayCap = keys.toSet() - onRankedRelays - withoutRelay,
        askedRecently = onRankedRelays - asked,
    )
}

/**
 * When each DVM key was last asked on each relay, so a key is asked on a relay at most once per
 * [intervalSeconds]. A round is recorded only once it is done, with the time its pass started: a
 * round cancelled half-way counts for nothing, and the next timed pass, one interval after the
 * last one ended, finds every key due again. Not thread-safe: the probe holds its lock around it.
 */
class DvmAskLog(
    private val intervalSeconds: Long,
) {
    private val askedAt = HashMap<Pair<NormalizedRelayUrl, HexKey>, Long>()

    fun wasAskedRecently(
        relay: NormalizedRelayUrl,
        key: HexKey,
        now: Long,
    ): Boolean = askedAt[relay to key]?.let { it > now - intervalSeconds } == true

    fun record(
        round: Map<NormalizedRelayUrl, List<Filter>>,
        at: Long,
    ) {
        askedAt.entries.removeAll { it.value <= at - intervalSeconds }
        round.forEach { (relay, filters) -> filters.forEach { filter -> filter.authors?.forEach { askedAt[relay to it] = at } } }
    }
}

private fun newestReplyFilter(
    key: HexKey,
    since: Long,
) = Filter(
    kinds = listOf(DvmContentDiscoveryResponseEvent.KIND),
    authors = listOf(key),
    limit = 1,
    since = since,
)

/**
 * The reply probe that runs while Discover › Feed Algorithms is on screen: passes of
 * [dvmReplyProbePlan], each round a one-shot fetch that closes once its relays answered.
 *
 * Never a standing subscription: a live REQ on a busy DVM's key would stream every feed it sends.
 * What it fetches goes through the client's cache connector like any event: verified, stored as a
 * note and recorded in [DvmReplyRegistry] by EventCache. Storing replies to other people's requests
 * is harmless: every reader of a cached result ties it to a request of ours (the request's `e` tag,
 * or our key in its `p` tag), so a stranger's feed is never shown as ours.
 */
class DvmReplyProbe(
    private val client: INostrClient,
    private val sources: DvmHeartbeatSources,
    private val hasFreshBeat: (AppDefinitionEvent) -> Boolean = { LocalCache.hasFreshDvmHeartbeat(it) },
) {
    private val taggedClient = client.taggedAs(SubPurpose.DISCOVER_FEED, "DVM replies")

    // Guards the ask log and the pass itself: one pass at a time per probe.
    private val passLock = Mutex()
    private val askLog = DvmAskLog(PASS_INTERVAL_SECONDS)

    /**
     * Runs passes until cancelled: one at once, one every five minutes, and one whenever the
     * announcement set or the relay lists ([DvmHeartbeatSources.changes]) have settled after a
     * change. The pass at tab open sees only what loaded in the first seconds; the change passes ask
     * the keys that became askable since, without waiting five minutes. A key is asked on a relay
     * at most once per interval, so leaving the tab and coming back sends nothing new.
     */
    @OptIn(FlowPreview::class)
    suspend fun runWhileShown(): Unit =
        coroutineScope {
            launch {
                sources.changes.merge().debounce(CHANGE_SETTLE_MS).collect {
                    passLock.withLock { runPass(logWhenIdle = false) }
                }
            }
            while (true) {
                passLock.withLock { runPass() }
                delay(PASS_INTERVAL_SECONDS * 1000)
            }
        }

    /**
     * Runs one pass over the keys not asked within the interval and returns how many of them a reply
     * arrived from. Sends nothing when no key is due, and then logs only if [logWhenIdle].
     */
    suspend fun runPass(
        now: Long = TimeUtils.now(),
        logWhenIdle: Boolean = true,
    ): Int {
        val plan =
            dvmReplyProbePlan(
                announcements = sources.announcements(),
                hasFreshBeat = hasFreshBeat,
                outboxRelaysFor = sources.outboxRelaysFor,
                now = now,
                latestReplyAt = DvmReplyRegistry::latestAt,
                maxFiltersFor = { client.maxFilters(it) ?: MAX_FILTERS_PER_REQ },
                askedRecently = { relay, key -> askLog.wasAskedRecently(relay, key, now) },
            )
        // The client's cache connector consumes every event the fetch receives: it verifies each
        // result, and EventCache records it in DvmReplyRegistry. The hook only counts what came.
        val received = mutableSetOf<HexKey>()
        plan.rounds.forEach { round ->
            runCatchingCancellable {
                withTimeoutOrNull(ROUND_TIMEOUT_MS) {
                    taggedClient.fetchAllWithHooks(round, idleTimeoutMs = ROUND_IDLE_TIMEOUT_MS) { _, event ->
                        if (event.kind == DvmContentDiscoveryResponseEvent.KIND && event.pubKey in plan.asked) received.add(event.pubKey)
                        false
                    }
                }
            }.onFailure { Log.w(TAG, "DVM reply probe round failed", it) }
            askLog.record(round, now)
        }
        if (plan.rounds.isEmpty() && !logWhenIdle) return 0
        Log.d(TAG) {
            "DVM reply probe: asked ${plan.asked.size} DVMs on ${plan.rounds.firstOrNull()?.size ?: 0} relays in ${plan.rounds.size} rounds, " +
                "received replies from ${received.size}; ${plan.withoutRelay.size} DVMs with no known relay, ${plan.beyondRelayCap.size} beyond the relay cap, " +
                "${plan.askedRecently.size} already asked in the last ${PASS_INTERVAL_SECONDS}s"
        }
        return received.size
    }

    companion object {
        private const val TAG = "DvmReplyProbe"
    }
}
