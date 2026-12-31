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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.sell

import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketCategory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PriceInputTest {
    @Test
    fun plainDecimalsKeepTheirDigits() {
        assertEquals("18.00", PriceInput.decimal(" 18.00 "))
        assertEquals("0", PriceInput.decimal("0"))
        assertEquals("12.50", PriceInput.decimal("12,50"))
        assertEquals("99999999999999999999.123456789", PriceInput.decimal("99999999999999999999.123456789"))
    }

    @Test
    fun whatIsNotAPlainDecimalIsRefused() {
        listOf("1,000", "1.000,50", "1 000", "1e3", "+5", "0x10", ".5", "5.", "free", "$5", "\u0661\u0662", "NaN").forEach {
            assertNull(PriceInput.decimal(it), it)
            assertEquals(AmountProblem.NOT_A_NUMBER, PriceInput.problem(it, "USD"), it)
        }
        assertEquals(AmountProblem.NEGATIVE, PriceInput.problem("-5", "USD"))
        assertEquals(AmountProblem.MISSING, PriceInput.problem("  ", "USD"))
    }

    @Test
    fun satsAreWhole() {
        assertEquals(AmountProblem.FRACTION_OF_A_SAT, PriceInput.problem("10.5", "sats"))
        assertNull(PriceInput.problem("10.0", "SAT"))
        assertNull(PriceInput.problem("0.00001", "BTC"))
        assertNull(PriceInput.problem("0", "USD"))
    }

    @Test
    fun aThousandsSeparatorIsNotReadAsADecimalPoint() {
        listOf("1.000" to "SATS", "1.000" to "sat", "12.500" to "EUR", "1.250" to "USD").forEach { (typed, currency) ->
            assertNotNull(PriceInput.problem(typed, currency), "$typed $currency")
        }
        listOf("1.250" to "BTC", "1.250" to "KWD", "1.250" to "bhd", "0.125" to "USD", "1.2500" to "USD", "1000.00" to "EUR").forEach { (typed, currency) ->
            assertNull(PriceInput.problem(typed, currency), "$typed $currency")
        }
    }

    @Test
    fun stockIsAWholeNonNegativeNumber() {
        assertEquals(12, PriceInput.count(" 12 "))
        listOf("-1", "1.5", "", "many", "+3").forEach { assertNull(PriceInput.count(it), it) }
    }

    @Test
    fun billingFrequenciesOfOtherAppsAreUnderstood() {
        assertEquals(BillingFrequency.WEEK, BillingFrequency.of("W"))
        assertEquals(BillingFrequency.MONTH, BillingFrequency.of("Month"))
        assertNull(BillingFrequency.of("fortnight"))
        assertNull(BillingFrequency.of(""))
    }

    @Test
    fun currenciesAreWrittenOneWay() {
        assertEquals("SATS", MarketCurrencies.normalize("sat"))
        assertEquals("SATS", MarketCurrencies.normalize(null))
        assertEquals("EUR", MarketCurrencies.normalize("eur"))
    }

    @Test
    fun categoriesReadTheStableTagAndTheOldLocalizedLabels() {
        assertEquals("clothing", MarketCategory.CLOTHING.tag)
        MarketCategory.entries.forEach {
            assertEquals(it, MarketCategory.of(it.tag))
            assertEquals(it.tag, it.tag.lowercase())
        }
        assertEquals(MarketCategory.CLOTHING, MarketCategory.of("Clothing"))
        assertEquals(MarketCategory.CLOTHING, MarketCategory.of("Roupas"))
        assertEquals(MarketCategory.BOOKS, MarketCategory.of("Livros"))
        assertNull(MarketCategory.of("vintage"))
    }
}
