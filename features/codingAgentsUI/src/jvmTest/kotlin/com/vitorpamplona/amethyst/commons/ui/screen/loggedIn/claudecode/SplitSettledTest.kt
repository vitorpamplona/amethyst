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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SplitSettledTest {
    @Test
    fun oneBlockHasNothingSettled() {
        assertEquals(0, splitSettled("Hello **wor"))
        assertEquals(0, splitSettled("line one\nline two"))
    }

    @Test
    fun splitsBeforeTheLastBlock() {
        val text = "First paragraph.\n\n## Heading\n\nSecond par"
        assertEquals(text.indexOf("Second"), splitSettled(text))
    }

    @Test
    fun aTrailingBlankLineDoesNotStartABlock() {
        val text = "First.\n\nSecond.\n\n"
        assertEquals(text.indexOf("Second"), splitSettled(text))
    }

    @Test
    fun neverSplitsInsideAnOpenFence() {
        val text = "Intro.\n\n```kotlin\nval a = 1\n\nval b = 2\n"
        assertEquals(text.indexOf("```"), splitSettled(text))
    }

    @Test
    fun splitsAfterAClosedFence() {
        val text = "```\ncode\n\nmore\n```\n\nAfter"
        assertEquals(text.indexOf("After"), splitSettled(text))
    }

    @Test
    fun indentedContinuationStaysWithItsListItem() {
        val text = "- item\n\n    continued"
        assertEquals(0, splitSettled(text))
    }

    @Test
    fun tildeFenceNeedsATildeToClose() {
        val text = "~~~\n```\n\nstill code\n"
        assertEquals(0, splitSettled(text))
    }

    @Test
    fun inlineCodeWithTripleBackticksIsNotAFence() {
        val text = "```a``` is inline.\n\nNext"
        assertEquals(text.indexOf("Next"), splitSettled(text))
    }

    @Test
    fun shortReplyIsSettledPlusOpenBlock() {
        val text = "One.\n\nTwo.\n\nThr"
        assertEquals(listOf(0, text.indexOf("Thr")), streamingParts(text))
        assertEquals(listOf(0), streamingParts("Just one"))
    }

    @Test
    fun settledChunksNeverMoveAsTheReplyGrows() {
        val paragraph = "word ".repeat(60).trim() + "\n\n"
        val full = paragraph.repeat(40) + "tail"
        val final = streamingParts(full)
        assertTrue(final.size > 3, "a long reply is cut into several chunks: $final")
        // Every earlier state of the stream cuts its closed chunks at the same places.
        for (n in 1..full.length step 37) {
            val parts = streamingParts(full.substring(0, n))
            val closed = parts.dropLast(2)
            assertEquals(final.take(closed.size), closed, "at $n chars")
        }
    }
}
