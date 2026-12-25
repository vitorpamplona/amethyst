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
package com.vitorpamplona.amethyst.commons.ui.note.types

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip64Chess.ChessEngine
import com.vitorpamplona.amethyst.commons.nip64Chess.ChessOutcome
import com.vitorpamplona.amethyst.commons.nip64Chess.ChessReplay
import com.vitorpamplona.amethyst.commons.nip64Chess.ending
import com.vitorpamplona.amethyst.commons.nip64Chess.gameId
import com.vitorpamplona.amethyst.commons.nip64Chess.ui.CardPlayer
import com.vitorpamplona.amethyst.commons.nip64Chess.ui.ChessBoard
import com.vitorpamplona.amethyst.commons.nip64Chess.ui.ChessGameCard
import com.vitorpamplona.amethyst.commons.nip64Chess.ui.OpensChessGame
import com.vitorpamplona.amethyst.commons.nip64Chess.ui.outcomeChip
import com.vitorpamplona.amethyst.commons.nip64Chess.ui.outcomeTitle
import com.vitorpamplona.amethyst.commons.nip64Chess.ui.scoreOf
import com.vitorpamplona.amethyst.commons.nip64Chess.ui.terminationText
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.features.chess.resources.chess_move_by_black
import com.vitorpamplona.amethyst.features.chess.resources.chess_move_by_white
import com.vitorpamplona.amethyst.features.chess.resources.kc_misc_chess_accept_title
import com.vitorpamplona.amethyst.features.chess.resources.kc_misc_chess_black
import com.vitorpamplona.amethyst.features.chess.resources.kc_misc_chess_draw_offer_title
import com.vitorpamplona.amethyst.features.chess.resources.kc_misc_chess_move
import com.vitorpamplona.amethyst.features.chess.resources.kc_misc_chess_move_numbered
import com.vitorpamplona.amethyst.features.chess.resources.kc_misc_chess_move_title
import com.vitorpamplona.amethyst.features.chess.resources.kc_misc_chess_white
import com.vitorpamplona.quartz.nip64Chess.ChessPosition
import com.vitorpamplona.quartz.nip64Chess.challenge.accept.LiveChessGameAcceptEvent
import com.vitorpamplona.quartz.nip64Chess.draw.LiveChessDrawOfferEvent
import com.vitorpamplona.quartz.nip64Chess.jester.JesterEvent
import com.vitorpamplona.quartz.nip64Chess.move.LiveChessMoveEvent
import com.vitorpamplona.amethyst.features.chess.resources.Res as ChessRes
import com.vitorpamplona.quartz.nip64Chess.Color as ChessColor

// ---------------------------------------------------------------------------------------------
// NIP-64 live chess: accept (30065), move (30066), draw offer (30068), Jester (kind 30)
// ---------------------------------------------------------------------------------------------

/** A board for [fen], or nothing when the position does not parse on this platform. */
@Composable
private fun FenBoard(fen: String?) {
    if (fen.isNullOrBlank()) return
    val position: ChessPosition? =
        remember(fen) {
            runCatching { ChessEngine().apply { loadFen(fen) }.getPosition() }.getOrNull()
        }
    position?.let { ChessBoard(position = it, boardSize = 200.dp, showCoordinates = false) }
}

@Composable
private fun chessColorLabel(color: ChessColor?): String? =
    when (color) {
        ChessColor.WHITE -> stringRes(ChessRes.string.kc_misc_chess_white)
        ChessColor.BLACK -> stringRes(ChessRes.string.kc_misc_chess_black)
        null -> null
    }

/** A player accepting a live chess challenge: the challenger and the challenge itself. */
@Composable
fun RenderLiveChessAccept(
    baseNote: Note,
    quotesLeft: Int,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? LiveChessGameAcceptEvent ?: return
    val opponent = remember(event) { event.opponentPubkey() }
    val challengeId = remember(event) { event.challengeEventId()?.eventId }

    KindCard(
        icon = MaterialSymbols.ChessKnight,
        title = stringRes(ChessRes.string.kc_misc_chess_accept_title),
    ) {
        opponent?.let { KindCardUsers(listOf(it), accountViewModel, nav) }
        challengeId?.let { KindCardQuoteEvent(it, quotesLeft, backgroundColor, accountViewModel, nav) }
    }
}

/** One move of a live chess game: its number and notation, the board after it, the comment. */
@Composable
fun RenderLiveChessMove(
    baseNote: Note,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? LiveChessMoveEvent ?: return
    val san = remember(event) { event.san() }
    val number = remember(event) { event.moveNumber() }
    val fen = remember(event) { event.fen() }
    val opponent = remember(event) { event.opponentPubkey() }

    val title =
        when {
            san != null && number != null -> stringRes(ChessRes.string.kc_misc_chess_move_numbered, number, san)
            san != null -> stringRes(ChessRes.string.kc_misc_chess_move, san)
            else -> stringRes(ChessRes.string.kc_misc_chess_move_title)
        }

    KindCard(icon = MaterialSymbols.ChessKnight, title = title) {
        opponent?.let { KindCardUsers(listOf(it), accountViewModel, nav) }
        FenBoard(fen)
        KindCardText(baseNote, event.comment(), backgroundColor, accountViewModel, nav)
    }
}

