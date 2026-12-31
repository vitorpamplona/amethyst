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
package com.vitorpamplona.amethyst.commons.relayClient.profile

import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.ICacheProvider
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.PerUserEoseManager
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.client.subscriptions.Subscription

class UserProfilePostsFilterSubAssembler(
    val cache: ICacheProvider,
    client: INostrClient,
    allKeys: () -> Set<UserProfileQueryState>,
) : PerUserEoseManager<UserProfileQueryState>(client, allKeys) {
    override fun updateFilter(
        key: UserProfileQueryState,
        since: SincePerRelayMap?,
    ): List<RelayBasedFilter> =
        allKeys().let { keys ->
            if (keys.anyFor(key.user) { it.loadPosts }) {
                filterUserProfilePosts(cache, user(key), since)
            } else if (keys.anyFor(key.user) { it.loadApps }) {
                filterUserProfilePosts(cache, user(key), since, appsOnly = true)
            } else {
                emptyList()
            }
        }

    override fun user(key: UserProfileQueryState) = key.user

    override fun cursorHoldersOf(key: UserProfileQueryState) = key.feeds

    // A profile opened before its relay list is known asks no relays: ask again once it arrives.
    private val relayLists = ProfileRelayListWatchers(::invalidateFilters)

    override fun newSub(key: UserProfileQueryState): Subscription {
        relayLists.watch(key.user)
        return super.newSub(key)
    }

    override fun endSub(
        key: User,
        subId: String,
    ) {
        super.endSub(key, subId)
        relayLists.stop(key)
    }

    override fun destroy() {
        relayLists.destroy()
        super.destroy()
    }
}
