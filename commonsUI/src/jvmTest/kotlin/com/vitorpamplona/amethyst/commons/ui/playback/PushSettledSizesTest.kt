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
package com.vitorpamplona.amethyst.commons.ui.playback

import androidx.compose.ui.unit.IntSize
import com.vitorpamplona.amethyst.commons.ui.playback.controls.pushSettledSizes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class PushSettledSizesTest {
    @Test
    fun theKeyboardsAnimationIsOnePush() =
        runTest {
            val sizes = MutableStateFlow(IntSize.Zero)
            val pushed = mutableListOf<IntSize>()
            backgroundScope.launch { pushSettledSizes(sizes) { pushed += it } }
            runCurrent()
            assertEquals(emptyList(), pushed, "nothing is measured yet")

            sizes.value = IntSize(1080, 900)
            runCurrent()
            assertEquals(listOf(IntSize(1080, 900)), pushed, "the first size goes at once")

            for (height in 890 downTo 700 step 10) {
                sizes.value = IntSize(1080, height)
                delay(16)
            }
            assertEquals(1, pushed.size, "none while it moves")

            advanceUntilIdle()
            delay(1_000)
            assertEquals(listOf(IntSize(1080, 900), IntSize(1080, 700)), pushed)
        }
}
