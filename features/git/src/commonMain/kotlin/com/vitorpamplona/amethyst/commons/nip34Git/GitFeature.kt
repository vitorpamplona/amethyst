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
package com.vitorpamplona.amethyst.commons.nip34Git

import com.vitorpamplona.amethyst.commons.features.AmethystFeature
import com.vitorpamplona.amethyst.commons.features.FeatureDataSources
import com.vitorpamplona.amethyst.commons.features.FeatureFeeds
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.gitRepositories.dal.GitRepositoriesFeedFilter
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.gitDashboard.GitDashboardFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.gitRepo.RepositoryFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.gitRepositories.GitRepositoriesFilterAssembler
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** Git over Nostr (NIP-34): the repositories feed and the repository / dashboard subscriptions, plugged into the core. */
object GitFeature : AmethystFeature {
    override fun dataSources(
        cache: LocalCache,
        client: INostrClient,
        scope: CoroutineScope,
    ) = GitDataSources(cache, client, scope)

    override fun feeds(states: AccountFeedContentStates) = GitFeeds(states)
}

/** The Git Repositories screen's, the dashboard's and an open repository's relay subscriptions. */
class GitDataSources(
    cache: LocalCache,
    client: INostrClient,
    scope: CoroutineScope,
) : FeatureDataSources() {
    val gitRepository = RepositoryFilterAssembler(cache, client, scope)
    val gitRepositories = GitRepositoriesFilterAssembler(client)
    val gitDashboard = GitDashboardFilterAssembler(client)

    override val all = listOf(gitRepository, gitRepositories, gitDashboard)
}

/** One account's git feeds. */
class GitFeeds(
    states: AccountFeedContentStates,
) : FeatureFeeds() {
    val repositories = FeedContentState(GitRepositoriesFeedFilter(states.account), states.scope, LocalCache, lazy = true, refreshOnResume = false)

    override val feeds = listOf(repositories)

    override val keptCurrent = listOf(states.keptCurrent(repositories, states.account.liveGitRepositoriesFollowLists))

    init {
        // Co-maintainers' announcements merge repository cards into one per repository
        // (GitRepositoriesFeedFilter.sort), and a membership is only known once they arrive, which
        // the additive path never re-checks: rebuild the list when the memberships change.
        states.scope.launch(Dispatchers.IO) {
            @OptIn(FlowPreview::class)
            LocalCache
                .observeEvents<GitRepositoryEvent>(Filter(kinds = listOf(GitRepositoryEvent.KIND)))
                .drop(1)
                .debounce(500)
                .collect { repositories.invalidateData() }
        }
    }
}
