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
package com.vitorpamplona.amethyst.commons.util

import kotlin.test.Test
import kotlin.test.assertEquals

class SpoofingTextTest {
    @Test
    fun bidiControlsAndZeroWidthCharsLeaveANameShown() {
        assertEquals("vitor", displaySafeName("vi\u200Btor"))
        assertEquals("vitor", displaySafeName("vit\u200Dor"))
        assertEquals("vitor", displaySafeName("\u202Evitor\u202C"))
        assertEquals("vitor", displaySafeName("\u2066vitor\u2069"))
        assertEquals("vitor", displaySafeName("\u200Evi\u200Ftor\uFEFF"))
        assertEquals("vitor", displaySafeName("vi\u00ADtor\u2060"))
        assertEquals("a b", displaySafeName("a\nb"))
    }

    @Test
    fun emojiSequencesAndRealTextStayWhole() {
        // A ZWJ inside an emoji sequence is part of the emoji: woman, ZWJ, girl.
        assertEquals("Ana 👩\u200D👧", displaySafeName("Ana 👩\u200D👧"))
        assertEquals("❤\uFE0F\u200D🔥", displaySafeName("❤\uFE0F\u200D🔥"))
        assertEquals("Žofie ☕ 東京", displaySafeName("Žofie ☕ 東京"))
        assertEquals("محمد", displaySafeName("محمد"))
    }
}
