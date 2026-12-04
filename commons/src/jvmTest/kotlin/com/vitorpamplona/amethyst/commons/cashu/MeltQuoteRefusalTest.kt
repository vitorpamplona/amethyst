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
package com.vitorpamplona.amethyst.commons.cashu

import com.vitorpamplona.amethyst.commons.notices.CashuMeltNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The automatic melt's trust boundary: the user never sees the quote, so a mint that quotes
 * another amount, or a fee above the slack, must be refused before anything is spent.
 */
class MeltQuoteRefusalTest {
    private fun refusal(
        quotedSats: Long,
        feeReserveSats: Long = 1,
        inputFeeSats: Long = 0,
        floorSats: Long = 21,
        ceilSats: Long = 21,
    ): CashuMeltNotice? = MeltPlanner.quoteRefusal(floorSats, ceilSats, quotedSats, feeReserveSats, inputFeeSats)

    @Test
    fun `a quote for exactly the invoice, with a fee in the slack, is paid`() {
        assertNull(refusal(quotedSats = 21))
        assertNull(refusal(quotedSats = 21, feeReserveSats = 1))
    }

    @Test
    fun `a quote below or above the invoice is a wrong quote`() {
        assertEquals(CashuMeltNotice.WrongQuote(invoiceSats = 21, quotedSats = 20), refusal(quotedSats = 20))
        assertEquals(CashuMeltNotice.WrongQuote(invoiceSats = 21, quotedSats = 22), refusal(quotedSats = 22))
    }

    @Test
    fun `an invoice asking millisatoshis may be quoted at either whole sat`() {
        assertNull(refusal(quotedSats = 21, floorSats = 21, ceilSats = 22))
        assertNull(refusal(quotedSats = 22, floorSats = 21, ceilSats = 22))
        assertEquals(CashuMeltNotice.WrongQuote(invoiceSats = 21, quotedSats = 20), refusal(quotedSats = 20, floorSats = 21, ceilSats = 22))
        assertEquals(CashuMeltNotice.WrongQuote(invoiceSats = 21, quotedSats = 23), refusal(quotedSats = 23, floorSats = 21, ceilSats = 22))
    }

    @Test
    fun `a fee at the slack is paid and one above it is refused`() {
        // 21 sats: the slack is its 10-sat floor.
        assertNull(refusal(quotedSats = 21, feeReserveSats = 10))
        assertEquals(CashuMeltNotice.FeeTooHigh(invoiceSats = 21, feeSats = 11, maxFeeSats = 10), refusal(quotedSats = 21, feeReserveSats = 11))
    }

    @Test
    fun `the mint's input fee counts toward the slack`() {
        assertNull(refusal(quotedSats = 21, feeReserveSats = 8, inputFeeSats = 2))
        assertEquals(CashuMeltNotice.FeeTooHigh(invoiceSats = 21, feeSats = 11, maxFeeSats = 10), refusal(quotedSats = 21, feeReserveSats = 8, inputFeeSats = 3))
    }

    @Test
    fun `a large invoice gets its percentage slack, taken at the ceiling`() {
        assertNull(refusal(quotedSats = 10_000, feeReserveSats = 200, floorSats = 10_000, ceilSats = 10_000))
        assertEquals(
            CashuMeltNotice.FeeTooHigh(invoiceSats = 10_000, feeSats = 201, maxFeeSats = 200),
            refusal(quotedSats = 10_000, feeReserveSats = 201, floorSats = 10_000, ceilSats = 10_000),
        )

        // 2,049.5 sats: the slack is the one of its ceiling, 2,050 (41, where 2,049 gives 40),
        // whichever whole sat the mint quotes.
        assertNull(refusal(quotedSats = 2_049, feeReserveSats = 41, floorSats = 2_049, ceilSats = 2_050))
        assertEquals(
            CashuMeltNotice.FeeTooHigh(invoiceSats = 2_050, feeSats = 42, maxFeeSats = 41),
            refusal(quotedSats = 2_050, feeReserveSats = 42, floorSats = 2_049, ceilSats = 2_050),
        )
    }
}
