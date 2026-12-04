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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Whatever shape media claims, the slot it sizes stays between one to three and three to one. */
class MediaAspectRatioTest {
    @Test
    fun ordinaryRatiosAreKept() {
        assertEquals(16f / 9f, MediaAspectRatio.of(16f / 9f))
        assertEquals(1080f / 2400f, MediaAspectRatio.of(1080, 2400))
        assertEquals(1f, DimensionTag.parse("512x512")?.mediaRatioOrNull())
    }

    @Test
    fun extremeRatiosAreClamped() {
        assertEquals(MediaAspectRatio.MIN, MediaAspectRatio.of(1f / 1000f))
        assertEquals(MediaAspectRatio.MAX, MediaAspectRatio.of(1000f))
        assertEquals(MediaAspectRatio.MIN, MediaAspectRatio.of(1, 1_000_000))
        assertEquals(MediaAspectRatio.MIN, DimensionTag.parse("1x1000")?.mediaRatioOrNull())
        assertEquals(MediaAspectRatio.MAX, DimensionTag.parse("100000x1")?.mediaRatioOrNull())
    }

    @Test
    fun unusableRatiosAreNull() {
        assertNull(MediaAspectRatio.of(null))
        assertNull(MediaAspectRatio.of(0f))
        assertNull(MediaAspectRatio.of(-2f))
        assertNull(MediaAspectRatio.of(Float.NaN))
        assertNull(MediaAspectRatio.of(Float.POSITIVE_INFINITY))
        assertNull(MediaAspectRatio.of(0, 10))
        assertNull(MediaAspectRatio.of(10, 0))
    }

    /** The cache is where decoded pictures report their size: a real 1x1000 PNG lands here. */
    @Test
    fun theCacheHoldsOnlyClampedRatios() {
        val tall = "https://example.com/tall.png"
        MediaAspectRatioCache.add(tall, 1, 1000)
        assertEquals(MediaAspectRatio.MIN, MediaAspectRatioCache.get(tall))

        val wide = "https://example.com/wide.mp4"
        MediaAspectRatioCache.addMeasured(wide, 100_000, 2)
        assertEquals(MediaAspectRatio.MAX, MediaAspectRatioCache.measured(wide))

        val reported = "https://example.com/reported.mp4"
        MediaAspectRatioCache.addMeasuredRatio(reported, 1e-6f)
        assertEquals(MediaAspectRatio.MIN, MediaAspectRatioCache.get(reported))

        assertEquals(MediaAspectRatio.MIN, MediaAspectRatioCache.videoRatio("https://example.com/declared.mp4", 1f / 5000f))
    }
}