/** A draw offer in a live chess game: to whom, and the offer's message. */
@Composable
fun RenderLiveChessDrawOffer(
    baseNote: Note,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? LiveChessDrawOfferEvent ?: return
    val opponent = remember(event) { event.opponentPubkey() }

    KindCard(
        icon = MaterialSymbols.ChessKnight,
        title = stringRes(ChessRes.string.kc_misc_chess_draw_offer_title),
    ) {
        opponent?.let { KindCardUsers(listOf(it), accountViewModel, nav) }
        KindCardText(baseNote, event.message(), backgroundColor, accountViewModel, nav)
    }
}

/**
 * A Jester (kind 30) chess event: a game start as its game's card, or a move with its board and
 * the two players. A move that ends the game also says how, the score, and the result from the
 * user's side; that is what a profile shows for each game its owner ended.
 */
@Composable
fun RenderJesterChess(
    baseNote: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? JesterEvent ?: return
    val isStart = remember(event) { event.isStartEvent() }
    if (isStart) {
        ChessGameCard(baseNote, accountViewModel, nav)
        return
    }
    // The board after this move, replayed from its history so the move itself can be highlighted.
    val history = remember(event) { event.history() }
    val replay = remember(event) { ChessReplay.of(history) }
    val replayed = replay.plies.size == history.size + 1
    val ply = history.size
    val san = event.move()
    val ending = remember(event) { event.ending() }
    val authorColor = ending?.authorColor ?: if (ply % 2 == 1) ChessColor.WHITE else ChessColor.BLACK
    // Our moves and nostr.blue's tag the opponent; jesterui's do not, so fall back to the challenger.
    val opponent =
        remember(event) {
            event.opponentPubkey()
                ?: event
                    .startEventId()
                    ?.let { LocalCache.getNoteIfExists(it) }
                    ?.author
                    ?.pubkeyHex
                    ?.takeIf { it != event.pubKey }
        }
    val viewer = accountViewModel.account.userProfile().pubkeyHex
    val outcome =
        ending?.let {
            val viewerColor =
                when (viewer) {
                    event.pubKey -> authorColor
                    opponent -> authorColor.opposite()
                    else -> null
                }
            ChessOutcome(
                winner = it.winner,
                perspective =
                    when {
                        it.winner == null -> ChessOutcome.Perspective.DRAW
                        viewerColor == null -> ChessOutcome.Perspective.SPECTATOR
                        viewerColor == it.winner -> ChessOutcome.Perspective.WON
                        else -> ChessOutcome.Perspective.LOST
                    },
                termination = it.termination,
            )
        }
    // A player sees their own result; anyone else the score.
    val chip =
        outcome?.let {
            if (it.perspective == ChessOutcome.Perspective.SPECTATOR) {
                (event.result()?.replace("1/2", "½") ?: if (it.winner == ChessColor.WHITE) "1-0" else "0-1") to KindTone.Neutral
            } else {
                outcomeChip(it)
            }
        }

    val title =
        if (san != null) {
            stringRes(if (authorColor == ChessColor.WHITE) ChessRes.string.chess_move_by_white else ChessRes.string.chess_move_by_black, (ply + 1) / 2, san)
        } else {
            // An ending without a move, such as a resignation, is named by its result.
            outcome?.let { outcomeTitle(it.copy(perspective = ChessOutcome.Perspective.SPECTATOR)) } ?: return
        }

    OpensChessGame(event.gameId() ?: event.id, nav) {
        KindCard(
            icon = MaterialSymbols.ChessKnight,
            title = title,
            subtitle = terminationText(outcome?.termination),
            status = chip?.first,
            statusTone = chip?.second,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (replayed) {
                    ChessBoard(
                        position = replay.last.position,
                        boardSize = 128.dp,
                        showCoordinates = false,
                        flipped = authorColor == ChessColor.BLACK,
                        lastMove = replay.last.lastMove,
                        checkSquare = replay.last.checkSquare,
                    )
                } else {
                    FenBoard(event.fen())
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val white = if (authorColor == ChessColor.WHITE) event.pubKey else opponent
                    val black = if (authorColor == ChessColor.BLACK) event.pubKey else opponent
                    CardPlayer(ChessColor.WHITE, white, outcome?.scoreOf(ChessColor.WHITE), false, accountViewModel, nav)
                    CardPlayer(ChessColor.BLACK, black, outcome?.scoreOf(ChessColor.BLACK), false, accountViewModel, nav)
                }
            }
        }
    }
}
