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
package com.vitorpamplona.amethyst.commons.nip64Chess

import com.vitorpamplona.quartz.nip64Chess.end.LiveChessGameEndEvent
import com.vitorpamplona.quartz.nip64Chess.game.ChessGameEvent

/**
 * A game with fewer half-moves than this, that did not end on the board, was called off rather
 * than played: one side resigned, agreed a draw or left after a move or two (Peermate publishes
 * `1. e4 e5 0-1` when a player resigns straight away). No game ends on the board that early
 * except by mate (the fastest is four plies), so a mate is the only short game kept.
 */
const val CHESS_MIN_PLAYED_PLIES = 6

/** True when this PGN game was abandoned before it got going. See [CHESS_MIN_PLAYED_PLIES]. */
fun ChessGameEvent.isAbandonedEarly(): Boolean = isAbandonedEarlyPgn(pgn())

/** Same as [ChessGameEvent.isAbandonedEarly]; an end event without a PGN cannot tell, so it stays. */
fun LiveChessGameEndEvent.isAbandonedEarly(): Boolean = pgn().isNotBlank() && isAbandonedEarlyPgn(pgn())

/**
 * Counts the moves of a PGN's first game without replaying it, stopping as soon as there are
 * enough: this runs on every chess note of a Home cache walk. Skips tag pairs, comments,
 * variations, NAGs, move numbers and result markers.
 */
fun isAbandonedEarlyPgn(pgn: String): Boolean {
    var plies = 0
    var lastMove: String? = null
    var i = 0
    val n = pgn.length
    while (i < n) {
        val c = pgn[i]
        when {
            c.isWhitespace() -> {
                i++
            }

            c == '[' -> {
                i = skipPast(pgn, i, ']')
            }

            c == '{' -> {
                i = skipPast(pgn, i, '}')
            }

            c == ';' -> {
                i = skipPast(pgn, i, '\n')
            }

            c == '(' -> {
                i = skipVariation(pgn, i)
            }

            else -> {
                val start = i
                while (i < n && !pgn[i].isWhitespace() && pgn[i] !in "[{(;") i++
                val raw = pgn.substring(start, i)
                // The result first: trimming a move number off "0-1" would leave "-1".
                if (isResult(raw)) continue
                val token = raw.trimStart { it.isDigit() || it == '.' }
                if (token.isNotEmpty() && token[0] != '$') {
                    if (++plies >= CHESS_MIN_PLAYED_PLIES) return false
                    lastMove = token
                }
            }
        }
    }
    return lastMove?.contains('#') != true
}

private fun isResult(token: String) = token == "1-0" || token == "0-1" || token == "1/2-1/2" || token == "½-½" || token == "*"

private fun skipPast(
    text: String,
    from: Int,
    end: Char,
): Int {
    val at = text.indexOf(end, from + 1)
    return if (at < 0) text.length else at + 1
}

private fun skipVariation(
    text: String,
    from: Int,
): Int {
    var depth = 0
    var i = from
    while (i < text.length) {
        when (text[i]) {
            '(' -> depth++
            ')' -> if (--depth == 0) return i + 1
            '{' -> i = skipPast(text, i, '}') - 1
        }
        i++
    }
    return text.length
}
