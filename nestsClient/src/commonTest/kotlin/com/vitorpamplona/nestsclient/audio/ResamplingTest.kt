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
package com.vitorpamplona.nestsclient.audio

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertSame

class ResamplingTest {
    @Test
    fun theSameRateIsLeftAlone() {
        val pcm = shortArrayOf(1, 2, 3)
        assertSame(pcm, resampleLinear(pcm, channels = 1, fromRate = 48_000, toRate = 48_000))
    }

    @Test
    fun twiceTheRateFillsInBetween() {
        val result = resampleLinear(shortArrayOf(0, 100, 200), channels = 1, fromRate = 24_000, toRate = 48_000)
        assertContentEquals(shortArrayOf(0, 50, 100, 150, 200, 200), result)
    }

    @Test
    fun channelsStayApart() {
        val result = resampleLinear(shortArrayOf(0, -1000, 100, -2000), channels = 2, fromRate = 24_000, toRate = 48_000)
        assertContentEquals(shortArrayOf(0, -1000, 50, -1500, 100, -2000, 100, -2000), result)
    }

    @Test
    fun aFrameKeepsItsLength() {
        assertEquals(960, resampleLinear(ShortArray(882), channels = 1, fromRate = 44_100, toRate = 48_000).size)
        assertEquals(320, resampleLinear(ShortArray(960), channels = 1, fromRate = 48_000, toRate = 16_000).size)
    }
}
