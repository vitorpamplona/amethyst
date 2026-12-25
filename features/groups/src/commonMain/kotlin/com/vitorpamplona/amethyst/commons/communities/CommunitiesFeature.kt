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
package com.vitorpamplona.amethyst.commons.communities

import com.vitorpamplona.amethyst.commons.communities.list.dal.CommunitiesFeedFilter
import com.vitorpamplona.amethyst.commons.features.AmethystFeature
import com.vitorpamplona.amethyst.commons.features.FeatureDataSources
import com.vitorpamplona.amethyst.commons.features.FeatureFeeds
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.communities.CommunityFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.communities.list.CommunitiesListFilterAssembler
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient

/** NIP-72 moderated communities: the Communities list feed and the relay subscriptions, plugged into the core. */
object CommunitiesFeature : AmethystFeature {
    override fun dataSources(
        cache: LocalCache,
        client: INostrClient,
    ) = CommunitiesDataSources(cache, client)

    override fun feeds(states: AccountFeedContentStates) = CommunitiesFeeds(states)
}

/** The Communities list's subscription, and one community's (its posts, approvals and rules). */
class CommunitiesDataSources(
    cache: LocalCache,
    client: INostrClient,
) : FeatureDataSources() {
    val communitiesList = CommunitiesListFilterAssembler(client)
    val community = CommunityFilterAssembler(cache, client)

    override val all = listOf(communitiesList, community)
}

/** One account's Communities list feed. */
class CommunitiesFeeds(
    states: AccountFeedContentStates,
) : FeatureFeeds() {
    val communitiesList = FeedContentState(CommunitiesFeedFilter(states.account), states.scope, LocalCache, lazy = true)

    override val feeds = listOf(communitiesList)
}
