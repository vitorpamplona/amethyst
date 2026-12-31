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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ShippingLimit
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.ClassifiedTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.ShippingTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.countryCodes
import com.vitorpamplona.amethyst.commons.nip99Classifieds.regionCodes
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.DurationTag
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.ShippingService
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag

enum class ShippingProblem {
    NO_TITLE,
    BAD_PRICE,
    BAD_CURRENCY,
    NO_COUNTRY,
    BAD_REGION,
    BAD_DURATION,
    BAD_WEIGHT_LIMIT,
    BAD_WEIGHT_RATE,
    NO_PICKUP_PLACE,
}

/** A shipping option as its seller types it. */
@Immutable
data class ShippingForm(
    val title: String = "",
    val description: String = "",
    val price: String = "",
    val currency: String = ClassifiedTemplates.SATS,
    val countries: List<String> = emptyList(),
    /** Null for a service this app doesn't know, which an edit leaves as it is. */
    val service: ShippingService? = ShippingService.STANDARD,
    val carrier: String = "",
    val durationMin: String = "",
    val durationMax: String = "",
    /** `H`, `D` or `W`. */
    val durationUnit: String = "D",
    /** ISO 3166-2 codes, separated by commas. */
    val regions: String = "",
    val minWeight: String = "",
    val maxWeight: String = "",
    val weightUnit: String = "kg",
    val pricePerWeight: String = "",
    val pickupPlace: String = "",
    /** The published price while no buyer's app can read it. */
    val priceToFix: String? = null,
    /** Conduit's own table of rates by country and weight: it stands in for the price, and an edit keeps it. */
    val hasRateTable: Boolean = false,
) {
    private val takesNoPrice get() = hasRateTable && price.isBlank()

    val isPickup get() = service == ShippingService.PICKUP

    fun regionList(): List<String> =
        regions
            .split(',', ' ', '\n')
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .distinct()

    fun problems(): Set<ShippingProblem> =
        buildSet {
            if (title.isBlank()) add(ShippingProblem.NO_TITLE)
            // Blank is refused, not free: a buyer would read a forgotten price as free shipping.
            if (!takesNoPrice && (PriceInput.problem(price, currency) != null || price == priceToFix)) add(ShippingProblem.BAD_PRICE)
            if (currency.isBlank() || !MarketCurrencies.isCode(MarketCurrencies.normalize(currency))) add(ShippingProblem.BAD_CURRENCY)
            if (countries.isEmpty() && !hasRateTable) add(ShippingProblem.NO_COUNTRY)
            if (regionList().any { !REGION.matches(it) }) add(ShippingProblem.BAD_REGION)
            if (isPickup && pickupPlace.isBlank()) add(ShippingProblem.NO_PICKUP_PLACE)
            val bounds = listOf(durationMin, durationMax).filter { it.isNotBlank() }.map { PriceInput.decimal(it)?.toDoubleOrNull() }
            if (bounds.any { it == null } || (bounds.size == 2 && bounds[0]!! > bounds[1]!!)) add(ShippingProblem.BAD_DURATION)
            val weights = listOf(minWeight, maxWeight).filter { it.isNotBlank() }.map { PriceInput.decimal(it)?.toDoubleOrNull() }
            if (weights.any { it == null } || (weights.size == 2 && weights[0]!! > weights[1]!!)) add(ShippingProblem.BAD_WEIGHT_LIMIT)
            if (pricePerWeight.isNotBlank() && PriceInput.problem(pricePerWeight, currency) != null) add(ShippingProblem.BAD_WEIGHT_RATE)
        }

    fun toDetails(): ShippingTemplates.Details {
        val money = MarketCurrencies.normalize(currency)
        val low = PriceInput.decimal(durationMin)
        val high = PriceInput.decimal(durationMax)
        return ShippingTemplates.Details(
            title = title,
            price = if (takesNoPrice) null else PriceTag(PriceInput.decimal(price) ?: price.trim(), money, null),
            countries = countries,
            service = service,
            description = description,
            carrier = carrier,
            duration = if (low == null && high == null) null else DurationTag(low ?: high!!, high ?: low!!, durationUnit),
            regions = regionList(),
            minWeight = PriceInput.decimal(minWeight)?.let { Measure(it, weightUnit) },
            maxWeight = PriceInput.decimal(maxWeight)?.let { Measure(it, weightUnit) },
            pricePerWeight = PriceInput.decimal(pricePerWeight)?.let { ShippingTemplates.WeightRate(it, money, weightUnit) },
            location = pickupPlace,
        )
    }

    companion object {
        private val REGION = Regex("^[A-Z]{2}-[A-Z0-9]{1,3}$")

        fun of(option: ShippingOptionEvent): ShippingForm {
            val duration = option.duration()
            val price = PublishedPrice.of(option.tags)
            val min = option.tags.measure(ShippingLimit.MIN_WEIGHT.tagName)
            val max = option.tags.measure(ShippingLimit.MAX_WEIGHT.tagName)
            val rate = option.tags.weightRate()
            return ShippingForm(
                title = option.title().orEmpty(),
                description = option.content,
                price = price.text,
                currency = price.currency,
                priceToFix = price.needsFix,
                hasRateTable = option.conduitShippingTable() != null,
                countries = option.countryCodes(),
                service = if (option.service() == null) ShippingService.STANDARD else option.serviceType(),
                carrier = option.carrier().orEmpty(),
                durationMin = duration?.min.orEmpty(),
                durationMax = duration?.max.orEmpty(),
                durationUnit =
                    duration
                        ?.unit
                        ?.trim()
                        ?.uppercase()
                        ?.takeIf { it in DURATION_UNITS } ?: "D",
                regions = option.regionCodes().joinToString(", "),
                minWeight = min?.value.orEmpty(),
                maxWeight = max?.value.orEmpty(),
                weightUnit = listOfNotNull(max?.unit, min?.unit, rate?.second).firstOrNull { it.isNotEmpty() } ?: "kg",
                pricePerWeight = rate?.first.orEmpty(),
                pickupPlace = option.location().orEmpty(),
            )
        }

        val DURATION_UNITS = listOf("H", "D", "W")

        /** The rate and its unit, which comes last with or without a currency before it. */
        private fun TagArray.weightRate(): Pair<String, String>? = firstOrNull { it.size > 2 && it[0] == ShippingLimit.PER_WEIGHT.tagName }?.let { it[1] to it.drop(2).last { slot -> slot.isNotBlank() || slot == it.last() } }
    }
}
