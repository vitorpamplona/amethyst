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

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which chess games Home hides as called off before they were played. */
class AbandonedChessGamesTest {
    private val headers = "[Event \"Peermate\"]\n[White \"a\"]\n[Black \"b\"]\n[Result \"0-1\"]\n\n"

    @Test
    fun `a resignation after one move each is abandoned`() {
        assertTrue(isAbandonedEarlyPgn(headers + "1. e4 e5 0-1"))
        assertTrue(isAbandonedEarlyPgn(headers + "1. d4 d5 1-0"))
    }

    @Test
    fun `two moves each or a draw agreed on the fifth ply is abandoned`() {
        assertTrue(isAbandonedEarlyPgn("1. e4 e5 2. Nc3 Nc6 1-0"))
        assertTrue(isAbandonedEarlyPgn("1. d3 e6 2. e3 d6 3. d4 1/2-1/2"))
    }

    @Test
    fun `a game with no moves or one left in progress is abandoned`() {
        assertTrue(isAbandonedEarlyPgn(headers + "*"))
        assertTrue(isAbandonedEarlyPgn("1. e4 *"))
    }

    @Test
    fun `three moves each is a game`() {
        assertFalse(isAbandonedEarlyPgn("1. e4 e5 2. Nf3 Nf6 3. Nxe5 c5 1-0"))
        assertFalse(isAbandonedEarlyPgn(headers + "1. e4 e5 2. Nf3 Nf6 3. Nxe5 c5 4. Bb5 Nc6 5. Bc4 b5 6. Bxf7+ Ke7 1-0"))
    }

    @Test
    fun `a quick mate is a finished game`() {
        assertFalse(isAbandonedEarlyPgn("1. f3 e5 2. g4 Qh4# 0-1"))
    }

    @Test
    fun `comments and variations and NAGs and glued move numbers are not moves`() {
        assertTrue(isAbandonedEarlyPgn("1.e4 {best by test} e5 \$1 (1... c5 2. Nf3 d6 (2... Nc6) 3. d4) ; a line comment Nf3 Nc6 Bb5\n0-1"))
        assertFalse(isAbandonedEarlyPgn("1.e4 e5 2.Nf3 Nc6 3.Bb5 1...a6 0-1"))
    }

    @Test
    fun `castling with zeros counts as a move and results are not`() {
        assertFalse(isAbandonedEarlyPgn("1. e4 e5 2. Nf3 Nc6 3. Bc4 Nf6 4. 0-0 1-0"))
        assertTrue(isAbandonedEarlyPgn("1. e4 e5 0-1 1-0 1/2-1/2 *"))
    }
}
