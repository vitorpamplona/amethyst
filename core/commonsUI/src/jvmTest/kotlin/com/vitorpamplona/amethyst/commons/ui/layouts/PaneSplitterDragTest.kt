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
package com.vitorpamplona.amethyst.commons.ui.layouts

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A pane held at its widest stops the line while the pointer runs on; dragging back leaves it
 * there until the pointer is over it again, then the line follows.
 */
class PaneSplitterDragTest {
    @get:Rule
    val compose = createComposeRule()

    private var width by mutableFloatStateOf(150f)

    /** A pane between 100 and 200 dp, resized the way the app's panes are: from the width it last composed. */
    private fun setPane() {
        // A Retina screen's density: at 1x the hairline rounds to no width, and the strip is not hit.
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f)) {
                Row(Modifier.size(400.dp)) {
                    val composed = width
                    Box(Modifier.width(composed.dp).fillMaxHeight())
                    PaneSplitter(
                        onDrag = { width = (composed + it).coerceIn(100f, 200f) },
                        modifier = Modifier.testTag("splitter"),
                    )
                }
            }
        }
    }

    /** Moves the pointer [steps] times by [dp] (2 px each at this density), letting a frame pass after each. */
    private fun move(
        steps: Int,
        dp: Float,
    ) = repeat(steps) {
        compose.onNodeWithTag("splitter").performTouchInput { moveBy(Offset(dp * 2f, 0f)) }
        compose.waitForIdle()
    }

    @Test
    fun lineWaitsForThePointerAfterHittingALimit() {
        setPane()
        val splitter = compose.onNodeWithTag("splitter")
        splitter.performTouchInput { down(center) }

        // 100 dp right: the line follows to the limit at 200, the pointer ends 50 dp past it.
        move(10, 10f)
        assertEquals(200f, width, 1f)

        // 30 dp back: still right of the line, which stays at the limit.
        move(3, -10f)
        assertEquals(200f, width, 1f)

        // 40 dp more: the pointer crosses the line at 200 and takes it 20 past, to 180.
        move(4, -10f)
        assertEquals(180f, width, 1f)
        splitter.performTouchInput { up() }
    }
}
