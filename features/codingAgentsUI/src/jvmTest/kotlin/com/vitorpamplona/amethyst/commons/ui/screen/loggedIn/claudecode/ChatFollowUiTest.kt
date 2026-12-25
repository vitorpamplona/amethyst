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

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The chat list follows its newest row while the user is at the end, however much arrives at once. */
class ChatFollowUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val rows = mutableStateListOf<Int>().apply { addAll(0 until 20) }
    private var shown by mutableStateOf(true)

    /** Lives outside the composition, as rememberForeverLazyListState keeps it across visits. */
    private val listState = LazyListState()
    private val follow = ChatFollow()

    private fun show() {
        compose.setContent {
            if (shown) {
                LazyColumn(state = listState, modifier = Modifier.height(300.dp).fillMaxWidth().testTag("list")) {
                    items(rows, key = { it }) { Text("row $it", Modifier.height(100.dp)) }
                }
                FollowChatEnd(listState, follow, rows.size, rows.lastOrNull())
            }
        }
        compose.waitForIdle()
    }

    private fun lastVisible() =
        compose.runOnIdle {
            listState.layoutInfo.visibleItemsInfo
                .last()
                .index
        }

    private fun add(count: Int) {
        compose.runOnIdle { repeat(count) { rows.add(rows.size) } }
        compose.waitForIdle()
    }

    @Test
    fun opensOnTheNewestRow() {
        show()
        assertEquals(19, lastVisible())
    }

    @Test
    fun followsABurstOfRows() {
        show()
        add(6)
        assertEquals(25, lastVisible(), "a turn that lands several rows at once left the view behind")
    }

    @Test
    fun comingBackFindsTheNewestRow() {
        show()
        compose.runOnIdle { shown = false }
        compose.waitForIdle()
        // A turn ran while the chat was not on screen.
        add(10)
        compose.runOnIdle { shown = true }
        compose.waitForIdle()
        assertEquals(29, lastVisible(), "came back to where the chat was left, not to what is new")
    }

    @Test
    fun aUserReadingAboveIsLeftThereUntilTheyReachTheEnd() {
        show()
        compose.onNodeWithTag("list").performTouchInput { swipeDown() }
        compose.waitForIdle()
        val reading = lastVisible()
        assertTrue(reading < 19, "the swipe didn't scroll")
        assertTrue(!follow.following)
        add(1)
        assertEquals(reading, lastVisible(), "pulled away from what the user was reading")
        // Left mid-read, the chat comes back where it was, not at its end.
        compose.runOnIdle { shown = false }
        compose.waitForIdle()
        add(5)
        compose.runOnIdle { shown = true }
        compose.waitForIdle()
        assertEquals(reading, lastVisible(), "a chat left mid-read jumped on return")
        // Back at the end, the view follows again.
        compose.runOnIdle { runBlocking { listState.scrollToItem(rows.size - 1, TO_ITS_END) } }
        compose.waitForIdle()
        add(3)
        assertEquals(rows.size - 1, lastVisible())
    }
}
