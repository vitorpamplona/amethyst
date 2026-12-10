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
 * A pane held at its widest stops the line while the pointer runs on; dragging back, the line
 * stays put until the pointer is over it again, then follows it.
 */
class PaneSplitterDragTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun lineWaitsForThePointerAfterHittingALimit() {
        var width by mutableFloatStateOf(150f)
        // A Retina screen's density: at 1x the hairline rounds to no width, and the strip is not hit.
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f)) {
                Row(Modifier.size(400.dp)) {
                    Box(Modifier.width(width.dp).fillMaxHeight())
                    PaneSplitter(
                        onDrag = { width = (width + it).coerceIn(100f, 200f) },
                        modifier = Modifier.testTag("splitter"),
                    )
                }
            }
        }

        val splitter = compose.onNodeWithTag("splitter")
        splitter.performTouchInput { down(center) }
        // Each move is 10 dp. 100 dp right: the line follows to the limit at 200, the pointer ends 50 dp past it.
        repeat(10) {
            splitter.performTouchInput { moveBy(Offset(20f, 0f)) }
            compose.waitForIdle()
        }
        assertEquals(200f, width, 1f)

        // 30 dp back: still right of the line, which stays at the limit.
        repeat(3) {
            splitter.performTouchInput { moveBy(Offset(-20f, 0f)) }
            compose.waitForIdle()
        }
        assertEquals(200f, width, 1f)

        // 40 dp more: the pointer crosses the line at 200 and drags it 20 past, to 180.
        repeat(4) {
            splitter.performTouchInput { moveBy(Offset(-20f, 0f)) }
            compose.waitForIdle()
        }
        assertEquals(180f, width, 1f)
        splitter.performTouchInput { up() }
    }

    @Test
    fun followMovesOnlyPastTheGrabPoint() {
        assertEquals(10f, splitterFollow(offset = 10f, moved = 10f))
        assertEquals(0f, splitterFollow(offset = 40f, moved = -10f))
        assertEquals(-5f, splitterFollow(offset = -5f, moved = -10f))
        assertEquals(0f, splitterFollow(offset = -40f, moved = 10f))
        assertEquals(3f, splitterFollow(offset = 3f, moved = 10f))
        assertEquals(-10f, splitterFollow(offset = -12f, moved = -10f))
    }
}
