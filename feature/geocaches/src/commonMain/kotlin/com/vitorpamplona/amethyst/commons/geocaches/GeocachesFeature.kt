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
package com.vitorpamplona.amethyst.commons.geocaches

import com.vitorpamplona.amethyst.commons.features.AmethystFeature
import com.vitorpamplona.amethyst.commons.features.FeatureDataSources
import com.vitorpamplona.amethyst.commons.features.FeatureFeeds
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.geocaches.dal.GeocacheFindsFeedFilter
import com.vitorpamplona.amethyst.commons.geocaches.dal.GeocacheHuntsFeedFilter
import com.vitorpamplona.amethyst.commons.geocaches.dal.GeocacheMineFeedFilter
import com.vitorpamplona.amethyst.commons.geocaches.dal.GeocachesFeedFilter
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.geocaches.GeocachesFilterAssembler
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient

/** Geocaching (NIP-CC): the Geocaches screen's four feeds and their relay subscription, plugged into the core. */
object GeocachesFeature : AmethystFeature {
    override fun dataSources(
        cache: LocalCache,
        client: INostrClient,
    ) = GeocachesDataSources(client)

    override fun feeds(states: AccountFeedContentStates) = GeocachesFeeds(states)
}

/**
 * The one geocaching REQ: listings, found logs and curation lists together (GeocacheFeedKinds), so
 * the Nearby, Hunts, Finds and Mine tabs, the drawer's two entries and the "caches here" chip all
 * ride it.
 */
class GeocachesDataSources(
    client: INostrClient,
) : FeatureDataSources() {
    val geocaches = GeocachesFilterAssembler(client)

    override val all = listOf(geocaches)
}

/** One account's geocaching feeds: the Geocaches screen's Nearby, Finds, Mine and Hunts tabs. */
class GeocachesFeeds(
    states: AccountFeedContentStates,
) : FeatureFeeds() {
    val geocachesFeed = with(states) { FeedContentState(GeocachesFeedFilter(account), scope, LocalCache, lazy = true, refreshOnResume = false) }
    val geocacheFindsFeed = with(states) { FeedContentState(GeocacheFindsFeedFilter(account).withCandidates(), scope, LocalCache, lazy = true, refreshOnResume = false) }
    val geocacheMineFeed = with(states) { FeedContentState(GeocacheMineFeedFilter(account), scope, LocalCache, lazy = true, refreshOnResume = false) }
    val geocacheHuntsFeed = with(states) { FeedContentState(GeocacheHuntsFeedFilter(account), scope, LocalCache, lazy = true, refreshOnResume = false) }

    override val feeds = listOf(geocachesFeed, geocacheFindsFeed, geocacheMineFeed, geocacheHuntsFeed)

    // Sorted by date and reading nothing but their events and their list: kept current instead of
    // rebuilt each time the screen comes back. Finds and Mine are the account's own, with no list.
    override val keptCurrent =
        listOf(
            states.keptCurrent(geocachesFeed, states.account.liveGeocachesFollowLists),
            states.keptCurrent(geocacheHuntsFeed, states.account.liveGeocachesFollowLists),
            states.keptCurrent(geocacheFindsFeed, null),
            states.keptCurrent(geocacheMineFeed, null),
        )
}
