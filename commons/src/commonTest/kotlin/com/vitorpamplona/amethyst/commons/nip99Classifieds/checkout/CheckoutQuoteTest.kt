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

import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.SELLER
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.by
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.catalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.option
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.product
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.shipped
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.tag
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.usd
import com.vitorpamplona.quartz.nip01Core.metadata.tags.PaymentPreference
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.PricePeriod
import com.vitorpamplona.quartz.utils.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CheckoutQuoteTest {
    private val rates = mapOf("USD" to ExchangeRate("USD", BigDecimal("100000"), "test", 7))

    private fun quote(
        vararg lines: CartLine,
        shipping: ShippingQuote = ShippingQuote.NONE,
        rates: Map<String, ExchangeRate> = this.rates,
    ) = CheckoutQuote.of(SELLER, lines.toList(), shipping, shipping.choices.firstOrNull(), rates)

    @Test
    fun linesAndShippingAddUpInSats() {
        val mug = shipped("mug", by("post", "1"))
        val lines = listOf(CartLine(mug, 2))
        val shipping = ShippingQuote.of(lines, Destination("US"), catalog(option("post")))
        val quote = quote(*lines.toTypedArray(), shipping = shipping)
        assertEquals(listOf(usd("27")), quote.totals)
        assertEquals(27_000, quote.totalInSats)
        assertEquals("test", quote.rates.getValue("USD").source)
        assertFalse(quote.isShippingSetBySeller)
        assertFalse(quote.isInBitcoin)
        assertEquals(setOf("USD"), CheckoutQuote.currenciesToConvert(lines, shipping))
    }

    @Test
    fun aMissingRateLeavesNoTotal() {
        val quote = quote(CartLine(product("a")), CartLine(product("b", price = tag("price", "5", "EUR"))))
        assertNull(quote.totalInSats)
        assertEquals(setOf("EUR"), quote.withoutRate)
        assertEquals(listOf(usd("10"), MarketMoney.of("5", "EUR")), quote.totals)
    }

    @Test
    fun satsNeedNoRate() {
        val quote = quote(CartLine(product("a", price = tag("price", "2100", "sats")), 3), rates = emptyMap())
        assertEquals(6_300, quote.totalInSats)
        assertTrue(quote.isInBitcoin)
        assertEquals(emptySet(), CheckoutQuote.currenciesToConvert(quote.lines.map { CartLine(it.product) }, ShippingQuote.NONE))
    }

    @Test
    fun eachLineSaysWhatIsWrongWithIt() {
        fun problems(line: CartLine) = quote(line).lines.single().problems
        assertEquals(emptySet(), problems(CartLine(product("a", tag("stock", "3")), 3)))
        assertEquals(setOf(LineProblem.NOT_ENOUGH_STOCK), problems(CartLine(product("a", tag("stock", "3")), 4)))
        assertEquals(setOf(LineProblem.NOT_FOR_SALE), problems(CartLine(product("a", tag("stock", "0")))))
        assertEquals(setOf(LineProblem.NOT_FOR_SALE), problems(CartLine(product("a", tag("status", "sold")))))
        assertEquals(setOf(LineProblem.CHOOSE_A_VARIATION), problems(CartLine(product("a", tag("type", "variable")))))
        assertEquals(setOf(LineProblem.NO_PRICE), problems(CartLine(product("a", price = null))))
        assertEquals(setOf(LineProblem.NO_PRICE), problems(CartLine(product("a", price = tag("price", "-5", "USD")))))
        assertEquals(setOf(LineProblem.BAD_QUANTITY), problems(CartLine(product("a"), 0)))
        assertEquals(setOf(LineProblem.ANOTHER_SELLER), problems(CartLine(product("a", seller = "ab".repeat(32)))))
        assertEquals(emptySet(), problems(CartLine(product("a", tag("visibility", "hidden")))), "hidden is off the catalog, not off sale")
    }

    @Test
    fun aRecurringPriceIsFlagged() {
        val line = quote(CartLine(product("a", price = tag("price", "10", "USD", "month")))).lines.single()
        assertEquals(PricePeriod.MONTH, line.recurrence?.period)
    }

    private fun action(
        seller: SellerInfo,
        product: ClassifiedsEvent = product("a", tag("stock", "3")),
        me: String? = "ab".repeat(32),
    ) = SellerCheckoutOptions.of(product, seller, me)

    @Test
    fun theSellerDecidesTheButton() {
        val app = SellerApp("Shop", "https://shop.example/a")
        assertEquals(CheckoutAction.Buy, action(SellerInfo(SELLER)).action)
        assertEquals(CheckoutAction.OpenApp(app), action(SellerInfo(SELLER, app = app)).action)
        assertEquals(CheckoutAction.Buy, action(SellerInfo(SELLER, PaymentPreference.LUD16, true, "a@b.c", app = app)).action, "an automatic preference beats the app")
        assertEquals(CheckoutAction.Own, action(SellerInfo(SELLER), me = SELLER).action)
        assertEquals(AskReason.NO_PRICE, assertIs<CheckoutAction.Ask>(action(SellerInfo(SELLER), product("a", price = null)).action).reason)
        assertEquals(AskReason.NOT_FOR_SALE, assertIs<CheckoutAction.Ask>(action(SellerInfo(SELLER), product("a", tag("status", "sold"))).action).reason)
        assertEquals(AskReason.DOES_NOT_TAKE_ORDERS, assertIs<CheckoutAction.Ask>(action(SellerInfo(SELLER), product("a")).action).reason)
        assertEquals(CheckoutAction.Buy, action(SellerInfo(SELLER, statesPreference = true), product("a")).action)
        assertEquals(CheckoutAction.Buy, action(SellerInfo(SELLER), product("a", tag("type", "variable"), price = null)).action, "the price is in the variations")
    }

    @Test
    fun aPriceThatIsNotANumberIsAskedAbout() {
        listOf("1000,00", "Free", "", "-1", "1e3").forEach { amount ->
            val listing = product("a", tag("type", "simple", "physical"), tag("price", amount, "USD"), price = null)
            assertIs<CheckoutAction.Ask>(action(SellerInfo(SELLER), listing).action, "price $amount")
            assertTrue(quote(CartLine(listing)).hasLineProblems, "price $amount")
        }
    }

    @Test
    fun aDirectPaymentNeedsSomewhereToPay() {
        assertEquals(DirectPayment.ToLightningAddress("a@b.c"), action(SellerInfo(SELLER, PaymentPreference.LUD16, true, "a@b.c")).directPayment)
        assertNull(action(SellerInfo(SELLER, PaymentPreference.LUD16, true)).directPayment)
        assertNull(action(SellerInfo(SELLER, PaymentPreference.MANUAL, true, "a@b.c")).directPayment)
        assertEquals(DirectPayment.WithEcash(listOf("m")), action(SellerInfo(SELLER, PaymentPreference.ECASH, true, ecashMints = listOf("m"))).directPayment)
        assertNull(action(SellerInfo(SELLER, PaymentPreference.ECASH, true)).directPayment)
    }
}
