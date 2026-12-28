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
package com.vitorpamplona.amethyst.commons.nip34Git.thread

import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import kotlin.test.Test
import kotlin.test.assertEquals

class GitDiscussionTest {
    private val issue = "0".repeat(64)

    private fun comment(
        id: String,
        at: Long,
        parent: String,
    ) = CommentEvent(id.repeat(64), "f".repeat(64), at, arrayOf(arrayOf("E", issue), arrayOf("K", "1621"), arrayOf("e", parent), arrayOf("k", "1111")), "", "")

    @Test
    fun repliesHangOnWhatTheyAnswer() {
        val first = comment("1", 10, issue)
        val answer = comment("2", 30, first.id)
        val deeper = comment("3", 40, answer.id)
        val second = comment("4", 20, issue)
        // Its parent was deleted, or is on a relay nobody asked.
        val orphan = comment("5", 50, "9".repeat(64))

        val tree = GitDiscussion.of(issue, listOf(deeper, orphan, answer, second, first, first))
        assertEquals(listOf(first.id to 1, second.id to 1, answer.id to 2, deeper.id to 3, orphan.id to 1), tree.map { it.event.id to it.depth })
        assertEquals(listOf(issue, issue, first.id, answer.id), tree.take(4).map { it.parentId })
    }

    @Test
    fun aCycleEnds() {
        val a = comment("1", 10, "2".repeat(64))
        val b = comment("2", 20, "1".repeat(64))
        assertEquals(2, GitDiscussion.of(issue, listOf(a, b)).size)
    }
}
