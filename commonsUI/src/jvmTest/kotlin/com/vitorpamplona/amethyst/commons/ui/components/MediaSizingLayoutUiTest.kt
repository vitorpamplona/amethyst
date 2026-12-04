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

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.MediaAspectRatio
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A feed is a lazy list, so a media slot gets unbounded height: a slot a thousand widths tall is
 * past what a layout constraint can hold, and laying it out threw. These lay such media out in a
 * [LazyColumn] the width of a desktop column and check that the feed draws, and the slot stays at
 * most [MediaAspectRatio.MIN] wide for its height.
 */
@OptIn(ExperimentalTestApi::class)
class MediaSizingLayoutUiTest {
    /** A picture that reports a 1x1000 size, as a decoded tall PNG does. */
    private object TallPicture : Painter() {
        override val intrinsicSize = Size(1f, 1000f)

        override fun DrawScope.onDraw() {}
    }

    private fun assertSlotIsBounded(slot: SemanticsNodeInteraction) {
        val bounds = slot.getUnclippedBoundsInRoot()
        val width = bounds.right - bounds.left
        val height = bounds.bottom - bounds.top
        assertTrue(height.value <= width.value / MediaAspectRatio.MIN + 1f, "slot is $width x $height")
    }

    @Test
    fun aDeclaredThousandToOneSlotLaysOut() =
        runComposeUiTest {
            setContent {
                LazyColumn(Modifier.size(1000.dp, 800.dp)) {
                    item { Box(mediaSizingModifier(1f / 1000f, ContentScale.FillWidth).testTag("slot")) }
                    item { Text("after") }
                }
            }
            assertSlotIsBounded(onNodeWithTag("slot"))
        }

    @Test
    fun anUndeclaredTallPictureLaysOut() =
        runComposeUiTest {
            setContent {
                LazyColumn(Modifier.size(1000.dp, 800.dp)) {
                    item {
                        Box(mediaSizingModifier(null, ContentScale.FillWidth).testTag("slot")) {
                            Image(TallPicture, contentDescription = null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    item { Text("after") }
                }
            }
            assertSlotIsBounded(onNodeWithTag("slot"))
        }

    @Test
    fun anOrdinarySlotKeepsItsShape() =
        runComposeUiTest {
            setContent {
                LazyColumn(Modifier.size(1000.dp, 800.dp)) {
                    item { Box(mediaSizingModifier(2f, ContentScale.FillWidth).testTag("slot")) }
                }
            }
            val bounds = onNodeWithTag("slot").getUnclippedBoundsInRoot()
            assertTrue((bounds.bottom - bounds.top).value in 499f..501f, "slot is $bounds")
            onNodeWithTag("slot").assertIsDisplayed()
        }
}
