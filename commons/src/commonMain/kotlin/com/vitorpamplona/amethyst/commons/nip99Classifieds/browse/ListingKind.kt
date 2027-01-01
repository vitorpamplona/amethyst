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

import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.DeliveryNeed
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.deliveryNeed
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent

/** What a shopper gets: a thing that has to reach them, or something that needs no parcel. */
enum class ListingKind {
    /** Goods, and every listing that doesn't say: most classifieds are things and name no type. */
    PHYSICAL,

    /** Files, subscriptions, API calls, work by the hour. */
    DIGITAL,
}

private val DIGITAL_TOPICS =
    setOf("digital", "digital-goods", "digital-services", "service", "services", "api", "software", "saas", "ebook", "download", "vpn", "hosting", "domains", "consulting", "jobs", "l402", "x402")

/** Prices by these units are charged for use, not for a thing. */
private val SERVICE_UNITS = setOf("request", "requests", "req", "call", "calls", "query", "token", "tokens", "minute", "min", "hour", "h", "hr", "session", "job", "message", "image", "gb", "mb", "kb", "byte")

/** The type and shipping the seller wrote come first; then the unit of the price and the topics. */
fun ClassifiedsEvent.listingKind(): ListingKind =
    when (deliveryNeed()) {
        DeliveryNeed.NONE -> ListingKind.DIGITAL
        DeliveryNeed.SHIPPED -> ListingKind.PHYSICAL
        DeliveryNeed.UNSTATED -> if (isChargedByUse() || topics().any { it in DIGITAL_TOPICS }) ListingKind.DIGITAL else ListingKind.PHYSICAL
    }

private fun ClassifiedsEvent.isChargedByUse(): Boolean {
    val unit =
        price()
            ?.frequency
            ?.trim()
            ?.lowercase()
            ?.removePrefix("per ")
            ?.removePrefix("/")
            ?.trim() ?: return false
    return unit in SERVICE_UNITS || unit.substringAfterLast(' ') in SERVICE_UNITS
}

/** The `t` tags, trimmed and in lower case. */
internal fun ClassifiedsEvent.topics(): List<String> = tags.mapNotNull { tag -> if (tag.size > 1 && tag[0] == "t") tag[1].trim().lowercase().ifEmpty { null } else null }
