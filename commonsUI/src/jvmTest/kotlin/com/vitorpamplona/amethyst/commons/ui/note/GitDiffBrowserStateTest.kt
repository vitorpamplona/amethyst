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
package com.vitorpamplona.amethyst.commons.ui.note

import com.vitorpamplona.quartz.nip34Git.patch.UnifiedDiffParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The row layout of [GitDiffBrowserState]: what each list index holds, folded and open, unified and split. */
class GitDiffBrowserStateTest {
    // File 0: two hunks (3 lines, then 2). File 1: one hunk of a removed and two added lines. File 2: binary.
    private val patch =
        UnifiedDiffParser.parse(
            """
            diff --git a/A.kt b/A.kt
            --- a/A.kt
            +++ b/A.kt
            @@ -1,3 +1,3 @@
             one
            -two
            +TWO
            @@ -10,2 +10,2 @@
             ten
             eleven
            diff --git a/B.kt b/B.kt
            --- a/B.kt
            +++ b/B.kt
            @@ -1,1 +1,2 @@
            -old
            +new
            +newer
            diff --git a/C.png b/C.png
            Binary files a/C.png and b/C.png differ
            """.trimIndent() + "\n",
        )

    private fun state() = GitDiffBrowserState(patch, "test-${System.nanoTime()}", null)

    @Test
    fun eachRowIsAHunkHeaderOrALine() {
        val state = state()
        // A.kt: a hunk header and its 3 lines, then a header and 2 lines.
        assertEquals(1 + 3 + 1 + 2, state.rowCount(0, split = false))
        assertEquals(0 to -1, decode(state.rowAt(0, false, 0)))
        assertEquals(0 to 0, decode(state.rowAt(0, false, 1)))
        assertEquals(0 to 2, decode(state.rowAt(0, false, 3)))
        assertEquals(1 to -1, decode(state.rowAt(0, false, 4)))
        assertEquals(1 to 1, decode(state.rowAt(0, false, 6)))
        // The binary file is one notice.
        assertEquals(1, state.rowCount(2, split = false))
        assertEquals(-2, decode(state.rowAt(2, false, 0)).second)
    }

    @Test
    fun sideBySideRowsPairTheRemovedLineWithItsReplacement() {
        val state = state()
        // B.kt: -old beside +new, then a blank beside +newer.
        assertEquals(1 + 2, state.rowCount(1, split = true))
        val pairs = state.splitPairs(1, 0)
        assertEquals(listOf(0, 1, -1, 2), pairs.toList())
    }

    @Test
    fun indexOfAndFileAtAgreeAsFilesFoldAndOpen() {
        val state = state()
        val sizes = listOf(1 + 7, 1 + 4, 1 + 1)
        assertEquals(0, state.indexOf(0, 0, false))
        assertEquals(sizes[0], state.indexOf(1, 0, false))
        assertEquals(sizes[0] + sizes[1], state.indexOf(2, 0, false))
        assertEquals(0, state.fileAt(sizes[0] - 1, false))
        assertEquals(1, state.fileAt(sizes[0], false))
        assertEquals(2, state.fileAt(10_000, false))

        state.toggleOpen(0)
        assertFalse(state.isOpen(0))
        assertEquals(1, state.indexOf(1, 0, false))
        assertEquals(1, state.fileAt(1, false))

        state.setViewed(1, true)
        assertTrue(state.isViewed(1))
        assertFalse(state.isOpen(1))
        assertEquals(1, state.viewedCount)
        assertEquals(2, state.indexOf(2, 0, false))
        assertEquals(2, state.nextUnviewed(1))
    }

    private fun decode(row: Long) = (row shr 32).toInt() to row.toInt()
}
