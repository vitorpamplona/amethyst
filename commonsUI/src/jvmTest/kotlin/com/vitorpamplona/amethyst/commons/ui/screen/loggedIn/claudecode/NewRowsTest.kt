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

import com.vitorpamplona.amethyst.commons.claudecode.ChatItem
import com.vitorpamplona.amethyst.commons.claudecode.NewSince
import com.vitorpamplona.amethyst.commons.claudecode.toChatRows
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class NewRowsTest {
    private fun call(id: Long) = ChatItem.ToolCall(id, "t$id", "Bash", "ls", "{}", "ok", false)

    private val items =
        listOf(
            ChatItem.UserText(0, "fix the build\nit fails on windows"),
            ChatItem.AssistantText(1, "Looking."),
            call(2),
            // The user left here.
            call(3),
            call(4),
            ChatItem.AssistantText(5, "Fixed it."),
        )

    @Test
    fun theDividerGoesBeforeTheFirstNewRowAndSaysWhatCameIn() {
        val rows = items.toChatRows()
        val new = NewRows.of(rows, items, NewSince(afterId = 2, leftAt = 0))
        assertEquals(true, new.divider)
        // Calls 2, 3 and 4 are one run: it has something new, so the divider goes before it.
        assertEquals(rows.indexOfFirst { it.key == 2L }, new.before)
        assertEquals(1, new.replies)
        assertEquals(2, new.toolCalls)
        // The first line of what the user had asked, and its row to go back to.
        assertEquals("fix the build", new.asked)
        assertEquals(0, new.askedRow)
    }

    @Test
    fun nothingNewOrNoMarkIsNoDivider() {
        val rows = items.toChatRows()
        assertFalse(NewRows.of(rows, items, NewSince(afterId = 5, leftAt = 0)).divider)
        assertFalse(NewRows.of(rows, items, null).divider)
    }
}
