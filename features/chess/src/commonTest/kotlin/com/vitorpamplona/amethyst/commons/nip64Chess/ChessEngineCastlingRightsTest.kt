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

import com.vitorpamplona.quartz.nip64Chess.CastlingRights
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChessEngineCastlingRightsTest {
    private fun rightsOf(fen: String): CastlingRights =
        ChessEngine()
            .apply { loadFen(fen) }
            .getPosition()
            .castlingRights

    @Test
    fun startingPositionHasEveryRight() {
        assertEquals(
            CastlingRights(whiteKingSide = true, whiteQueenSide = true, blackKingSide = true, blackQueenSide = true),
            rightsOf("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"),
        )
    }

    @Test
    fun eachSideAndWingIsReadOnItsOwn() {
        assertEquals(
            CastlingRights(whiteKingSide = false, whiteQueenSide = true, blackKingSide = true, blackQueenSide = false),
            rightsOf("r3k2r/8/8/8/8/8/8/R3K2R w Qk - 0 1"),
        )
        assertEquals(
            CastlingRights(whiteKingSide = true, whiteQueenSide = false, blackKingSide = false, blackQueenSide = true),
            rightsOf("r3k2r/8/8/8/8/8/8/R3K2R b Kq - 0 1"),
        )
    }

    @Test
    fun noRightsLeft() {
        assertEquals(
            CastlingRights(whiteKingSide = false, whiteQueenSide = false, blackKingSide = false, blackQueenSide = false),
            rightsOf("r3k2r/8/8/8/8/8/8/R3K2R w - - 0 1"),
        )
    }

    @Test
    fun enPassantSquareIsNullWithoutOne() {
        val engine = ChessEngine()
        assertNull(engine.getPosition().enPassantSquare)
        listOf("e4", "a6", "e5", "d5").forEach { engine.makeMove(it) }
        // The square d5 passed over, where e5 takes: FEN's field, and what SanReplay records.
        assertEquals("d6", engine.getPosition().enPassantSquare)
        engine.makeMove("h3")
        assertNull(engine.getPosition().enPassantSquare)
    }
}
