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
package com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.metadata

import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.relayClient.account.metadata.filterSubscribedMuteSets
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.SingleSubEoseManager
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.AccountQueryState
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/**
 * The mute sets each logged-in account subscribes to, and their curators' deletions of them, for as
 * long as the account is active: a subscription keeps hiding with no screen open.
 *
 * A sibling of [AccountMetadataEoseManager] rather than part of it: that one asks the account's own
 * relays about the account's own keys and windows every filter with the account's relay cursors.
 * These filters name other authors on other relays (each entry's hint and the curator's outbox), and
 * carry no `since`: the sets are replaceable, and a restart empties the cache, so a cursor could skip
 * the only version this device would see. So no cursor holder, and the same request every time.
 *
 * The filters follow each account's `subscribedMuteSetsList.flow`: subscribing starts asking for an
 * address, unsubscribing stops, and an empty list closes the subscription. They are rebuilt when a
 * subscribed curator's relay list arrives, so an outbox learned later is asked too.
 */
class SubscribedMuteSetsEoseManager(
    client: INostrClient,
    allKeys: () -> Set<AccountQueryState>,
) : SingleSubEoseManager<AccountQueryState>(client, allKeys) {
    override fun distinct(key: AccountQueryState) = key.account.userProfile()

    override fun updateFilter(
        keys: List<AccountQueryState>,
        since: SincePerRelayMap?,
    ): List<RelayBasedFilter> {
        val accounts =
            keys.map { it.account }.filter {
                it.subscribedMuteSetsList.flow.value
                    .isNotEmpty()
            }
        if (accounts.isEmpty()) return emptyList()

        val cache = accounts.first().cache
        return filterSubscribedMuteSets(
            entries = accounts.flatMap { it.subscribedMuteSetsList.flow.value },
            outboxOf = { cache.getUserIfExists(it)?.outboxRelays() },
            accountPubKeys = accounts.map { it.userProfile().pubkeyHex },
        )
    }

    /** Per-account watchers of the subscription list and its curators' relay lists. */
    private val userJobMap = mutableMapOf<User, Job>()

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun updateSubscriptions(keys: Set<AccountQueryState>) {
        val wanted = keys.associateBy { it.account.userProfile() }

        (userJobMap.keys - wanted.keys).toList().forEach { user ->
            userJobMap.remove(user)?.cancel()
        }

        wanted.forEach { (user, key) ->
            if (user !in userJobMap) {
                val account = key.account
                userJobMap[user] =
                    account.scope.launch(Dispatchers.IO) {
                        account.subscribedMuteSetsList.flow
                            .flatMapLatest { entries ->
                                // The collected flows hold the curators' relay-list notes, which the
                                // cache keeps only weakly.
                                val relayLists =
                                    entries
                                        .mapTo(mutableSetOf()) { it.address.pubKeyHex }
                                        .map { pubkey ->
                                            account.cache
                                                .getOrCreateUser(pubkey)
                                                .nip65RelayListNote
                                                .flow()
                                                .metadata.stateFlow
                                                .map { it.note.event?.id }
                                                .distinctUntilChanged()
                                        }
                                merge(flowOf(Unit), *relayLists.toTypedArray())
                            }.collectLatest { invalidateFilters() }
                    }
            }
        }

        super.updateSubscriptions(keys)
    }

    override fun destroy() {
        userJobMap.values.forEach { it.cancel() }
        userJobMap.clear()
        super.destroy()
    }
}
