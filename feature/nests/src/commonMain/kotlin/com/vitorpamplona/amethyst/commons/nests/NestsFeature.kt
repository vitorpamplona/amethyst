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
package com.vitorpamplona.amethyst.commons.nests

import com.vitorpamplona.amethyst.commons.features.AmethystFeature
import com.vitorpamplona.amethyst.commons.features.FeatureDataSources
import com.vitorpamplona.amethyst.commons.features.FeatureFeeds
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nests.dal.NestsFeedFilter
import com.vitorpamplona.amethyst.commons.nests.datasource.NestRoomFilterAssembler
import com.vitorpamplona.amethyst.commons.nests.datasource.NestRoomLivenessAssembler
import com.vitorpamplona.amethyst.commons.relayClient.nests.NestsFilterAssembler
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient

/** Nests, the NIP-53 audio rooms: their feed and relay subscriptions, plugged into the core. */
object NestsFeature : AmethystFeature {
    override fun dataSources(
        cache: LocalCache,
        client: INostrClient,
    ) = NestsDataSources(client)

    override fun feeds(states: AccountFeedContentStates) = NestsFeeds(states)
}

/** The Nests feed's subscription, one open room's (chat, presence, reactions, admin commands) and the rooms' liveness probe. */
class NestsDataSources(
    client: INostrClient,
) : FeatureDataSources() {
    val nests = NestsFilterAssembler(client)
    val nestRoom = NestRoomFilterAssembler(client)
    val nestRoomLiveness = NestRoomLivenessAssembler(client)

    override val all = listOf(nests, nestRoom, nestRoomLiveness)
}

/** One account's Nests feed. It compares against the clock (live, planned, ended), so it rebuilds on resume. */
class NestsFeeds(
    states: AccountFeedContentStates,
) : FeatureFeeds() {
    val nestsFeed = FeedContentState(NestsFeedFilter(states.account), states.scope, LocalCache, lazy = true)

    override val feeds = listOf(nestsFeed)
}
