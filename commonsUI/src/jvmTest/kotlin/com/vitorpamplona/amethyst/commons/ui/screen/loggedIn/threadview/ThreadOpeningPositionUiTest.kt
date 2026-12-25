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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.ui.components.KeyboardNavigationHost
import com.vitorpamplona.amethyst.commons.ui.components.keyboardScrollable
import org.junit.Rule
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** A thread opens on the note it was opened for and leaves the list alone once the reader moves it. */
@OptIn(ExperimentalTestApi::class)
class ThreadOpeningPositionUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val list = LazyListState()
    private val userHasScrolled = mutableStateOf(false)
    private val onKeyScroll = { userHasScrolled.value = true }
    private var notes by mutableStateOf(listOf(OPENED))
    private var openedNoteY = Int.MIN_VALUE

    /** Every place the opened note was painted at, frame by frame. */
    private val paintedAt = mutableListOf<Int>()

    private fun openThread() {
        compose.setContent {
            KeyboardNavigationHost {
                KeepOpenedNoteInPlace(list, OPENED, notes.indexOf(OPENED), notes.size, userHasScrolled)
                LazyColumn(state = list, modifier = Modifier.size(200.dp, 600.dp).testTag("thread").keyboardScrollable(list, onKeyScroll)) {
                    items(notes, key = { it }) { note ->
                        val spy =
                            if (note == OPENED) {
                                Modifier
                                    .onPlaced { openedNoteY = it.positionInParent().y.roundToInt() }
                                    .drawBehind { paintedAt.add(openedNoteY) }
                            } else {
                                Modifier
                            }
                        // Read here so every scroll repaints the note, as a real card's content does.
                        Box(Modifier.fillMaxWidth().height(100.dp).then(spy))
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun load(newNotes: List<String>) {
        notes = newNotes
        compose.waitForIdle()
    }

    private fun place() =
        list.layoutInfo.visibleItemsInfo
            .firstOrNull()
            ?.let { it.key to it.offset }

    private fun assertTheNextReplyDoesNotMoveIt() {
        assertTrue(userHasScrolled.value, "the reader scrolled")
        val before = place()
        load(listOf("above") + notes)
        assertEquals(before, place(), "a reply loading above must not move the list")
    }

    @Test
    fun followsTheOpenedNoteWhileTheThreadLoads() {
        openThread()
        load(parents(10) + OPENED + replies(20))
        val y = openedNoteY
        assertTrue(y in 1..300, "the opened note is near the top, with a bit of its parent: $y")

        paintedAt.clear()
        load(parents(10) + "late reply" + OPENED + replies(20))
        assertEquals(y, openedNoteY, "it stays put when a reply lands above it")
        assertTrue(paintedAt.all { it == y }, "and no frame shows it elsewhere: $paintedAt, not $y")
        assertEquals(false, userHasScrolled.value, "keeping it in place is not the reader scrolling")
    }

    @Test
    fun aMouseWheelStopsIt() {
        openThread()
        load(parents(10) + OPENED + replies(20))
        val opened = place()
        compose.onNodeWithTag("thread").performMouseInput {
            moveTo(center)
            scroll(3f)
        }
        compose.waitForIdle()
        assertNotEquals(opened, place(), "the wheel moved the list")
        assertTheNextReplyDoesNotMoveIt()
    }

    @Test
    fun anArrowKeyStopsIt() = keyStopsIt(Key.DirectionDown)

    @Test
    fun theHomeKeyStopsIt() = keyStopsIt(Key.MoveHome)

    private fun keyStopsIt(key: Key) {
        openThread()
        load(parents(10) + OPENED + replies(20))
        val opened = place()
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
        assertNotEquals(opened, place(), "the key moved the list")
        assertTheNextReplyDoesNotMoveIt()
    }

    @Test
    fun aTouchDragStopsIt() {
        openThread()
        load(parents(10) + OPENED + replies(20))
        compose.onNodeWithTag("thread").performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertTheNextReplyDoesNotMoveIt()
    }

    private fun parents(count: Int) = List(count) { "parent $it" }

    private fun replies(count: Int) = List(count) { "reply $it" }

    private companion object {
        const val OPENED = "opened"
    }
}
