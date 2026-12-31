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
package com.vitorpamplona.amethyst.commons.relayClient.connectionlimit

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.innermostSigner
import com.vitorpamplona.cordn.client.CoordinatorConfig
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip46RemoteSigner.signer.NostrSignerRemote
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Which relays deserve a connection that stays open when the platform allows only a few. */
class RelayPriorities(
    /** The relays the user's own account can't do without, the most important first. */
    val essential: Set<NormalizedRelayUrl>,
    /** The follows who write on each relay. */
    val coverage: Map<NormalizedRelayUrl, Set<HexKey>>,
) {
    companion object {
        val EMPTY = RelayPriorities(emptySet(), emptyMap())
    }
}

/**
 * The relays to keep open with [slots] connections: the essential ones in order, then the ones that
 * together reach the most follows. A follow is worth reaching on two relays, the second for less.
 * Shorter than [slots] when no other relay adds anyone.
 */
fun RelayPriorities.permanentRelays(slots: Int): List<NormalizedRelayUrl> {
    if (slots <= 0) return emptyList()
    val picked = essential.take(slots)
    if (picked.size == slots || coverage.isEmpty()) return picked
    return picked + RelayCoverage(coverage).pick(slots - picked.size, alreadyOpen = picked)
}

/** What reaching a follow for the first time is worth, against [SECOND_COPY] for the second. */
private const val FIRST_COPY = 4
private const val SECOND_COPY = 1

/**
 * Greedy maximum coverage. Every follow points back at its relays, so opening a relay updates what
 * the others would still add. A follow changes that at most twice, which keeps the whole pick linear
 * in the number of (relay, follow) pairs.
 */
private class RelayCoverage(
    coverage: Map<NormalizedRelayUrl, Set<HexKey>>,
) {
    /** Most follows first, then by url: the order that settles ties. */
    private val relays = coverage.keys.sortedWith(compareByDescending<NormalizedRelayUrl> { coverage.getValue(it).size }.thenBy { it.url })

    private val followIds = HashMap<HexKey, Int>()
    private val followsOf =
        Array(relays.size) { relay ->
            val follows = coverage.getValue(relays[relay])
            val ids = IntArray(follows.size)
            var next = 0
            follows.forEach { ids[next++] = followIds.getOrPut(it) { followIds.size } }
            ids
        }

    /** The relays of follow `f` are `relaysOf[relaysStart[f]]` up to, not including, `relaysOf[relaysStart[f + 1]]`. */
    private val relaysStart = IntArray(followIds.size + 1)
    private val relaysOf: IntArray

    private val copies = IntArray(followIds.size)
    private val isOpen = BooleanArray(relays.size)

    /** What opening each relay would add now. */
    private val gain = IntArray(relays.size) { followsOf[it].size * FIRST_COPY }

    init {
        for (follows in followsOf) for (follow in follows) relaysStart[follow + 1]++
        for (follow in 1 until relaysStart.size) relaysStart[follow] += relaysStart[follow - 1]

        relaysOf = IntArray(relaysStart.last())
        val next = relaysStart.copyOf()
        for (relay in followsOf.indices) for (follow in followsOf[relay]) relaysOf[next[follow]++] = relay
    }

    fun pick(
        count: Int,
        alreadyOpen: Collection<NormalizedRelayUrl>,
    ): List<NormalizedRelayUrl> {
        val open = alreadyOpen.toHashSet()
        for (relay in relays.indices) if (relays[relay] in open) open(relay)

        val picked = ArrayList<NormalizedRelayUrl>()
        while (picked.size < count) {
            val best = best()
            if (best < 0) break
            open(best)
            picked.add(relays[best])
        }
        return picked
    }

    private fun best(): Int {
        var best = -1
        var bestGain = 0
        for (relay in gain.indices) {
            if (!isOpen[relay] && gain[relay] > bestGain) {
                best = relay
                bestGain = gain[relay]
            }
        }
        return best
    }

    private fun open(relay: Int) {
        isOpen[relay] = true
        for (follow in followsOf[relay]) {
            val lost =
                when (copies[follow]++) {
                    0 -> FIRST_COPY - SECOND_COPY
                    1 -> SECOND_COPY
                    else -> continue
                }
            for (i in relaysStart[follow] until relaysStart[follow + 1]) gain[relaysOf[i]] -= lost
        }
    }
}

/** How many relays of one list are essential: enough for redundancy, without one long list taking every slot. */
private const val MAX_OF_MAIN_LIST = 3
private const val MAX_OF_SECONDARY_LIST = 2
private const val MAX_OF_GROUPS = 4

