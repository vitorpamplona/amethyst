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
package com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EmojiPackReorderTest {
    private val a = "30030:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa:one"
    private val b = "30030:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb:two"
    private val c = "30030:cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc:three"
    private val other = "30023:dddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddd:article"

    private val tags =
        arrayOf(
            arrayOf("a", a, "wss://relay.one"),
            arrayOf("emoji", "smile", "https://x/smile.png"),
            arrayOf("a", other),
            arrayOf("a", b),
            arrayOf("a", c),
        )

    @Test
    fun movesPacksAndKeepsTheirHints() {
        val result = EmojiPackState.reorderedATags(tags, listOf(c, a, b))!!
        assertEquals(listOf(c, a, b, other), result.map { it[1] })
        assertEquals("wss://relay.one", result[1][2])
    }

    @Test
    fun packsLeftOutKeepTheirOrderAfterTheNamedOnes() {
        val result = EmojiPackState.reorderedATags(tags, listOf(c))!!
        assertEquals(listOf(c, a, b, other), result.map { it[1] })
    }

    @Test
    fun unknownIdsAreIgnored() {
        val result = EmojiPackState.reorderedATags(tags, listOf("30030:eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee:gone", b))!!
        assertEquals(listOf(b, a, c, other), result.map { it[1] })
    }

    @Test
    fun sameOrderIsNull() {
        assertNull(EmojiPackState.reorderedATags(tags, listOf(a, b, c)))
    }
}
