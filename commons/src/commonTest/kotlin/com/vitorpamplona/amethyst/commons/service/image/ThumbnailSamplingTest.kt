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
package com.vitorpamplona.amethyst.commons.service.image

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The avatar thumbnail cache sampled by the shorter side only, so an extreme strip (100 x 1,000,000)
 * decoded at full size. The sample now also bounds the decoded pixel count.
 */
class ThumbnailSamplingTest {
    @Test
    fun ordinaryPhotosKeepTheShortSideAboveTheTarget() {
        assertEquals(8, thumbnailSampleSize(4000, 3000, 256))
        assertEquals(1, thumbnailSampleSize(300, 300, 256))
        assertEquals(1, thumbnailSampleSize(0, 0, 256))
    }

    @Test
    fun anExtremeStripIsSampledDown() {
        val sample = thumbnailSampleSize(100, 1_000_000, 256)
        assertTrue((100L / sample) * (1_000_000L / sample) <= MAX_THUMBNAIL_DECODE_PIXELS, "sample $sample")
    }

    @Test
    fun aHugeSquareIsSampledDown() {
        val sample = thumbnailSampleSize(30000, 30000, 256)
        assertTrue((30000L / sample) * (30000L / sample) <= MAX_THUMBNAIL_DECODE_PIXELS, "sample $sample")
    }
}
