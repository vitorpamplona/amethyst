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
package com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.buzz

import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.PerUserEoseManager
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.RelayCursorHolder
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.AccountQueryState
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.ExplainedFilter
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.buzz.lmLiveMentions.LiveMentionsDescriptor
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.client.subscriptions.Subscription
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** How far back the first read of a workspace's mentions reaches, before its cursor exists. */
private const val COLD_START_WINDOW_SECS = 7 * 24 * 60 * 60L

/**
 * The NIP-LM read for one workspace relay: the relay's marked `#p` filter, the only filter in its
 * REQ, so mentions of me in *any* channel I can read arrive live, not only in the channels whose
 * tails are open. Empty when the relay does not advertise `buzz-live-mentions`.
 */
fun filterBuzzLiveMentions(
    relay: NormalizedRelayUrl,
    descriptor: LiveMentionsDescriptor?,
    pubkey: HexKey?,
    since: Long?,
): List<RelayBasedFilter> {
    if (pubkey.isNullOrEmpty() || descriptor == null) return emptyList()
    val marked = descriptor.filter(listOf(pubkey), since = since, limit = descriptor.maxHistoryLimit)
    return listOf(
        RelayBasedFilter(
            relay = relay,
            filter =
                ExplainedFilter(
                    purpose = SubPurpose.NOTIFICATIONS,
                    accountPubKeys = listOf(pubkey),
                    kinds = marked.kinds,
                    tags = marked.tags,
                    since = marked.since,
                    limit = marked.limit,
                ),
        ),
    )
}

/**
 * Always-on Buzz live mentions (NIP-LM) across every joined workspace that advertises them. What
 * arrives lands in the cache as ordinary channel messages, so the Notifications feed's Buzz mention
 * rule picks them up like any other.
 *
 * ### Why its own subscription
 *
 * A relay serves the marked filter only when it is the sole filter of its REQ (anything else is
 * `CLOSED`), so it cannot join the membership inbox or the channel tails. One subscription carries one
 * filter per relay, which is what each relay sees.
 *
 * ### Which relays
 *
 * Only those whose NIP-11 names `buzz-live-mentions` with a `live_mentions` block: an older Buzz
 * relay refuses the marked filter, and the channel tails still deliver what it can. A NIP-11 document
 * that is not cached yet is fetched once and the filters are rebuilt when it arrives.
 */
class BuzzLiveMentionsEoseManager(
    client: INostrClient,
    allKeys: () -> Set<AccountQueryState>,
) : PerUserEoseManager<AccountQueryState>(client, allKeys) {
    override fun user(key: AccountQueryState) = key.account.userProfile()

    override fun cursorHoldersOf(key: AccountQueryState): List<RelayCursorHolder> = listOf(key.account)

    override fun updateFilter(
        key: AccountQueryState,
        since: SincePerRelayMap?,
    ): List<RelayBasedFilter> {
        val me = key.account.userProfile().pubkeyHex
        val nip11 = LocalCache.appHost.nip11Cache
        return key.account.buzzWorkspaces.flow.value.flatMap { relay ->
            val descriptor = LiveMentionsDescriptor.from(nip11.peek(relay))
            filterBuzzLiveMentions(relay, descriptor, me, since?.get(relay)?.time ?: (TimeUtils.now() - COLD_START_WINDOW_SECS))
        }
    }

    private val userJobMap = mutableMapOf<User, List<Job>>()

    override fun newSub(key: AccountQueryState): Subscription {
        val user = user(key)
        userJobMap[user]?.forEach { it.cancel() }

        userJobMap[user] =
            listOf(
                key.account.scope.launch(Dispatchers.IO) {
                    key.account.buzzWorkspaces.flow.collectLatest { relays ->
                        val nip11 = LocalCache.appHost.nip11Cache
                        // Rebuild once each workspace's NIP-11 is known; the joined set may grow later.
                        relays.filter { nip11.peek(it) == null }.forEach { relay ->
                            nip11.loadRelayInfo(relay, onInfo = { invalidateFilters() }, onError = { _, _, _ -> })
                        }
                        invalidateFilters()
                    }
                },
            )

        return super.newSub(key)
    }

    override fun endSub(
        key: User,
        subId: String,
    ) {
        super.endSub(key, subId)
        userJobMap.remove(key)?.forEach { it.cancel() }
    }
}
