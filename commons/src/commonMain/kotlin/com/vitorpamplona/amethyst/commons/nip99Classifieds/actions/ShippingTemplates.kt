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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.actions

import com.vitorpamplona.amethyst.commons.nip99Classifieds.ShippingLimit
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.Measure
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.PublishedPrice
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShippingForm
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.toTag
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.builder
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHashTag
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.carrier
import com.vitorpamplona.quartz.nip99Classifieds.shipping.countries
import com.vitorpamplona.quartz.nip99Classifieds.shipping.duration
import com.vitorpamplona.quartz.nip99Classifieds.shipping.location
import com.vitorpamplona.quartz.nip99Classifieds.shipping.price
import com.vitorpamplona.quartz.nip99Classifieds.shipping.regions
import com.vitorpamplona.quartz.nip99Classifieds.shipping.service
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.CarrierTag
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.CountryTag
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.DurationTag
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.RegionTag
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.ShippingService
import com.vitorpamplona.quartz.nip99Classifieds.shipping.title
import com.vitorpamplona.quartz.nip99Classifieds.tags.LocationTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * Open Markets shipping options (kind 30406) as the shipping screen and `amy classified shipping`
 * build them. Pure: the callers sign and send.
 */
object ShippingTemplates {
    /** `["price-weight", <price>, <currency>, <unit>]`, on top of the base price. */
    data class WeightRate(
        val price: String,
        val currency: String,
        val unit: String,
    )

    data class Details(
        val title: String,
        /** Null for an option whose rates are elsewhere (Conduit's table): it is left without one. */
        val price: PriceTag?,
        /** ISO 3166-1 alpha-2. */
        val countries: List<String>,
        /** Null keeps an existing option's own, which this app may not know. */
        val service: ShippingService?,
        val description: String = "",
        val carrier: String? = null,
        val duration: DurationTag? = null,
        /** ISO 3166-2. */
        val regions: List<String> = emptyList(),
        val minWeight: Measure? = null,
        val maxWeight: Measure? = null,
        val pricePerWeight: WeightRate? = null,
        /** Where a pickup happens. */
        val location: String? = null,
    )

    fun create(
        details: Details,
        dTag: String = ClassifiedTemplates.newId(),
        now: Long = TimeUtils.now(),
    ): EventTemplate<ShippingOptionEvent> =
        ShippingOptionEvent.build(
            title = details.title.trim(),
            price = requireNotNull(details.price) { "a new shipping option needs a price" },
            countries = details.countries,
            service = details.service ?: ShippingService.STANDARD,
            description = details.description.trim(),
            dTag = dTag,
            createdAt = now,
        ) { optional(details) }

    /**
     * [option] with what the seller changed: the facts of [details] that aren't those of [before],
     * the form as it was filled. Every other tag stays as it is written, whoever wrote it.
     */
    fun edit(
        option: ShippingOptionEvent,
        details: Details,
        now: Long = TimeUtils.now(),
        before: Details = ShippingForm.of(option).toDetails(),
    ): EventTemplate<ShippingOptionEvent> {
        fun changed(read: Details.() -> Any?) = details.read() != before.read()
        val tags =
            option.tags.builder<ShippingOptionEvent> {
                if (changed { title.trim() }) title(details.title.trim())
                // A price no buyer's app reads is written again, whatever it says now.
                details.price?.takeIf { changed { price } || PublishedPrice.of(option.tags).isUnreadable }?.let { price(it) }
                if (changed { countries }) {
                    if (details.countries.isEmpty()) {
                        remove(CountryTag.TAG_NAME)
                    } else {
                        countries(details.countries)
                    }
                }
                details.service?.takeIf { changed { service } }?.let { service(it) }
                // The place's geohash belongs to the place: a new one makes it wrong.
                if (changed { location?.trim().orEmpty() }) remove(GeoHashTag.TAG_NAME)
                optional(details) { read -> changed(read) }
            }
        return EventTemplate(TimeUtils.nextCreatedAt(option.createdAt, now), ShippingOptionEvent.KIND, tags, if (changed { description }) details.description.trim() else option.content)
    }

    private fun TagArrayBuilder<ShippingOptionEvent>.optional(
        details: Details,
        changed: (Details.() -> Any?) -> Boolean = { true },
    ) {
        if (changed { carrier?.trim().orEmpty() }) {
            details.carrier
                ?.trim()
                ?.ifEmpty { null }
                ?.let { carrier(it) } ?: remove(CarrierTag.TAG_NAME)
        }
        if (changed { duration }) details.duration?.let { duration(it) } ?: remove(DurationTag.TAG_NAME)
        if (changed { regions }) {
            if (details.regions.isEmpty()) {
                remove(RegionTag.TAG_NAME)
            } else {
                regions(details.regions)
            }
        }
        if (changed { location?.trim().orEmpty() }) {
            details.location
                ?.trim()
                ?.ifEmpty { null }
                ?.let { location(it) } ?: remove(LocationTag.TAG_NAME)
        }
        if (changed { minWeight }) limit(ShippingLimit.MIN_WEIGHT, details.minWeight)
        if (changed { maxWeight }) limit(ShippingLimit.MAX_WEIGHT, details.maxWeight)
        if (changed { pricePerWeight }) {
            val rate = details.pricePerWeight
            // Some options name no currency for theirs; one this app writes always does.
            if (rate != null) require(rate.currency.isNotBlank()) { "a rate by weight needs a currency" }
            if (rate == null) remove(ShippingLimit.PER_WEIGHT.tagName) else addUnique(arrayOf(ShippingLimit.PER_WEIGHT.tagName, rate.price, rate.currency, rate.unit))
        }
    }

    private fun TagArrayBuilder<ShippingOptionEvent>.limit(
        limit: ShippingLimit,
        value: Measure?,
    ) {
        if (value == null) remove(limit.tagName) else addUnique(value.toTag(limit.tagName))
    }
}