/**
 * [account]'s priorities, live. A list with defaults (inbox, outbox, index, search) counts with them,
 * since those are the relays the app uses. Blocked relays are left out. Not debounced: it emits often
 * while the lists load.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun relayPrioritiesFlow(account: Account): Flow<RelayPriorities> =
    account.blockedRelayList.flow.flatMapLatest { blocked ->
        combine(
            combine(essentialLists(account, blocked)) { lists -> lists.asList().flatten() }.distinctUntilChanged(),
            account.followsPerRelay,
        ) { essential, follows ->
            RelayPriorities(
                // A remote signer has no flow for its relays, so they are read each time. Without them nothing gets signed.
                essential = LinkedHashSet(account.remoteSignerRelays() - blocked).apply { addAll(essential) },
                coverage = if (blocked.any { it in follows }) follows - blocked else follows,
            )
        }
    }

private fun Account.remoteSignerRelays(): Set<NormalizedRelayUrl> = (signer.innermostSigner() as? NostrSignerRemote)?.relays ?: emptySet()

/** The account's lists after the remote signer's, the most important first. */
private fun essentialLists(
    account: Account,
    blocked: Set<NormalizedRelayUrl>,
): List<Flow<List<NormalizedRelayUrl>>> {
    fun Flow<Collection<NormalizedRelayUrl>>.top(max: Int): Flow<List<NormalizedRelayUrl>> = map { relays -> relays.filter { it !in blocked }.distinct().take(max) }

    return listOf(
        account.dmRelayList.flow.top(MAX_OF_MAIN_LIST),
        account.nip65RelayList.inboxFlow.top(MAX_OF_MAIN_LIST),
        account.nip65RelayList.outboxFlow.top(MAX_OF_MAIN_LIST),
        account.proxyRelayList.flow.top(MAX_OF_MAIN_LIST),
        walletRelays(account).top(MAX_OF_SECONDARY_LIST),
        bunkerAppRelays(account).top(MAX_OF_SECONDARY_LIST),
        groupsPerRelay(account).map { groups -> RelayPriorities(emptySet(), groups - blocked).permanentRelays(MAX_OF_GROUPS) },
        account.privateStorageRelayList.flow.top(MAX_OF_SECONDARY_LIST),
        account.localRelayList.flow.top(MAX_OF_SECONDARY_LIST),
        account.indexerRelayList.flow.top(MAX_OF_SECONDARY_LIST),
        account.searchRelayList.flow.top(MAX_OF_SECONDARY_LIST),
    )
}

/** The relays of the NWC wallets, the one that pays first. */
private fun walletRelays(account: Account): Flow<List<NormalizedRelayUrl>> =
    combine(account.settings.payingNwcWalletFlow(), account.settings.nwcWallets) { paying, all ->
        (listOfNotNull(paying) + all).map { it.uri.relayUri }
    }

/** Where paired apps reach this account when it signs for them, besides its inbox. */
private fun bunkerAppRelays(account: Account): Flow<Set<NormalizedRelayUrl>> =
    combine(account.settings.nip46SignerEnabled, account.nip46Signer.listeningRelays, account.nip65RelayList.inboxFlow) { enabled, listening, inbox ->
        if (enabled) listening - inbox else emptySet()
    }

/** The joined groups on each relay: NIP-29, Concord, Marmot and the cordn coordinators, which no relay list of the user names. */
private fun groupsPerRelay(account: Account): Flow<Map<NormalizedRelayUrl, Set<String>>> =
    combine(
        account.relayGroupList.liveRelayGroupIds,
        account.concordChannelList.liveCommunities,
        marmotGroupRelays(account),
        account.cordnRuntime?.coordinators ?: flowOf(emptyList<CoordinatorConfig>()),
    ) { relayGroups, communities, marmotGroups, coordinators ->
        val groups = LinkedHashMap<NormalizedRelayUrl, MutableSet<String>>()

        fun add(
            relay: NormalizedRelayUrl?,
            group: String,
        ) {
            if (relay != null) groups.getOrPut(relay) { HashSet() }.add(group)
        }

        // The same NIP-29 id on two hosts is two groups.
        relayGroups.forEach { add(it.relayUrl, it.relayUrl.url + it.id) }
        communities.forEach { community -> community.relays.forEach { add(RelayUrlNormalizer.normalizeOrNull(it), community.id) } }
        marmotGroups.forEach { (id, relays) -> relays.forEach { add(RelayUrlNormalizer.normalizeOrNull(it), id) } }
        coordinators.forEach { coordinator -> coordinator.relays.forEach { add(it, coordinator.pubKey) } }
        groups
    }

/** The Marmot groups the user takes part in, not the ones strangers invited them to. Changes only with their relays, not with every message. */
private fun marmotGroupRelays(account: Account): Flow<Map<HexKey, List<String>>> =
    account.marmotGroupList
        .knownSplit(account.kind3FollowList.flow.map { it.authors })
        .map { split -> split.known.associate { (id, room) -> id to room.relays.value } }
        .distinctUntilChanged()
