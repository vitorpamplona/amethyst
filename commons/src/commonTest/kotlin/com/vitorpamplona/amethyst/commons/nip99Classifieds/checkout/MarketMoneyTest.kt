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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout

import com.vitorpamplona.amethyst.commons.service.lnurl.LnurlHttpResponse
import com.vitorpamplona.amethyst.commons.service.lnurl.LnurlHttpTransport
import com.vitorpamplona.quartz.utils.BigDecimal
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class MarketMoneyTest {
    private fun money(
        amount: String,
        currency: String,
    ) = MarketMoney.of(amount, currency)!!

    private fun rate(
        price: String,
        currency: String = "USD",
    ) = ExchangeRate(currency, BigDecimal(price), "test", 0)

    @Test
    fun bitcoinUnitsNeedNoRate() {
        listOf("sat", "sats", "SATS", "Satoshis").forEach { assertEquals(2_100, money("2100", it).toSats()) }
        assertEquals(1, money("0.00000001", "BTC").toSats())
        assertEquals(2_100_000_000_000_000, money("21000000", "btc").toSats())
        assertNull(money("21000000.1", "BTC").toSats(), "more than there will be")
        assertEquals(2, money("1001", "msats").toSats(), "a fraction is the buyer's to pay")
        assertEquals(3, money("2.1", "sats").toSats())
    }

    @Test
    fun fiatRoundsUpExactly() {
        assertEquals(10_000, money("10", "USD").toSats(rate("100000")))
        assertEquals(10_001, money("10.000001", "USD").toSats(rate("100000")))
        assertEquals(33_334, money("1", "USD").toSats(rate("3000")))
        assertEquals(1, money("0.01", "USD").toSats(rate("100000000")))
        // 0.1 + 0.2 in doubles is a little over 0.3, which would cost a sat too many.
        assertEquals(300, (money("0.1", "USD") + money("0.2", "USD")).toSats(rate("100000")))
        assertEquals(0, money("0", "USD").toSats(rate("100000")))
    }

    @Test
    fun aRateOfAnotherCurrencyIsNotUsed() {
        assertNull(money("10", "EUR").toSats(rate("100000")))
        assertNull(money("10", "EUR").toSats())
        assertNull(money("10", "USD").toSats(rate("0")))
    }

    @Test
    fun hostileAmountsAreRefused() {
        listOf("-1", "1e9", "NaN", "Infinity", "", "ten", "1,000", "9".repeat(100)).forEach { assertNull(MarketMoney.of(it, "USD"), it) }
        assertNull(MarketMoney.of("1", " "))
        assertNull(MarketMoney.of("1", null))
        assertNull(money("9".repeat(40), "USD").toSats(rate("1")))
    }

    @Test
    fun totalsKeepCurrenciesApart() {
        val totals = listOf(money("1.10", "USD"), money("100", "sats"), money("2.2", "usd"), money("5", "SAT")).totals()
        assertEquals(listOf(money("3.3", "USD"), money("105", "SATS")), totals)
        assertFailsWith<IllegalArgumentException> { money("1", "USD") + money("1", "EUR") }
        assertEquals(money("1.0", "USD").hashCode(), money("1.00", "USD").hashCode())
        assertNotEquals(money("1", "USD"), money("1", "EUR"))
    }

    @Test
    fun conduitCountsCentsButWholeSats() {
        assertEquals(money("5.99", "USD"), MarketMoney.ofMinor(599, "usd"))
        assertEquals(money("599", "SATS"), MarketMoney.ofMinor(599, "SATS"))
    }

    private class Source(
        var body: String = """{"time":1786953600,"USD":100000,"EUR":"92000.5","GBP":-1,"X":3}""",
        var status: Int = 200,
    ) : LnurlHttpTransport {
        val urls = ArrayList<String>()

        override suspend fun get(url: String): LnurlHttpResponse {
            urls += url
            return LnurlHttpResponse(status, "", body)
        }
    }

    @Test
    fun oneAnswerServesFiveMinutes() =
        runTest {
            val source = Source()
            var now = 1_000L
            val rates = MempoolExchangeRates(source) { now }
            val found = List(5) { async { rates.rateOf("USD") } }.awaitAll().map { assertIs<ExchangeRateLookup.Found>(it).rate }
            assertEquals("mempool.space", found.first().source)
            assertEquals(1_000, found.first().time)
            now += 299
            assertIs<ExchangeRateLookup.Found>(rates.rateOf("EUR"))
            assertEquals(listOf("https://mempool.space/api/v1/prices"), source.urls)
            now += 2
            rates.rateOf("USD")
            assertEquals(2, source.urls.size)
        }

    @Test
    fun aCurrencyItLacksHasNoRate() =
        runTest {
            val rates = MempoolExchangeRates(Source()) { 0 }
            assertIs<ExchangeRateLookup.Unsupported>(rates.rateOf("ARS"))
            assertIs<ExchangeRateLookup.Unsupported>(rates.rateOf("GBP"), "-1 is no price")
        }

    @Test
    fun aBadAnswerIsNotKept() =
        runTest {
            val source = Source(status = 500)
            val rates = MempoolExchangeRates(source) { 0 }
            assertIs<ExchangeRateLookup.Unavailable>(rates.rateOf("USD"))
            source.status = 200
            source.body = "<html>"
            assertIs<ExchangeRateLookup.Unavailable>(rates.rateOf("USD"))
            source.body = """{"USD":100000}"""
            assertIs<ExchangeRateLookup.Found>(rates.rateOf("USD"))
        }
}
