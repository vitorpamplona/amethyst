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
package com.vitorpamplona.amethyst.commons.nip64Chess.ui

import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.navigation.NavBarItem
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip64Chess.ChessFeature
import com.vitorpamplona.amethyst.commons.nip64Chess.ChessFeeds
import com.vitorpamplona.amethyst.commons.ui.features.AmethystUiFeature
import com.vitorpamplona.amethyst.commons.ui.features.NoteKindRenderers
import com.vitorpamplona.amethyst.commons.ui.features.noteCard
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableCapped
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEndArgs
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderChessGame
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderJesterChess
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderLiveChessAccept
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderLiveChessChallenge
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderLiveChessDrawOffer
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderLiveChessGameEnd
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderLiveChessMove
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chess.ChessGameScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chess.ChessLobbyScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chess.datasource.ChessLobbyFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip64Chess.challenge.accept.LiveChessGameAcceptEvent
import com.vitorpamplona.quartz.nip64Chess.challenge.offer.LiveChessGameChallengeEvent
import com.vitorpamplona.quartz.nip64Chess.draw.LiveChessDrawOfferEvent
import com.vitorpamplona.quartz.nip64Chess.end.LiveChessGameEndEvent
import com.vitorpamplona.quartz.nip64Chess.game.ChessGameEvent
import com.vitorpamplona.quartz.nip64Chess.jester.JesterEvent
import com.vitorpamplona.quartz.nip64Chess.move.LiveChessMoveEvent

/** Live chess in the shared shell: the lobby and game screens, the chess feed cards, and the lobby's bottom-bar preload. */
object ChessUiFeature : AmethystUiFeature {
    override val headless = ChessFeature

    override fun NavDestinations.destinations(accountViewModel: AccountViewModel) {
        composableCapped<Route.Chess> { ChessLobbyScreen(accountViewModel, nav) }
        composableFromEndArgs<Route.ChessGame>(capWidth = false) { ChessGameScreen(it.gameId, accountViewModel, nav) }
    }

    override fun NoteKindRenderers.noteCards() {
        noteCard<ChessGameEvent> { RenderChessGame(it.baseNote, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<LiveChessGameChallengeEvent> { RenderLiveChessChallenge(it.baseNote, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<LiveChessGameEndEvent> { RenderLiveChessGameEnd(it.baseNote, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<JesterEvent> { RenderJesterChess(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<LiveChessGameAcceptEvent> { RenderLiveChessAccept(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<LiveChessMoveEvent> { RenderLiveChessMove(it.baseNote, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<LiveChessDrawOfferEvent> { RenderLiveChessDrawOffer(it.baseNote, it.backgroundColor, it.accountViewModel, it.nav) }
    }

    override fun ownsNavBarItem(item: NavBarItem) = item == NavBarItem.CHESS

    @Composable
    override fun Preload(
        item: NavBarItem,
        accountViewModel: AccountViewModel,
    ) {
        ChessLobbyFilterAssemblerSubscription(accountViewModel)
    }

    override fun feedsShownBy(
        item: NavBarItem,
        states: AccountFeedContentStates,
    ): List<FeedContentState> = listOf(states.feature<ChessFeeds>().lobby)
}
