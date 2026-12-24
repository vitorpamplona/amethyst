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
package com.vitorpamplona.amethyst.commons.paymentTargets

import com.vitorpamplona.quartz.nipA3PaymentTargets.PaymentTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PaymentTargetsEditTest {
    @Test
    fun addStoresTheCanonicalTypeTrimmedAndOnce() {
        val added = PaymentTargetsEdit.add(emptyList(), "btc", "  bc1qexample ")
        assertEquals(listOf(PaymentTarget("bitcoin", "bc1qexample")), added)
        assertNull(PaymentTargetsEdit.add(added!!, "bitcoin", "bc1qexample"), "a duplicate changes nothing")
        assertNull(PaymentTargetsEdit.add(added, " ", "x"))
    }

    @Test
    fun removeMatchesTheStoredSpelling() {
        val list = listOf(PaymentTarget("bitcoin", "bc1qexample"))
        assertEquals(emptyList(), PaymentTargetsEdit.remove(list, "btc", "bc1qexample"))
        assertNull(PaymentTargetsEdit.remove(list, "bitcoin", "other"))
    }
}
