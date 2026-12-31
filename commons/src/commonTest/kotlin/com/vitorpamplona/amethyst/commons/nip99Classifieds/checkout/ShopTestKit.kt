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

import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent

/** One seller's events, written the way they are on the wire. */
object ShopTestKit {
    const val SELLER = "2e9130621de48a1b544a2c2b2b4a2e5b9f08afe473f773a1594ead071df2bffa"

    fun tag(vararg values: String) = arrayOf(*values)

    fun product(
        d: String,
        vararg tags: Array<String>,
        price: Array<String>? = tag("price", "10", "USD"),
        seller: String = SELLER,
    ) = ClassifiedsEvent("0".repeat(64), seller, 1, listOfNotNull(tag("d", d), tag("title", d), tag("image", "https://example.com/a.jpg"), price, *tags).toTypedArray(), "", "")

    fun shipped(
        d: String,
        vararg tags: Array<String>,
        price: Array<String>? = tag("price", "10", "USD"),
    ) = product(d, tag("type", "simple", "physical"), *tags, price = price)

    fun by(
        d: String,
        extra: String? = null,
        kind: Int = ShippingOptionEvent.KIND,
    ) = listOfNotNull("shipping_option", "$kind:$SELLER:$d", extra).toTypedArray()

    fun option(
        d: String,
        vararg tags: Array<String>,
        price: Array<String>? = tag("price", "5", "USD"),
    ) = ShippingOptionEvent("0".repeat(64), SELLER, 1, listOfNotNull(tag("d", d), tag("title", d), price, *tags).toTypedArray(), "", "")

    fun collection(
        d: String,
        vararg tags: Array<String>,
    ) = ProductCollectionEvent("0".repeat(64), SELLER, 1, arrayOf(tag("d", d), tag("title", d), *tags), "", "")

    fun catalog(
        vararg options: ShippingOptionEvent,
        collections: List<ProductCollectionEvent> = emptyList(),
    ) = ShippingCatalog(options.associateBy { it.address() }, collections.associateBy { it.address() })

    fun usd(amount: String) = MarketMoney.of(amount, "USD")!!
}
