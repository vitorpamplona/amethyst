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
package com.vitorpamplona.amethyst.commons.relayClient.user.watchers

import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.ICacheProvider
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.SingleSubEoseManager
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderAccount
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderQueryState
import com.vitorpamplona.amethyst.commons.relays.MutableTime
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.concurrent.Volatile

class UserReportsSubAssembler(
    client: INostrClient,
    val cache: ICacheProvider,
    allKeys: () -> Set<UserFinderQueryState>,
) : SingleSubEoseManager<UserFinderQueryState>(client, allKeys) {
    override fun newEose(
        relay: NormalizedRelayUrl,
        time: Long,
        filters: List<Filter>?,
    ) {
        filters?.forEach { filter ->
            // Cut at its limit: the users it names may lack older events.
            if (wasCut(relay, filter)) return@forEach
            filter.tags?.get("p")?.forEach {
                val targetUser = cache.getUserIfExists(it)
                targetUser?.reportsOrNull()?.latestEOSEs?.newEose(relay, time)
            }
        }
        super.newEose(relay, time, filters)
    }

    override fun updateFilter(
        keys: List<UserFinderQueryState>,
        since: SincePerRelayMap?,
    ): List<RelayBasedFilter>? {
        if (keys.isEmpty()) {
            sortedFollows = emptyMap()
            return null
        }

        val accounts = keys.mapTo(mutableSetOf()) { it.account }

        // Ignore reports for people that we are following.
        val targets = Targets(keys.mapTo(mutableSetOf()) { it.user })

        val before = sortedFollows
        val follows =
            accounts.associateWith { account ->
                val declared = account.declaredFollowsByOutboxRelay()
                before[account]?.takeIf { it.source === declared } ?: SortedFollows(declared, declared.mapValues { it.value.sorted() })
            }
        sortedFollows = follows

        // One pass per account, never a union. "Whose follows wrote this report" is the whole point of
        // the filter, so merging every logged-in account's follow list into one per-relay map both made
        // the result unattributable and asked one account's follows of another account's outbox relays.
        return follows.flatMap { (account, sorted) -> filtersFor(account, sorted, targets) }.ifEmpty { null }
    }

    /**
     * An account's follows by relay, sorted once for as long as its outbox map [source] stands: a
     * pass per scroll asks every one of those relays, and the map holds every follow several times.
     */
    private class SortedFollows(
        val source: Map<NormalizedRelayUrl, Set<HexKey>>,
        val byRelay: Map<NormalizedRelayUrl, List<HexKey>>,
    )

    // Only the accounts of the last pass, replaced whole.
    @Volatile
    private var sortedFollows: Map<UserFinderAccount, SortedFollows> = emptyMap()

    private fun filtersFor(
        account: UserFinderAccount,
        follows: SortedFollows,
        targets: Targets,
    ): List<RelayBasedFilter> {
        val accountPubKey = account.userFinderPubkeyHex

        return follows.byRelay.flatMap { (relay, trustedAccounts) ->
            // this relay + accounts are where we could find reports.
            // we might have already loaded them, so let's separate new targets that were checked before from the others
            val split = targets.on(relay)
            listOfNotNull(
                filterReportsToKeysFromTrusted(
                    targets = split.unanswered,
                    trustedAccounts = trustedAccounts,
                    relay = relay,
                    since = null,
                    accountPubKey = accountPubKey,
                ),
                filterReportsToKeysFromTrusted(
                    targets = split.answered,
                    trustedAccounts = trustedAccounts,
                    relay = relay,
                    since = split.since,
                    accountPubKey = accountPubKey,
                ),
            )
        }
    }

    /** The users one pass asks about, sorted once for all the relays it asks. */
    private class Targets(
        users: Set<User>,
    ) {
        private val sorted = users.sortedBy { it.pubkeyHex }
        private val pubkeys = sorted.map { it.pubkeyHex }

        // Copy-on-write maps. reports() also makes the cache that the answers are recorded on.
        private val answeredBy = sorted.map { it.reports().latestEOSEs.since() }

        private val nobodyAnswered = Split(pubkeys, emptyList(), null)

        /** Who [relay] has not answered for yet, who it has, and the oldest time it did. */
        class Split(
            val unanswered: List<HexKey>,
            val answered: List<HexKey>,
            val since: Long?,
        )

        // Several accounts ask many of the same relays about the same users.
        private val splits = HashMap<NormalizedRelayUrl, Split>()

        fun on(relay: NormalizedRelayUrl): Split = splits.getOrPut(relay) { splitOn(relay) }

        private fun splitOn(relay: NormalizedRelayUrl): Split {
            var count = 0
            var since = Long.MAX_VALUE
            val times = arrayOfNulls<MutableTime>(pubkeys.size)
            for (i in answeredBy.indices) {
                val eoses = answeredBy[i]
                if (eoses.isEmpty()) continue
                val eose = eoses[relay] ?: continue
                times[i] = eose
                count++
                since = minOf(since, eose.time)
            }
            // The usual cases share the whole list instead of copying it for every relay.
            if (count == 0) return nobodyAnswered
            if (count == pubkeys.size) return Split(emptyList(), pubkeys, since)
            return Split(
                unanswered = pubkeys.filterIndexed { i, _ -> times[i] == null },
                answered = pubkeys.filterIndexed { i, _ -> times[i] != null },
                since = since,
            )
        }
    }

    override fun distinct(key: UserFinderQueryState) = key.user
}
