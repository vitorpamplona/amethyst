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

import com.vitorpamplona.amethyst.commons.model.nip90DVMs.DvmReplyRegistry
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.taggedAs
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryResponse.DvmContentDiscoveryResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.dvmHeartbeat.DvmHeartbeatEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.withTimeoutOrNull

/** Several relays refuse a REQ with more filters than this (`max_filters: 10`, or 21 refused). */
internal const val MAX_FILTERS_PER_REQ = 10

/** The wall-clock bound of one round: a relay that never answers costs this, not the whole pass. */
private const val ROUND_TIMEOUT_MS = 8_000L

/** How long a round waits on silence before it gives up on the relays that have not answered. */
private const val ROUND_IDLE_TIMEOUT_MS = 3_000L

/**
 * What one probe pass asks: [rounds] are sent one after the other, each holding at most
 * [MAX_FILTERS_PER_REQ] filters per relay, so no relay ever sees more than one probe REQ at a time.
 */
class DvmReplyProbePlan(
    val rounds: List<Map<NormalizedRelayUrl, List<Filter>>>,
    /** DVM keys that are in some round. */
    val asked: Set<HexKey>,
    /** DVM keys with no known relay (no outbox list, no hint): in no round. */
    val withoutRelay: Set<HexKey>,
    /** DVM keys whose relays all fell outside the relay cap: in no round. */
    val beyondRelayCap: Set<HexKey>,
)

/**
 * Plans one pass of the reply probe: for each content-discovery DVM with no fresh heartbeat, ask
 * its relays for its newest result (kind 6300) of the last 900s, one filter per DVM key with
 * `limit 1`. A shared filter with a summed limit would not do: a result is not replaceable, and
 * a busy DVM (Primal answers several requests a second) would fill it and starve the others.
 *
 * Relays come from [outboxRelaysFor] and are ranked by coverage and capped at [maxRelays], as the
 * heartbeat fetcher's are. Each relay's keys, sorted, go in chunks of [maxFiltersPerReq]; round
 * `i` holds every relay's chunk `i`. Equal input gives equal rounds, so two passes over an
 * unchanged list send equal REQs. Sends nothing when every DVM has a fresh beat.
 */
fun dvmReplyProbePlan(
    announcements: List<AppDefinitionEvent>,
    hasFreshBeat: (AppDefinitionEvent) -> Boolean,
    outboxRelaysFor: (HexKey) -> Collection<NormalizedRelayUrl>,
    now: Long,
    maxRelays: Int = MAX_OUTBOX_RELAYS,
    maxFiltersPerReq: Int = MAX_FILTERS_PER_REQ,
): DvmReplyProbePlan {
    // One key may announce several DVMs; a beat is per announcement, a reply per key. Ask for a
    // key while any of its announcements lacks a fresh beat.
    val keys = announcements.filterNot(hasFreshBeat).mapTo(sortedSetOf()) { it.pubKey }

    val keysByRelay = mutableMapOf<NormalizedRelayUrl, MutableSet<HexKey>>()
    val withoutRelay = mutableSetOf<HexKey>()
    keys.forEach { key ->
        val relays = outboxRelaysFor(key)
        if (relays.isEmpty()) withoutRelay.add(key)
        relays.forEach { keysByRelay.getOrPut(it) { sortedSetOf() }.add(key) }
    }

    val since = now - DvmHeartbeatEvent.MAX_AGE_SECONDS
    val chunksByRelay =
        keysByRelay.entries
            .sortedWith(compareByDescending<Map.Entry<NormalizedRelayUrl, Set<HexKey>>> { it.value.size }.thenBy { it.key.url })
            .take(maxRelays)
            .map { (relay, relayKeys) -> relay to relayKeys.chunked(maxFiltersPerReq) }

    val roundCount = chunksByRelay.maxOfOrNull { it.second.size } ?: 0
    val rounds =
        (0 until roundCount).map { round ->
            chunksByRelay
                .mapNotNull { (relay, chunks) -> chunks.getOrNull(round)?.let { relay to it } }
                .associate { (relay, chunk) -> relay to chunk.map { newestReplyFilter(it, since) } }
        }

    val asked = chunksByRelay.flatMapTo(mutableSetOf()) { (_, chunks) -> chunks.flatten() }
    return DvmReplyProbePlan(rounds, asked, withoutRelay, keys - asked - withoutRelay)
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
 * The reply probe that runs while Discover › Feed Algorithms is on screen: one pass of
 * [dvmReplyProbePlan], each round a one-shot fetch that closes once its relays answered.
 *
 * Never a standing subscription: a live REQ on a busy DVM's key would stream every feed it sends.
 * The fetched results are verified and recorded in [DvmReplyRegistry], then dropped: each one
 * carries a whole feed nobody asked to see, so none goes into the cache.
 */
class DvmReplyProbe(
    client: INostrClient,
    private val sources: DvmHeartbeatSources,
    private val hasFreshBeat: (AppDefinitionEvent) -> Boolean,
) {
    private val client = client.taggedAs(SubPurpose.DISCOVER_FEED, "DVM replies")

    /** Runs one pass and returns how many DVM keys it found a recent reply for. */
    suspend fun runPass(now: Long = TimeUtils.now()): Int {
        val plan = dvmReplyProbePlan(sources.announcements(), hasFreshBeat, sources.outboxRelaysFor, now)
        val found = mutableSetOf<HexKey>()
        plan.rounds.forEach { round ->
            runCatchingCancellable {
                withTimeoutOrNull(ROUND_TIMEOUT_MS) {
                    client.fetchAllWithHooks(round, idleTimeoutMs = ROUND_IDLE_TIMEOUT_MS) { _, event ->
                        if (event.kind == DvmContentDiscoveryResponseEvent.KIND &&
                            event.pubKey in plan.asked &&
                            event.createdAt > (DvmReplyRegistry.latestAt(event.pubKey) ?: 0L) &&
                            event.verify()
                        ) {
                            DvmReplyRegistry.record(event.pubKey, event.createdAt)
                            found.add(event.pubKey)
                        }
                        // Recorded here and dropped: not kept in the fetch's result either.
                        false
                    }
                }
            }.onFailure { Log.w(TAG, "DVM reply probe round failed", it) }
        }
        Log.d(TAG) {
            "DVM reply probe: asked ${plan.asked.size} DVMs on ${plan.rounds.firstOrNull()?.size ?: 0} relays in ${plan.rounds.size} rounds, " +
                "found ${found.size} recent replies; ${plan.withoutRelay.size} DVMs with no known relay, ${plan.beyondRelayCap.size} beyond the relay cap"
        }
        return found.size
    }

    companion object {
        private const val TAG = "DvmReplyProbe"
    }
}
