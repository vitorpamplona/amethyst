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
package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import org.junit.Rule
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The arrows and Page Up/Down scroll the list in view and Ctrl+Tab moves between a screen's tabs,
 * with nothing focused but the host, as in the app on start.
 */
@OptIn(ExperimentalTestApi::class)
class KeyboardNavigationUiTest {
    @get:Rule
    val compose = createComposeRule()

    private fun LazyListState.offset() = firstVisibleItemIndex * with(compose.density) { ITEM_DP.dp.roundToPx() } + firstVisibleItemScrollOffset

    private fun press(
        key: Key,
        ctrl: Boolean = false,
        shift: Boolean = false,
    ) {
        compose.onRoot().performKeyInput {
            when {
                ctrl && shift -> withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(key) } }
                ctrl -> withKeyDown(Key.CtrlLeft) { pressKey(key) }
                shift -> withKeyDown(Key.ShiftLeft) { pressKey(key) }
                else -> pressKey(key)
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun arrowsAndPagesScrollTheList() {
        val list = LazyListState()
        compose.setContent {
            KeyboardNavigationHost {
                LazyColumn(state = list, modifier = Modifier.size(200.dp, 400.dp).keyboardScrollable(list)) {
                    items((0 until 100).toList()) { Box(Modifier.fillMaxWidth().height(ITEM_DP.dp)) }
                }
            }
        }
        compose.waitForIdle()
        val line = with(compose.density) { 64.dp.toPx() }
        val page = with(compose.density) { 400.dp.toPx() - 48.dp.toPx() }

        press(Key.DirectionDown)
        assertNear(line, list.offset().px(), "Down scrolls a line")

        press(Key.DirectionUp)
        assertEquals(0, list.offset(), "Up scrolls it back")

        press(Key.PageDown)
        assertNear(page, list.offset().px(), "Page Down scrolls a screen, less the overlap")

        press(Key.PageDown)
        assertNear(2 * page, list.offset().px(), "and again")

        press(Key.PageUp)
        assertNear(page, list.offset().px(), "Page Up scrolls a screen back")

        press(Key.MoveEnd)
        assertTrue(!list.canScrollForward, "End goes to the bottom")

        press(Key.MoveHome)
        assertEquals(0, list.offset(), "Home goes to the top")

        press(Key.DirectionUp)
        assertEquals(0, list.offset(), "Up at the top does nothing")
    }

    @Test
    fun aReversedListScrollsTheWayTheScreenShows() {
        val list = LazyListState()
        compose.setContent {
            KeyboardNavigationHost {
                LazyColumn(state = list, reverseLayout = true, modifier = Modifier.size(200.dp, 400.dp).keyboardScrollable(list)) {
                    items((0 until 100).toList()) { Box(Modifier.fillMaxWidth().height(ITEM_DP.dp)) }
                }
            }
        }
        compose.waitForIdle()

        press(Key.DirectionDown)
        assertEquals(0, list.offset(), "a chat starts at the bottom: Down has nowhere to go")

        press(Key.PageUp)
        assertTrue(list.offset() > 0, "Page Up goes back to older messages")

        press(Key.MoveEnd)
        assertEquals(0, list.offset(), "End goes back to the newest message, at the bottom")
    }

    @Test
    fun theKeysGoToTheListUnderTheMouse() {
        val left = LazyListState()
        val right = LazyListState()
        compose.setContent {
            KeyboardNavigationHost {
                Row {
                    LazyColumn(state = left, modifier = Modifier.size(200.dp, 400.dp).testTag("left").keyboardScrollable(left)) {
                        items((0 until 100).toList()) { Box(Modifier.fillMaxWidth().height(ITEM_DP.dp)) }
                    }
                    // Taller, so it is the one in view when the mouse is on neither.
                    LazyColumn(state = right, modifier = Modifier.size(200.dp, 500.dp).testTag("right").keyboardScrollable(right)) {
                        items((0 until 100).toList()) { Box(Modifier.fillMaxWidth().height(ITEM_DP.dp)) }
                    }
                }
            }
        }
        compose.waitForIdle()

        press(Key.DirectionDown)
        assertEquals(0, left.offset())
        assertTrue(right.offset() > 0, "with the mouse elsewhere, the largest list scrolls")

        compose.onNodeWithTag("left").performMouseInput { moveTo(center) }
        press(Key.DirectionDown)
        assertTrue(left.offset() > 0, "the list under the mouse scrolls")
    }

    @Test
    fun ctrlTabCyclesThePagersTabs() {
        val pager = PagerState { 3 }
        compose.setContent {
            KeyboardNavigationHost {
                HorizontalPager(pager, Modifier.size(300.dp, 300.dp).keyboardTabs(pager)) { page -> Text("Page $page") }
            }
        }
        compose.waitForIdle()

        press(Key.Tab, ctrl = true)
        assertEquals(1, pager.currentPage)
        press(Key.Tab, ctrl = true)
        assertEquals(2, pager.currentPage)
        press(Key.Tab, ctrl = true)
        assertEquals(0, pager.currentPage, "it wraps around to the first tab")
        press(Key.Tab, ctrl = true, shift = true)
        assertEquals(2, pager.currentPage, "Ctrl+Shift+Tab goes back")
        press(Key.PageUp, ctrl = true)
        assertEquals(1, pager.currentPage, "Ctrl+Page Up too")
        press(Key.PageDown, ctrl = true)
        assertEquals(2, pager.currentPage, "Ctrl+Page Down goes forward")
    }

    @Test
    fun ctrlTabCyclesIndexTabs() {
        var selected by mutableStateOf(0)
        compose.setContent {
            KeyboardNavigationHost {
                Box(Modifier.size(300.dp).keyboardTabs(selected, 2) { selected = it })
            }
        }
        compose.waitForIdle()

        press(Key.Tab, ctrl = true)
        assertEquals(1, selected)
        press(Key.Tab, ctrl = true)
        assertEquals(0, selected)
    }

    @Test
    fun aFocusedTextFieldKeepsItsArrowsAndTheFocusComesBackOnAClick() {
        val list = LazyListState()
        val text = TextFieldState("one\ntwo\nthree")
        compose.setContent {
            KeyboardNavigationHost {
                Column {
                    BasicTextField(text, Modifier.width(200.dp).testTag("field"))
                    LazyColumn(state = list, modifier = Modifier.size(200.dp, 400.dp).testTag("list").keyboardScrollable(list)) {
                        items((0 until 100).toList()) { Box(Modifier.fillMaxWidth().height(ITEM_DP.dp)) }
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("field").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("field").performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        assertEquals(0, list.offset(), "the field moved its cursor instead")
    }

    private fun Int.px() = toFloat()

    private fun assertNear(
        expected: Float,
        actual: Float,
        message: String,
    ) = assertTrue(abs(expected - actual) <= 2f, "$message: expected $expected, was $actual")

    private companion object {
        const val ITEM_DP = 50
    }
}
