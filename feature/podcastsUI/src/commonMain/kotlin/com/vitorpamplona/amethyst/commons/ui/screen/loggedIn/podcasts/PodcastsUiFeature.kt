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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.podcasts

import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.navigation.NavBarItem
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.podcasts.PodcastsFeature
import com.vitorpamplona.amethyst.commons.podcasts.PodcastsFeeds
import com.vitorpamplona.amethyst.commons.ui.features.AmethystUiFeature
import com.vitorpamplona.amethyst.commons.ui.features.NoteKindRenderers
import com.vitorpamplona.amethyst.commons.ui.features.noteCard
import com.vitorpamplona.amethyst.commons.ui.navigation.host.ComposerSize
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavFamily
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEnd
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEndArgs
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composer
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composerArgs
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.bookmarkgroups.podcasts.BookmarkedPodcastsScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.podcasts.authoring.EditPodcastShowScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.podcasts.authoring.NewPodcastEpisodeScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.podcasts.authoring.NewPodcastTrailerScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.podcasts.authoring.PodcastAuthoringScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.podcasts.datasource.PodcastEpisodesFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.podcasts.datasource.PodcastsFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nipXXPodcasting20.trailer.Podcasting20TrailerEvent

/**
 * Podcasts in the shared shell: the Episodes and Podcasts feeds, a show's page, the authoring
 * screens (show, episode, trailer), bookmarked podcasts, the trailer card, and the two tabs'
 * bottom-bar preload. Episode and show cards, chapters, transcripts and the player stay in the core.
 */
object PodcastsUiFeature : AmethystUiFeature {
    override val headless = PodcastsFeature

    override fun NavDestinations.destinations(accountViewModel: AccountViewModel) {
        composableFromEnd<Route.PodcastEpisodes> { PodcastEpisodesScreen(accountViewModel, nav) }
        composableFromEnd<Route.Podcasts> { PodcastsScreen(accountViewModel, nav) }
        composableFromEndArgs<Route.Podcast> { PodcastScreen(it.pubkey, accountViewModel, nav) }
        composableFromEnd<Route.PodcastAuthoring> { PodcastAuthoringScreen(accountViewModel, nav) }
        composer<Route.EditPodcastShow>(ComposerSize.FORM, NavFamily.END) { EditPodcastShowScreen(accountViewModel, nav) }
        composerArgs<Route.NewPodcastEpisode>(ComposerSize.FORM, NavFamily.END) { NewPodcastEpisodeScreen(editDTag = it.dTag, accountViewModel = accountViewModel, nav = nav) }
        composer<Route.NewPodcastTrailer>(ComposerSize.FORM, NavFamily.END) { NewPodcastTrailerScreen(accountViewModel, nav) }
        composableFromEnd<Route.BookmarkedPodcasts> { BookmarkedPodcastsScreen(accountViewModel, nav) }
    }

    override fun NoteKindRenderers.noteCards() {
        noteCard<Podcasting20TrailerEvent> { PodcastTrailerListItem(it.baseNote, it.accountViewModel, it.nav) }
    }

    override fun ownsNavBarItem(item: NavBarItem) = item == NavBarItem.PODCAST_EPISODES || item == NavBarItem.PODCASTS

    @Composable
    override fun Preload(
        item: NavBarItem,
        accountViewModel: AccountViewModel,
    ) {
        if (item == NavBarItem.PODCASTS) {
            PodcastsFilterAssemblerSubscription(accountViewModel)
        } else {
            PodcastEpisodesFilterAssemblerSubscription(accountViewModel)
        }
    }

    override fun feedsShownBy(
        item: NavBarItem,
        states: AccountFeedContentStates,
    ): List<FeedContentState> =
        states.feature<PodcastsFeeds>().let {
            if (item == NavBarItem.PODCASTS) listOf(it.shows) else listOf(it.episodes)
        }
}
