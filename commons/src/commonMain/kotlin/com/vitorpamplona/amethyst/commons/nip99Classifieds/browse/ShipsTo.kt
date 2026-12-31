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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.browse

import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.CartLine
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.DeliveryNeed
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.Destination
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingQuote
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingRefusal
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.UncheckedLimit
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent

/** Whether a listing reaches a country, as far as its seller published. */
enum class ShippingAnswer {
    YES,
    NO,

    /** The seller didn't say, or what they said was not found: the shopper has to ask. */
    ASK,
}

/** A file or a service reaches everywhere; pickup doesn't count as shipping to anybody. */
fun ClassifiedsEvent.shippingAnswer(
    country: String,
    catalog: ShippingCatalog,
): ShippingAnswer {
    val quote = ShippingQuote.of(listOf(CartLine(this, 1)), Destination(country), catalog)
    if (quote.need == DeliveryNeed.NONE || (quote.need == DeliveryNeed.UNSTATED && listingKind() == ListingKind.DIGITAL)) return ShippingAnswer.YES
    if (quote.need == DeliveryNeed.UNSTATED) return ShippingAnswer.ASK

    val shipped = quote.choices.filterNot { it.isPickup }
    return when {
        shipped.any { UncheckedLimit.COUNTRY !in it.unchecked } -> ShippingAnswer.YES
        shipped.isNotEmpty() -> ShippingAnswer.ASK
        quote.choices.isNotEmpty() -> ShippingAnswer.NO
        quote.refused.isEmpty() || quote.refused.any { it.reason == ShippingRefusal.NOT_FOUND } -> ShippingAnswer.ASK
        else -> ShippingAnswer.NO
    }
}
