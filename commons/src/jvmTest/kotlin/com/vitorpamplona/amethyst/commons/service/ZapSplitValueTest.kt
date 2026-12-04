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
package com.vitorpamplona.amethyst.commons.service

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A zap split's share is asked from the recipient's LNURL. A share of 0 msat gets an amountless
 * invoice back, so a split that has nothing to pay must be dropped before any request.
 */
class ZapSplitValueTest {
    @Test
    fun anEvenSplitPaysEachHalf() {
        assertEquals(500_000L, zapSplitValueMilliSats(1_000_000, 1.0, 2.0))
    }

    @Test
    fun anInfiniteWeightHasNoShareToPay() {
        assertNull(zapSplitValueMilliSats(1_000_000, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY))
        assertNull(zapSplitValueMilliSats(1_000_000, 1.0, Double.POSITIVE_INFINITY))
        assertNull(zapSplitValueMilliSats(1_000_000, Double.NaN, 2.0))
    }

    @Test
    fun aShareThatRoundsToNothingIsNotPaid() {
        assertNull(zapSplitValueMilliSats(1_000_000, 0.0001, 1.0))
    }

    @Test
    fun aNegativeWeightIsNotPaid() {
        assertNull(zapSplitValueMilliSats(1_000_000, -1.0, 1.0))
    }
}
