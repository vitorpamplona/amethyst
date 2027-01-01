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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.nip99Classifieds.countryCodes
import com.vitorpamplona.amethyst.commons.nip99Classifieds.locationText
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent

/** "Ships to…, from…" over every option of a listing. */
@Immutable
data class ShippingSummary(
    /** ISO 3166-1 alpha-2, the destinations the options name. Empty when an option names none: it may go anywhere. */
    val countries: List<String>,
    val from: String?,
    /** It can be picked up. */
    val hasPickup: Boolean,
    /** Nothing is sent: it is picked up or not at all. */
    val isPickupOnly: Boolean,
) {
    companion object {
        /** Null when no option of [listing] is known. */
        fun of(
            listing: ClassifiedsEvent,
            options: Collection<ShippingOptionEvent>,
        ): ShippingSummary? {
            if (options.isEmpty() || listing.deliveryNeed() == DeliveryNeed.NONE) return null
            val (pickups, sent) = options.partition { it.isPickup() }
            val countries = sent.map { it.countryCodes() }
            return ShippingSummary(
                countries = if (countries.any { it.isEmpty() }) emptyList() else countries.flatten().distinct(),
                from = options.firstNotNullOfOrNull { it.location()?.trim()?.ifEmpty { null } } ?: listing.locationText(),
                hasPickup = pickups.isNotEmpty(),
                isPickupOnly = sent.isEmpty(),
            )
        }
    }
}
