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
package com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.nip59GiftWraps

import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.chats.ChatFeedType
import com.vitorpamplona.amethyst.commons.model.privateChats.DmHistoryTuning
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.PerUserEoseManager
import com.vitorpamplona.amethyst.commons.relayClient.nip17Dm.filterEphemeralWrapsToPubkey
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.AccountQueryState
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.client.subscriptions.Subscription
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Always-on live tail for the account's ephemeral gift wraps (kind 21059) on its DM relays: disposable DMs
 * and NIP-AC call signalling. Same relays and floor as [AccountGiftWrapsEoseManager], and like the DMs and
 * calls it carries, off when NIP-17 is.
 *
 * Its own subscription, so the kind-1059 REQ asks for nothing else (see
 * [com.vitorpamplona.amethyst.commons.relayClient.nip17Dm.filterGiftWrapsToPubkey]).
 */
class AccountEphemeralWrapsEoseManager(
    client: INostrClient,
    allKeys: () -> Set<AccountQueryState>,
) : PerUserEoseManager<AccountQueryState>(client, allKeys) {
    override fun user(key: AccountQueryState) = key.account.userProfile()

    override fun updateFilter(
        key: AccountQueryState,
        since: SincePerRelayMap?,
    ): List<RelayBasedFilter> {
        val account = key.account
        if (!account.isWriteable()) return emptyList()
        if (!account.chatFeedToggles.isEnabled(ChatFeedType.NIP17)) return emptyList()

        val sinceTime = DmHistoryTuning.recentBoundary()
        return account.dmRelays.flow.value
            .flatMap { filterEphemeralWrapsToPubkey(relay = it, pubkey = user(key).pubkeyHex, since = sinceTime) }
    }

    override val watchedChatFeeds = setOf(ChatFeedType.NIP17)

    private val userJobMap = mutableMapOf<User, Job>()

    override fun newSub(key: AccountQueryState): Subscription {
        val user = user(key)
        userJobMap[user]?.cancel()
        userJobMap[user] =
            key.account.scope.launch(Dispatchers.IO) {
                key.account.dmRelays.flow
                    .collectLatest { invalidateFilters() }
            }
        return super.newSub(key)
    }

    override fun endSub(
        key: User,
        subId: String,
    ) {
        super.endSub(key, subId)
        userJobMap.remove(key)?.cancel()
    }
}
