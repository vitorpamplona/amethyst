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
package com.vitorpamplona.amethyst.commons.relayClient.gitRepositories

import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.IAccount
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.IFeedTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.global.GlobalTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.scopedTo
import com.vitorpamplona.amethyst.commons.relayClient.topNavFeeds.TopNavFeedFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.topNavFeeds.TopNavFeedQueryState
import com.vitorpamplona.amethyst.commons.relayClient.topNavFeeds.TopNavFeedSubAssembler
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** The Explore list's key: the top-nav selection plus where repositories are announced. */
class GitRepositoriesQueryState(
    account: IAccount,
    listName: StateFlow<TopFilter>,
    followsPerRelay: StateFlow<IFeedTopNavPerRelayFilterSet>,
    scope: CoroutineScope,
    feeds: List<FeedContentState>,
    /** The account's GRASP servers, see `GraspRelayListState.flow`. */
    val graspRelays: StateFlow<Set<NormalizedRelayUrl>>,
    /** The account's proxy relays: while there are any, Global reads only them. */
    val proxyRelays: StateFlow<Set<NormalizedRelayUrl>>,
) : TopNavFeedQueryState(account, listName, followsPerRelay, scope, feeds)

/**
 * The relays to ask for the Explore list. Global also asks the GRASP servers, unless the user reads
 * through proxy relays: Global then reads only those, and a GRASP server is no exception.
 */
fun makeGitRepositoriesExploreFilter(
    feedSettings: IFeedTopNavPerRelayFilterSet,
    since: SincePerRelayMap?,
    defaultSince: Long?,
    graspRelays: Set<NormalizedRelayUrl>,
    proxyRelays: Set<NormalizedRelayUrl>,
): List<RelayBasedFilter> =
    if (feedSettings is GlobalTopNavPerRelayFilterSet && proxyRelays.isEmpty()) {
        filterGitRepositoriesGlobal(feedSettings, since, defaultSince, graspRelays).scopedTo(feedSettings)
    } else {
        makeGitRepositoriesFilter(feedSettings, since, defaultSince)
    }

class GitRepositoriesSubAssembler(
    client: INostrClient,
    allKeys: () -> Set<GitRepositoriesQueryState>,
) : TopNavFeedSubAssembler<GitRepositoriesQueryState>(client, allKeys) {
    override fun updateFilter(
        key: GitRepositoriesQueryState,
        since: SincePerRelayMap?,
    ): List<RelayBasedFilter> =
        makeGitRepositoriesExploreFilter(
            feedSettings = key.followsPerRelay.value,
            since = since,
            defaultSince = key.feeds.firstOrNull()?.lastNoteCreatedAtIfFilled(),
            graspRelays = key.graspRelays.value,
            proxyRelays = key.proxyRelays.value,
        )

    // A new kind 10317 (saved from the Git screen's card) or proxy list re-plans the REQ at once.
    override fun extraInvalidators(key: GitRepositoriesQueryState): List<Flow<*>> = listOf(key.graspRelays, key.proxyRelays)
}

class GitRepositoriesFilterAssembler(
    client: INostrClient,
) : TopNavFeedFilterAssembler<GitRepositoriesQueryState>({ keys -> listOf(GitRepositoriesSubAssembler(client, keys)) })
