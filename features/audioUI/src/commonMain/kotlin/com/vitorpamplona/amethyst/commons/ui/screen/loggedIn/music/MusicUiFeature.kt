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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.music

import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.navigation.NavBarItem
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.music.MusicFeature
import com.vitorpamplona.amethyst.commons.music.MusicFeeds
import com.vitorpamplona.amethyst.commons.ui.features.AmethystUiFeature
import com.vitorpamplona.amethyst.commons.ui.features.NoteKindRenderers
import com.vitorpamplona.amethyst.commons.ui.features.noteCard
import com.vitorpamplona.amethyst.commons.ui.navigation.host.ComposerSize
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavFamily
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEnd
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEndArgs
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composerArgs
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderMusicPlaylist
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderMusicTrack
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.music.datasource.MusicTracksFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.experimental.music.playlist.MusicPlaylistEvent
import com.vitorpamplona.quartz.experimental.music.track.MusicTrackEvent

/**
 * Music in the shared shell: the tracks and playlists feeds, the new-track, new-playlist and
 * add-to-playlist screens, the track and playlist feed cards, and the two tabs' bottom-bar preload.
 * The player itself is the core's (`ui.playback`), shared with every other audio and video note.
 */
object MusicUiFeature : AmethystUiFeature {
    override val headless = MusicFeature

    override fun NavDestinations.destinations(accountViewModel: AccountViewModel) {
        composableFromEndArgs<Route.AddToMusicPlaylist> { AddToMusicPlaylistSheet(trackAddress = it.trackAddress, accountViewModel = accountViewModel, nav = nav) }
        composableFromEnd<Route.MusicTracks> { MusicTracksScreen(accountViewModel, nav) }
        composableFromEnd<Route.MusicPlaylists> { MusicPlaylistsScreen(accountViewModel, nav) }
        composerArgs<Route.NewMusicTrack>(ComposerSize.FORM, NavFamily.END) { NewMusicTrackScreen(editDTag = it.dTag, accountViewModel = accountViewModel, nav = nav) }
        composerArgs<Route.NewMusicPlaylist>(ComposerSize.FORM, NavFamily.END) { NewMusicPlaylistScreen(editDTag = it.dTag, accountViewModel = accountViewModel, nav = nav) }
    }

    override fun NoteKindRenderers.noteCards() {
        noteCard<MusicTrackEvent> { RenderMusicTrack(it.baseNote, it.makeItShort, it.canPreview, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<MusicPlaylistEvent> { RenderMusicPlaylist(it.baseNote, it.makeItShort, it.canPreview, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
    }

    override fun ownsNavBarItem(item: NavBarItem) = item == NavBarItem.MUSIC_TRACKS || item == NavBarItem.MUSIC_PLAYLISTS

    // One REQ fetches both kinds (36787 and 34139), so one subscription serves both tabs, whichever
    // the user pinned.
    @Composable
    override fun Preload(
        item: NavBarItem,
        accountViewModel: AccountViewModel,
    ) {
        MusicTracksFilterAssemblerSubscription(accountViewModel)
    }

    override fun feedsShownBy(
        item: NavBarItem,
        states: AccountFeedContentStates,
    ): List<FeedContentState> = states.feature<MusicFeeds>().let { listOf(it.tracks, it.playlists) }
}
