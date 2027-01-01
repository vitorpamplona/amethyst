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

import com.vitorpamplona.quartz.nip30CustomEmoji.selection.EmojiListEvent
import kotlin.test.Test
import kotlin.test.assertEquals

class EmojiListLooseEmojisTest {
    private fun list(vararg tags: Array<String>) = EmojiListEvent("00".repeat(32), "aa".repeat(32), 1, arrayOf(*tags), "", "00".repeat(64))

    @Test
    fun readsTheListsOwnEmojisInTagOrderOncePerCode() {
        val event =
            list(
                arrayOf("emoji", "wave", "https://x/wave.png"),
                arrayOf("a", "30030:${"bb".repeat(32)}:pack"),
                arrayOf("emoji", "party", "https://x/party.png"),
                arrayOf("emoji", "wave", "https://x/other-wave.png"),
                arrayOf("emoji", "blank", ""),
            )
        val loose = EmojiPackState.looseEmojisOf(event)
        assertEquals(listOf("wave" to "https://x/wave.png", "party" to "https://x/party.png"), loose.map { it.code to it.link })
    }

    @Test
    fun noListNoEmojis() {
        assertEquals(emptyList(), EmojiPackState.looseEmojisOf(null))
    }
}
