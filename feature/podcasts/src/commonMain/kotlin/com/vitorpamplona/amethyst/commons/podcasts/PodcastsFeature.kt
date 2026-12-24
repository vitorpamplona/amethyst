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
package com.vitorpamplona.amethyst.commons.podcasts

import com.vitorpamplona.amethyst.commons.features.AmethystFeature
import com.vitorpamplona.amethyst.commons.features.FeatureDataSources
import com.vitorpamplona.amethyst.commons.features.FeatureFeeds
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.podcasts.dal.PodcastEpisodesFeedFilter
import com.vitorpamplona.amethyst.commons.podcasts.dal.PodcastsFeedFilter
import com.vitorpamplona.amethyst.commons.relayClient.podcasts.MyPodcastFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.podcasts.OnePodcastFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.podcasts.PodcastEpisodesFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.podcasts.PodcastsFilterAssembler
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient

/**
 * Podcasts as a place to browse and publish: the Episodes and Podcasts feeds, one show's page, the
 * user's own show, and their relay subscriptions, plugged into the core. The podcast note cards and
 * the player stay in the core, since every feed shows podcast notes.
 */
object PodcastsFeature : AmethystFeature {
    override fun dataSources(
        cache: LocalCache,
        client: INostrClient,
    ) = PodcastsDataSources(cache, client)

    override fun feeds(states: AccountFeedContentStates) = PodcastsFeeds(states)
}

/** The podcasts relay subscriptions: the two feeds, one show, and the user's own show. */
class PodcastsDataSources(
    cache: LocalCache,
    client: INostrClient,
) : FeatureDataSources() {
    val episodes = PodcastEpisodesFilterAssembler(client)
    val shows = PodcastsFilterAssembler(client)
    val onePodcast = OnePodcastFilterAssembler(cache, client)
    val myPodcast = MyPodcastFilterAssembler(cache, client)

    override val all = listOf(episodes, shows, onePodcast, myPodcast)
}

/** One account's Episodes and Podcasts feeds. */
class PodcastsFeeds(
    states: AccountFeedContentStates,
) : FeatureFeeds() {
    val episodes = with(states) { FeedContentState(PodcastEpisodesFeedFilter(account).withCandidates(), scope, LocalCache, lazy = true, refreshOnResume = false) }
    val shows = FeedContentState(PodcastsFeedFilter(states.account), states.scope, LocalCache, lazy = true, refreshOnResume = false)

    override val feeds = listOf(episodes, shows)

    // Like the other media feeds they hide reported authors (Account.isAcceptable), so they are
    // kept current on what that reads too.
    override val keptCurrent =
        with(states) {
            listOf(
                keptCurrent(episodes, account.livePodcastEpisodesFollowLists, *acceptableInputs),
                keptCurrent(shows, account.livePodcastsFollowLists, *acceptableInputs),
            )
        }

    override val hideReported = feeds
}
