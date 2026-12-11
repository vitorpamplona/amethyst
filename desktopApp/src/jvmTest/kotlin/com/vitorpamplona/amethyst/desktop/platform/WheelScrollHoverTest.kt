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
package com.vitorpamplona.amethyst.desktop.platform

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ScrollWheel
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystMaterialTheme
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A wheel scroll slides a new card under a still pointer. The window hides hover meanwhile, and
 * once the scroll settles the card under the pointer must draw its hover, and keep it while the
 * pointer moves inside it. Swapping the ripple configuration to hide hover lost that card's state.
 */
class WheelScrollHoverTest {
    @get:Rule
    val compose = createComposeRule()

    private var pointer = Offset.Zero

    /** The red channel under the pointer: 255 is a bare white card, less is a hover layer. */
    private fun shadeUnderPointer(): Int {
        val pixel = compose.onRoot().captureToImage().toPixelMap()[pointer.x.toInt() + 5, pointer.y.toInt()]
        return (pixel.red * 255).toInt()
    }

    private fun moveTo(to: Offset) {
        pointer = to
        compose.onNodeWithTag("feed").performMouseInput { moveTo(to) }
        compose.waitForIdle()
    }

    @OptIn(ExperimentalFoundationApi::class, ExperimentalTestApi::class)
    @Test
    fun hoverFollowsTheCardUnderTheStillPointerAfterAWheelScroll() {
        val scrolling = mutableStateOf(false)
        compose.setContent {
            AmethystMaterialTheme(darkTheme = false, showHover = !scrolling.value) {
                Box(Modifier.trackWheelScrolling(scrolling)) {
                    LazyColumn(Modifier.size(300.dp, 400.dp).testTag("feed")) {
                        items(30) {
                            // As note cards do: the theme's default indication, no explicit one.
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(100.dp)
                                    .background(Color.White)
                                    .combinedClickable(onClick = {}),
                            )
                        }
                    }
                }
            }
        }

        moveTo(Offset(50f, 90f))
        val bare = 255
        val hovered = shadeUnderPointer()
        assertTrue(hovered < bare, "a hovered card draws a hover layer, got $hovered")

        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("feed").performMouseInput { scroll(3f, ScrollWheel.Vertical) }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(bare, shadeUnderPointer(), "no hover while the wheel scrolls")

        compose.mainClock.advanceTimeBy(500)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(hovered, shadeUnderPointer(), "once the scroll settles, the card now under the pointer hovers")

        moveTo(Offset(52f, 92f))
        assertEquals(hovered, shadeUnderPointer(), "moving inside that card keeps its hover")

        moveTo(Offset(54f, 250f))
        assertEquals(hovered, shadeUnderPointer(), "moving to another card hovers that one")
    }
}
