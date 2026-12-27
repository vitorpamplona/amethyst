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
package com.vitorpamplona.amethyst.commons.ui.richtext

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SpaceWidthTest {
    @Composable
    private fun measured(style: TextStyle): Dp {
        val px =
            rememberTextMeasurer()
                .measure(" ", style)
                .size.width
        return with(LocalDensity.current) { px.toDp() }
    }

    @Test
    fun remembersOneWidthPerStyleAndDensity() =
        runComposeUiTest {
            val styles = listOf(TextStyle(fontSize = 14.sp), TextStyle(fontSize = 40.sp))
            val got = mutableListOf<Dp>()
            val expected = mutableListOf<Dp>()
            setContent {
                // Twice, so that the second round is answered from the cache.
                repeat(2) {
                    for (density in listOf(1f, 3f)) {
                        CompositionLocalProvider(LocalDensity provides Density(density)) {
                            for (style in styles) {
                                got += measureSpaceWidth(style)
                                expected += measured(style)
                            }
                        }
                    }
                }
            }
            waitForIdle()
            assertEquals(expected, got)
            assertTrue(got[0] > 0.dp && got[1] > got[0], "A larger font has a wider space: $got")
        }
}
