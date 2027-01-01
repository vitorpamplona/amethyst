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

import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.by
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.catalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.collection
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.option
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.product
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.shipped
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.tag
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.usd
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShippingQuoteTest {
    private val us = Destination("US")

    private fun quote(
        product: ClassifiedsEvent,
        catalog: ShippingCatalog,
        to: Destination = us,
        quantity: Long = 1,
    ) = ShippingQuote.of(listOf(CartLine(product, quantity)), to, catalog)

    private fun ShippingQuote.cost() = (choices.single().charge as ShippingCharge.Known).amounts

    private fun ShippingQuote.unknown() = (choices.single().charge as ShippingCharge.SetBySeller).reason

    @Test
    fun aDigitalProductSkipsShipping() {
        val quote = quote(product("ebook", tag("type", "simple", "digital"), by("post")), catalog(option("post")))
        assertEquals(ShippingQuote.NONE, quote)
        assertEquals(DeliveryNeed.UNSTATED, quote(product("thing"), catalog()).need)
        assertEquals(DeliveryNeed.SHIPPED, product("thing", by("post")).deliveryNeed())
    }

    @Test
    fun anExtraCostIsPerItemInTheProductsCurrency() {
        val quote = quote(shipped("mug", by("post", "2.50")), catalog(option("post")), quantity = 3)
        assertEquals(listOf(usd("12.50")), quote.cost())
        val mixed = quote(shipped("mug", by("post", "100"), price = tag("price", "500", "SATS")), catalog(option("post")))
        assertEquals(listOf(usd("5"), MarketMoney.sats(100)), mixed.cost())
    }

    @Test
    fun aCollectionGivesOnlyWhatTheProductNames() {
        val summer = collection("summer", by("post", "1"))
        val named = quote(shipped("mug", by("summer", "0.5", ProductCollectionEvent.KIND)), catalog(option("post"), collections = listOf(summer)))
        assertEquals(listOf(usd("6.50")), named.cost())
        val listedOnly = quote(shipped("mug"), catalog(option("post"), collections = listOf(summer)))
        assertEquals(emptyList(), listedOnly.choices)
        val both = quote(shipped("mug", by("summer", kind = ProductCollectionEvent.KIND), by("post", "3")), catalog(option("post"), collections = listOf(summer)))
        assertEquals(listOf(usd("8")), both.cost(), "the product's own word comes first")
    }

    @Test
    fun aCountryLimitRefusesTheOthers() {
        val eu = option("eu", tag("country", "DE", "FR"))
        val product = shipped("mug", by("eu"))
        assertEquals(ShippingRefusal.COUNTRY, quote(product, catalog(eu)).refused.single().reason)
        assertEquals(1, quote(product, catalog(eu), Destination("de")).choices.size)
        assertEquals(setOf(UncheckedLimit.COUNTRY), quote(product, catalog(eu), Destination()).choices.single().unchecked)
    }

    @Test
    fun aRegionLimitHoldsInsideItsCountry() {
        val florida = option("fl", tag("country", "US", "CA"), tag("region", "US-FL"))
        val product = shipped("mug", by("fl"))
        assertEquals(1, quote(product, catalog(florida), Destination("US", "FL")).choices.size)
        assertEquals(1, quote(product, catalog(florida), Destination("US", "us-fl")).choices.size)
        assertEquals(ShippingRefusal.REGION, quote(product, catalog(florida), Destination("US", "GA")).refused.single().reason)
        assertEquals(setOf(UncheckedLimit.REGION), quote(product, catalog(florida), Destination("US", "Florida")).choices.single().unchecked)
        assertEquals(emptySet(), quote(product, catalog(florida), Destination("CA", "ON")).choices.single().unchecked)
    }

    @Test
    fun weightLimitsConvertUnits() {
        val light = option("light", tag("weight-max", "2", "lb"))

        fun of(
            weight: String,
            unit: String,
            quantity: Long = 1,
        ) = quote(shipped("mug", by("light"), tag("weight", weight, unit)), catalog(light), quantity = quantity)
        assertEquals(1, of("2", "lb").choices.size)
        assertEquals(1, of("32", "oz").choices.size, "exactly the limit")
        assertEquals(ShippingRefusal.TOO_HEAVY, of("1", "kg").refused.single().reason)
        assertEquals(ShippingRefusal.TOO_HEAVY, of("1", "lb", 3).refused.single().reason)
        assertEquals(setOf(UncheckedLimit.WEIGHT), quote(shipped("mug", by("light")), catalog(light)).choices.single().unchecked)
    }

    @Test
    fun aBoxFitsTurnedAnyWay() {
        val small = option("small", tag("dim-max", "30x20x10", "cm"))

        fun of(size: String) = quote(shipped("mug", by("small"), tag("dim", size, "cm")), catalog(small))
        assertEquals(1, of("10x30x20").choices.size)
        assertEquals(ShippingRefusal.TOO_BIG, of("31x5x5").refused.single().reason)
    }

    @Test
    fun priceByWeightIsExact() {
        val freight = option("freight", tag("price-weight", "0.1", "USD", "kg"))
        assertEquals(listOf(usd("5.3")), quote(shipped("mug", by("freight"), tag("weight", "1", "kg")), catalog(freight), quantity = 3).cost())
        assertEquals(listOf(usd("5.05")), quote(shipped("mug", by("freight"), tag("weight", "500", "g")), catalog(freight)).cost())
        assertEquals(UnknownCharge.PACKAGE_UNKNOWN, quote(shipped("mug", by("freight")), catalog(freight)).unknown())
    }

    @Test
    fun priceByVolume() {
        val freight = option("freight", tag("price-volume", "100", "USD", "m3"))
        assertEquals(listOf(usd("5.6")), quote(shipped("mug", by("freight"), tag("dim", "30x20x10", "cm")), catalog(freight)).cost())
        assertEquals(UnknownCharge.PACKAGE_UNKNOWN, quote(shipped("poster", by("freight"), tag("dim", "30x20", "cm")), catalog(freight)).unknown(), "flat")
    }

    @Test
    fun whatCannotBeWorkedOutIsTheSellersToSet() {
        assertEquals(UnknownCharge.BY_DISTANCE, quote(shipped("mug", by("far")), catalog(option("far", tag("price-distance", "0.5", "USD", "km")))).unknown())
        assertEquals(UnknownCharge.NO_PRICE, quote(shipped("mug", by("ask")), catalog(option("ask", price = null))).unknown())
        assertEquals(UnknownCharge.UNREADABLE, quote(shipped("mug", by("post", "a lot")), catalog(option("post"))).unknown())
    }

    private val table =
        """{"currency":"USD","originCountry":"US","domestic":{"freeShippingThresholdMinor":5000,"rules":[{"country":"US","bands":[{"maxWeightGrams":500,"priceMinor":499},{"maxWeightGrams":2000,"priceMinor":899}]}]},"international":{"rules":[{"country":"CA","bands":[{"maxWeightGrams":2000,"priceMinor":1999}]}]}}"""

    @Test
    fun conduitsTable() {
        val option = option("conduit", tag("conduit_shipping_table", "1", table), price = null)

        fun of(
            grams: String,
            to: Destination = us,
            quantity: Long = 1,
        ) = quote(shipped("mug", by("conduit"), tag("weight", grams, "g")), catalog(option), to, quantity)
        assertEquals(listOf(usd("4.99")), of("500").cost())
        assertEquals(listOf(usd("8.99")), of("501").cost())
        assertEquals(listOf(usd("8.99")), of("250", quantity = 4).cost())
        assertTrue((of("100", quantity = 5).choices.single().charge as ShippingCharge.Known).isFree, "50 USD is free")
        assertEquals(listOf(usd("19.99")), of("500", Destination("CA")).cost())
        assertEquals(ShippingRefusal.TOO_HEAVY, of("2001").refused.single().reason)
        assertEquals(ShippingRefusal.COUNTRY, of("500", Destination("MX")).refused.single().reason)
        assertEquals(UnknownCharge.COUNTRY_UNKNOWN, of("500", Destination()).unknown())
        assertEquals(UnknownCharge.PACKAGE_UNKNOWN, quote(shipped("mug", by("conduit")), catalog(option)).unknown())
    }

    @Test
    fun severalProductsShareOneWay() {
        val lines = listOf(CartLine(shipped("mug", by("post", "1"), by("pickup"))), CartLine(shipped("cup", by("post", "2")), 2), CartLine(product("ebook", tag("type", "simple", "digital"))))
        val quote = ShippingQuote.of(lines, us, catalog(option("post"), option("pickup")))
        assertEquals(listOf(usd("10")), quote.cost())
        assertEquals(ShippingRefusal.NOT_FOR_EVERY_ITEM, quote.refused.single().reason)
        assertEquals(ShippingRefusal.NOT_FOUND, quote(shipped("mug", by("gone")), catalog()).refused.single().reason)
    }

    @Test
    fun cheapestFirstAndUnknownLast() {
        val options = catalog(option("ask", price = null), option("fast", price = tag("price", "12", "USD")), option("slow", price = tag("price", "9", "USD")))
        val quote = quote(shipped("mug", by("ask"), by("fast"), by("slow")), options)
        assertEquals(listOf("slow", "fast", "ask"), quote.choices.map { it.title })
    }
}
