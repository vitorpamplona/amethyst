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
package com.vitorpamplona.amethyst.commons.video.hls

import kotlin.test.Test
import kotlin.test.assertEquals

class HlsRenditionCapTest {
    private val ladder = listOf(640 to 360, 1280 to 720, 1920 to 1080)

    @Test
    fun picksTheSmallestThatFillsTheView() {
        assertEquals(0, bestHlsRenditionFor(400, 225, ladder))
        assertEquals(1, bestHlsRenditionFor(1000, 562, ladder))
        assertEquals(2, bestHlsRenditionFor(1900, 1069, ladder))
    }

    @Test
    fun aViewLargerThanEveryRenditionHoldsNothingBack() {
        assertEquals(NO_HLS_RENDITION_CAP, bestHlsRenditionFor(3840, 2160, ladder))
    }

    @Test
    fun aViewWithoutASizeHoldsNothingBack() {
        assertEquals(NO_HLS_RENDITION_CAP, bestHlsRenditionFor(0, 0, ladder))
    }

    @Test
    fun aLandscapeStreamInAnUprightViewIsMeasuredAsIfItTurned() {
        assertEquals(1, bestHlsRenditionFor(720, 1280, ladder))
        assertEquals(1, bestHlsRenditionFor(600, 1200, ladder))
    }

    @Test
    fun keepsEveryBitrateOfTheSizeThatFills() {
        assertEquals(2, bestHlsRenditionFor(1000, 562, listOf(640 to 360, 1280 to 720, 1280 to 720, 1920 to 1080)))
    }

    @Test
    fun renditionsWithoutASizeAreNeverTheAnswer() {
        assertEquals(NO_HLS_RENDITION_CAP, bestHlsRenditionFor(400, 225, listOf(0 to 0, 0 to 0)))
        assertEquals(1, bestHlsRenditionFor(400, 225, listOf(0 to 0, 640 to 360)))
    }
}
