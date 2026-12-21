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
package com.vitorpamplona.amethyst.commons.ui.note.elements

import com.vitorpamplona.amethyst.commons.model.EmptyTagList
import com.vitorpamplona.amethyst.commons.richtext.RichTextParser
import kotlin.test.Test
import kotlin.test.assertEquals

class UncitedHashtagsTest {
    private fun uncited(
        text: String,
        vararg tags: String,
    ) = uncitedHashtags(tags.toList(), RichTextParser().parseText(text, EmptyTagList, null).paragraphs)

    @Test
    fun aHashtagShownInTheTextIsNotRepeated() {
        assertEquals(listOf("zap"), uncited("hi (#Nostr) and #bitcoin,#art ok", "nostr", "Bitcoin", "art", "zap"))
    }

    /** Amethyst itself publishes `nostr\u2019s` for this text. */
    @Test
    fun aHashtagPublishedWithItsCurlyQuoteIsNotRepeated() {
        assertEquals(emptyList(), uncited("#nostr\u2019s and \u201Cmy #art\u201D ok", "nostr\u2019s", "art\u201D"))
        assertEquals(listOf("zap\u2019s"), uncited("#nostr\u2019s", "nostr\u2019s", "zap\u2019s"))
    }
}
