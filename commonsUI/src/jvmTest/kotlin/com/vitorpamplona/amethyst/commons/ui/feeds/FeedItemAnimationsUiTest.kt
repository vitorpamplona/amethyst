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
package com.vitorpamplona.amethyst.commons.ui.feeds

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Rule
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * With the stock `animateItem()` specs, under the same drag, the card after a grown one is still
 * drawn 100 dp up, over the grown card, and a removed card is still painted on top of the list.
 *
 * While a feed scrolls, its item animations must not leave cards behind the list: a card that grows
 * moves the cards below it at once, and a removed card is gone at once. When the list is idle the
 * same changes still animate.
 */
class FeedItemAnimationsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val keys = mutableStateListOf<Int>().apply { addAll(0 until 30) }
    private val heights = mutableStateMapOf<Int, Dp>()
    private val listState = LazyListState()
    private val red = mutableStateMapOf<Int, Boolean>()

    private fun show() {
        compose.setContent {
            val animations = rememberFeedItemAnimations(listState)
            LazyColumn(state = listState, modifier = Modifier.height(400.dp).width(200.dp).testTag("list")) {
                items(keys, key = { it }) { key ->
                    Box(
                        Modifier
                            .animateItem(placementSpec = animations.placement, fadeOutSpec = animations.fadeOut)
                            .fillMaxWidth()
                            .height(heights[key] ?: 100.dp)
                            .background(
                                if (key == REMOVED || red[key] == true) {
                                    Color.Red
                                } else if (key % 2 == 0) {
                                    Color.Blue
                                } else {
                                    Color.Green
                                },
                            ).testTag("item$key"),
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    /** Puts a finger down and drags the list up, leaving the finger down so the scroll stays in progress. */
    private fun startDrag() {
        compose.onNodeWithTag("list").performTouchInput {
            down(center)
            moveBy(Offset(0f, -80f))
            moveBy(Offset(0f, -80f))
        }
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        assertTrue(listState.isScrollInProgress, "the drag should keep the scroll in progress")
    }

    /** Flings the list up and lets the fling run a few frames, so it is still going. */
    private fun startFling() {
        compose.onNodeWithTag("list").performTouchInput {
            swipeUp(startY = bottom - 10f, endY = top + 10f, durationMillis = 200)
        }
        frames(3)
        assertTrue(listState.isScrollInProgress, "the fling should still be running")
    }

    private fun endFling() {
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    private fun endDrag() {
        compose.onNodeWithTag("list").performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    private fun frames(count: Int) = repeat(count) { compose.mainClock.advanceTimeByFrame() }

    private fun firstVisibleKey() = keys[listState.firstVisibleItemIndex]

    /** How far the card after [key] is drawn from where the layout put it, right under [key]. */
    private fun gapAfter(key: Int): Dp {
        val bottom = compose.onNodeWithTag("item$key").getBoundsInRoot().bottom
        val nextTop = compose.onNodeWithTag("item${key + 1}").getBoundsInRoot().top
        return nextTop - bottom
    }

    private fun growAndMeasureGap(below: Int = 0): Dp {
        val anchor = keys[listState.firstVisibleItemIndex + below]
        heights[anchor] = 200.dp
        frames(2)
        return gapAfter(anchor)
    }

    @Test
    fun aCardGrowingMidScrollMovesTheCardsBelowAtOnce() {
        show()
        startDrag()
        val gap = growAndMeasureGap()
        assertTrue(abs(gap.value) < 1f, "the next card should sit right under the grown one, but was $gap away")
        endDrag()
    }

    @Test
    fun aCardGrowingInAnIdleListStillSlidesTheCardsBelow() {
        show()
        val gap = growAndMeasureGap()
        assertTrue(abs(gap.value) > 10f, "the next card should still be sliding into place, but was $gap away")
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(0f, gapAfter(firstVisibleKey()).value, 1f)
    }

    @Test
    fun aCardRemovedMidScrollIsNotDrawnOverTheFeed() {
        show()
        startDrag()
        compose.runOnIdle { keys.remove(REMOVED) }
        frames(3)
        assertEquals(0, removedPixels(), "the removed card should not be painted over the list")
        endDrag()
    }

    /** Samples of the list's screenshot in the removed card's red, at any opacity worth seeing. */
    private fun removedPixels(): Int {
        val pixels = compose.onNodeWithTag("list").captureToImage().toPixelMap()
        var reddish = 0
        for (x in 0 until pixels.width step 4) {
            for (y in 0 until pixels.height step 4) {
                val c = pixels[x, y]
                if (c.red > 0.5f && c.red > c.blue + 0.2f && c.red > c.green + 0.2f) reddish++
            }
        }
        return reddish
    }

    @Test
    fun aCardGrowingMidFlingMovesTheCardsBelowAtOnce() {
        show()
        startFling()
        val gap = growAndMeasureGap(below = 1)
        assertTrue(listState.isScrollInProgress, "the fling should still be running")
        assertTrue(abs(gap.value) < 1f, "the next card should sit right under the grown one, but was $gap away")
        endFling()
    }

    @Test
    fun aCardRemovedMidFlingIsNotDrawnOverTheFeed() {
        show()
        startFling()
        val removed = keys[listState.firstVisibleItemIndex + 1]
        red[removed] = true
        frames(1)
        assertTrue(removedPixels() > 0, "the card to remove should be on screen before it goes")
        compose.runOnIdle { keys.remove(removed) }
        frames(3)
        assertTrue(listState.isScrollInProgress, "the fling should still be running")
        assertTrue(compose.onAllNodesWithTag("item$removed").fetchSemanticsNodes().isEmpty())
        assertEquals(0, removedPixels(), "the removed card should not be painted over the list")
        endFling()
    }

    private companion object {
        // Visible at the top of the list once the drag has scrolled it a little.
        const val REMOVED = 2
    }
}
