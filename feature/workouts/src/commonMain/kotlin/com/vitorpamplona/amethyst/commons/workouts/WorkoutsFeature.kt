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
package com.vitorpamplona.amethyst.commons.workouts

import com.vitorpamplona.amethyst.commons.features.AmethystFeature
import com.vitorpamplona.amethyst.commons.features.FeatureDataSources
import com.vitorpamplona.amethyst.commons.features.FeatureFeeds
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.workouts.WorkoutsFilterAssembler
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.amethyst.commons.workouts.dal.WorkoutFeedFilter
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient

/** Workouts (NIP-101e): the Workouts feed and its relay subscription, plugged into the core. */
object WorkoutsFeature : AmethystFeature {
    override fun dataSources(
        cache: LocalCache,
        client: INostrClient,
    ) = WorkoutsDataSources(client)

    override fun feeds(states: AccountFeedContentStates) = WorkoutsFeeds(states)
}

/** The workouts relay subscription: the Workouts feed's, and My Fitness' own workouts on a fixed "Mine". */
class WorkoutsDataSources(
    client: INostrClient,
) : FeatureDataSources() {
    val workouts = WorkoutsFilterAssembler(client)

    override val all = listOf(workouts)
}

/** One account's Workouts feed. */
class WorkoutsFeeds(
    states: AccountFeedContentStates,
) : FeatureFeeds() {
    val workouts = with(states) { FeedContentState(WorkoutFeedFilter(account).withCandidates(), scope, LocalCache, lazy = true, refreshOnResume = false) }

    override val feeds = listOf(workouts)

    // Sorted by date and reading nothing but its events, its list and the mutes, like Home.
    override val keptCurrent = listOf(states.keptCurrent(workouts, states.account.liveWorkoutsFollowLists))
}
