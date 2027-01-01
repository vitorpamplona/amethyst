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
package com.vitorpamplona.amethyst.commons.nip15Marketplace

import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The amounts here are ones sellers publish: the zap format read 18.50 USD as "19" and 149999 as "150k". */
class MarketPriceTest {
    private val default = Locale.getDefault()

    @BeforeTest
    fun english() = Locale.setDefault(Locale.US)

    @AfterTest
    fun restore() = Locale.setDefault(default)

    @Test
    fun aPriceIsExact() {
        assertEquals("18.50 USD", formatMarketPrice("18.50", "USD"))
        assertEquals("10.99 USD", formatMarketPrice("10.99", "usd"))
        assertEquals("0.50 USD", formatMarketPrice("0.5", "USD"))
        assertEquals("0.001 USD", formatMarketPrice("0.001", "USD"))
        assertEquals("12,500 USD", formatMarketPrice("12500", "USD"))
        assertEquals("1,249.99 USD", formatMarketPrice("1249.99", "USD"))
        assertEquals("149,999 sats", formatMarketPrice("149999", "SAT"))
        assertEquals("21 sats", formatMarketPrice("21", "SATS"))
        assertEquals("0.00000001 BTC", formatMarketPrice("0.00000001", "btc"))
        assertEquals("0.05267 BTC", formatMarketPrice("0.05267000", "BTC"))
        assertEquals("0 USD", formatMarketPrice("0", "USD"))
        assertEquals("45", formatMarketPrice("45.00", null))
    }

    @Test
    fun largeAmountsKeepEveryDigit() {
        // As a Double: 90071992547409920.12 and 9223372036854775808.
        assertEquals("90,071,992,547,409,931.23 KRW", formatMarketPrice("90071992547409931.23", "KRW"))
        assertEquals("9,223,372,036,854,775,807 sats", formatMarketPrice("9223372036854775807", "sats"))
        assertEquals("92233720368547758070 sats", formatMarketPrice("92233720368547758070", "sats"))
    }

    @Test
    fun theReadersLocaleWritesTheNumber() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals("1.249,99 EUR", formatMarketPrice("1249.99", "EUR"))
        assertEquals("1.249,99 EUR", formatMarketPrice(1249.99, "EUR"))
    }

    @Test
    fun whatIsNotANumberIsShownAsWritten() {
        assertEquals("A convenir", formatMarketPrice("A convenir", "SAT"))
        assertEquals("Free", formatMarketPrice("Free", null))
        assertEquals("$0.05", formatMarketPrice("$0.05", null))
        assertEquals("1000,00", formatMarketPrice("1000,00", null))
        assertEquals("12,653 sats", formatMarketPrice("12,653", "SATS"))
        assertEquals("5 usd", formatMarketPrice("5 usd", "USD"))
    }

    @Test
    fun aFrequencyIsReadable() {
        assertEquals(PricePeriod.Known(PriceFrequency.MONTH), pricePeriod("monthly"))
        assertEquals(PricePeriod.Known(PriceFrequency.HOUR), pricePeriod("Hour"))
        assertEquals(PricePeriod.Known(PriceFrequency.YEAR), pricePeriod("per year"))
        assertEquals(PricePeriod.Written("request"), pricePeriod("request"))
        listOf(null, "", " ", "1", "1000", "fixed", "one_time", "one-time").forEach { assertNull(pricePeriod(it), "$it") }
    }
}
