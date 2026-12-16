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
package com.vitorpamplona.amethyst.commons.lists.quietFollows

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class QuietBucketTest {
    private val now = 1_800_000_000L
    private val month = 2_629_746L

    private fun silentFor(months: Double) = now - (months * month).toLong()

    @Test
    fun recentPostersAreNotQuiet() {
        assertNull(quietBucketFor(now, now))
        assertNull(quietBucketFor(silentFor(5.9), now))
    }

    @Test
    fun bucketsBySilence() {
        assertEquals(QuietBucket.SIX_TO_TWELVE_MONTHS, quietBucketFor(silentFor(6.0), now))
        assertEquals(QuietBucket.SIX_TO_TWELVE_MONTHS, quietBucketFor(silentFor(11.9), now))
        assertEquals(QuietBucket.ONE_TO_TWO_YEARS, quietBucketFor(silentFor(12.0), now))
        assertEquals(QuietBucket.OVER_TWO_YEARS, quietBucketFor(silentFor(30.0), now))
    }
}
