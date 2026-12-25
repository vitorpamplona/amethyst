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
package com.vitorpamplona.amethyst.commons.music

import com.vitorpamplona.amethyst.commons.features.AmethystFeature
import com.vitorpamplona.amethyst.commons.features.FeatureDataSources
import com.vitorpamplona.amethyst.commons.features.FeatureFeeds
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.music.dal.MusicPlaylistsFeedFilter
import com.vitorpamplona.amethyst.commons.music.dal.MusicTracksFeedFilter
import com.vitorpamplona.amethyst.commons.relayClient.music.MusicPlaylistsFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.music.MusicTracksFilterAssembler
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient

/** Music (tracks, kind 36787, and playlists, kind 34139): their feeds and relay subscriptions, plugged into the core. */
object MusicFeature : AmethystFeature {
    override fun dataSources(
        cache: LocalCache,
        client: INostrClient,
    ) = MusicDataSources(client)

    override fun feeds(states: AccountFeedContentStates) = MusicFeeds(states)
}

/** The tracks and playlists relay subscriptions. */
class MusicDataSources(
    client: INostrClient,
) : FeatureDataSources() {
    val tracks = MusicTracksFilterAssembler(client)
    val playlists = MusicPlaylistsFilterAssembler(client)

    override val all = listOf(tracks, playlists)
}

/** One account's Music tracks and playlists feeds. */
class MusicFeeds(
    states: AccountFeedContentStates,
) : FeatureFeeds() {
    val tracks = FeedContentState(MusicTracksFeedFilter(states.account), states.scope, LocalCache, lazy = true, refreshOnResume = false)
    val playlists = FeedContentState(MusicPlaylistsFeedFilter(states.account), states.scope, LocalCache, lazy = true, refreshOnResume = false)

    override val feeds = listOf(tracks, playlists)

    // Sorted by date like Home, and like the other media feeds they hide reported authors
    // (Account.isAcceptable), so they are kept current on what that reads too.
    override val keptCurrent =
        with(states) {
            listOf(
                keptCurrent(tracks, account.liveMusicTracksFollowLists, *acceptableInputs),
                keptCurrent(playlists, account.liveMusicPlaylistsFollowLists, *acceptableInputs),
            )
        }

    override val hideReported = feeds
}
