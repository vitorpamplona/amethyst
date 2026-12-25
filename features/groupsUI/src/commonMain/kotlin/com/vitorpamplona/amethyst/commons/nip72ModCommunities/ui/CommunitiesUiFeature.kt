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
package com.vitorpamplona.amethyst.commons.nip72ModCommunities.ui

import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.communities.CommunitiesDataSources
import com.vitorpamplona.amethyst.commons.communities.CommunitiesFeature
import com.vitorpamplona.amethyst.commons.communities.CommunitiesFeeds
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.navigation.NavBarItem
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.relayClient.communities.CommunityFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.ui.features.AmethystUiFeature
import com.vitorpamplona.amethyst.commons.ui.navigation.host.ComposerSize
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavFamily
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEnd
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEndArgs
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composer
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composerArgs
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.communities.CommunityScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.communities.list.CommunitiesScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.communities.list.datasource.CommunitiesListFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.communities.newCommunity.EditCommunityScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.communities.newCommunity.NewCommunityScreen
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent

/**
 * NIP-72 moderated communities in the shared shell: the Communities list, one community's screen,
 * the new and edit community forms, the Communities tab's bottom-bar preload, and the community
 * subscription a reply composer into a community needs for its rules.
 */
object CommunitiesUiFeature : AmethystUiFeature {
    override val headless = CommunitiesFeature

    override fun NavDestinations.destinations(accountViewModel: AccountViewModel) {
        composableFromEnd<Route.Communities> { CommunitiesScreen(accountViewModel, nav) }
        composer<Route.NewCommunity>(ComposerSize.FORM, NavFamily.END) { NewCommunityScreen(accountViewModel, nav) }
        composerArgs<Route.EditCommunity>(ComposerSize.FORM, NavFamily.END) { EditCommunityScreen(Address(it.kind, it.pubKeyHex, it.dTag), accountViewModel, nav) }
        composableFromEndArgs<Route.Community> { CommunityScreen(Address(it.kind, it.pubKeyHex, it.dTag), accountViewModel, nav) }
    }

    override fun ownsNavBarItem(item: NavBarItem) = item == NavBarItem.COMMUNITIES

    @Composable
    override fun Preload(
        item: NavBarItem,
        accountViewModel: AccountViewModel,
    ) {
        CommunitiesListFilterAssemblerSubscription(accountViewModel)
    }

    override fun feedsShownBy(
        item: NavBarItem,
        states: AccountFeedContentStates,
    ): List<FeedContentState> = listOf(states.feature<CommunitiesFeeds>().communitiesList)

    @Composable
    override fun ReplyComposerSubscription(
        replyingTo: Note,
        accountViewModel: AccountViewModel,
    ) {
        if (replyingTo is AddressableNote && replyingTo.event is CommunityDefinitionEvent) {
            CommunityFilterAssemblerSubscription(replyingTo, accountViewModel.dataSources().feature<CommunitiesDataSources>().community)
        }
    }
}
