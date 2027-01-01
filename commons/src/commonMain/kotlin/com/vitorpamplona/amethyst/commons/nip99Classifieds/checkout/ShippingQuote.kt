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
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.ConduitShippingTable
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.UnitPriceBasis
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.UnitPriceTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.PackageSizeTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.WeightTag
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.compareToValue
import com.vitorpamplona.quartz.utils.parseBigDecimalOrNull
import com.vitorpamplona.quartz.utils.toDoubleValue
import kotlin.math.ceil

/** One product of an order and how many of it. The product is the variation, never its `variable` parent. */
@Immutable
data class CartLine(
    val product: ClassifiedsEvent,
    val quantity: Long = 1,
)

/** Whether a product has to be sent somewhere. */
enum class DeliveryNeed {
    NONE,
    SHIPPED,

    /** The listing doesn't say. An address is offered, not asked for, and the seller sets the shipping. */
    UNSTATED,
}

/**
 * The spec reads a listing without a format as digital, but shops that ship leave it out: one with
 * a weight, a size or a way to ship it goes in a box.
 */
fun ClassifiedsEvent.deliveryNeed(): DeliveryNeed {
    val type = productType()
    return when {
        type?.isDigital() == true -> DeliveryNeed.NONE
        type?.isPhysical() == true -> DeliveryNeed.SHIPPED
        shippingOptions().isNotEmpty() || weight() != null || packageSize() != null -> DeliveryNeed.SHIPPED
        else -> DeliveryNeed.UNSTATED
    }
}

/** Where it goes: [country] as ISO 3166-1 alpha-2, [region] as the buyer wrote it ("FL", "US-FL", "Florida"). */
@Immutable
data class Destination(
    val country: String? = null,
    val region: String? = null,
)

sealed interface ShippingCharge {
    /** What the seller published, one amount per currency; the empty list and zeros are free. */
    data class Known(
        val amounts: List<MarketMoney>,
    ) : ShippingCharge {
        val isFree: Boolean get() = amounts.all { it.isZero }
    }

    /** It can't be worked out from here: the seller's payment request will say. */
    data class SetBySeller(
        val reason: UnknownCharge,
    ) : ShippingCharge
}

enum class UnknownCharge {
    NO_PRICE,

    /** It charges by distance, which only the seller can measure. */
    BY_DISTANCE,

    /** It charges by weight or volume, and a product doesn't say its own. */
    PACKAGE_UNKNOWN,

    /** An extra cost or a unit that can't be read. */
    UNREADABLE,

    /** It charges by country, and the buyer has not said theirs. */
    COUNTRY_UNKNOWN,
}

/** What the option limits and the listing or the buyer left out. The seller decides. */
enum class UncheckedLimit {
    COUNTRY,
    REGION,
    WEIGHT,
    SIZE,
}

@Immutable
data class ShippingChoice(
    val option: ShippingOptionEvent,
    val charge: ShippingCharge,
    val unchecked: Set<UncheckedLimit>,
) {
    val address: Address get() = option.address()
    val title: String? get() = option.title()

    /** Picked up by the buyer: no address needed. */
    val isPickup: Boolean get() = option.isPickup()
}

enum class ShippingRefusal {
    COUNTRY,
    REGION,
    TOO_HEAVY,
    TOO_LIGHT,
    TOO_BIG,
    TOO_SMALL,

    /** Another product of the order can't go this way. */
    NOT_FOR_EVERY_ITEM,

    /** The option, or the collection that names the options, hasn't loaded: what it costs is not known here. */
    NOT_FOUND,
}

@Immutable
data class RefusedShipping(
    val address: Address,
    val option: ShippingOptionEvent?,
    val reason: ShippingRefusal,
)

/** The shipping events a cart points at, by [Address.normalized] address. */
@Immutable
class ShippingCatalog(
    val options: Map<Address, ShippingOptionEvent> = emptyMap(),
    val collections: Map<Address, ProductCollectionEvent> = emptyMap(),
) {
    /** Everything [product] names, itself or through a collection, is here. */
    fun hasAllOf(product: ClassifiedsEvent): Boolean =
        product.shippingOptions().all { reference ->
            val address = reference.address.normalized()
            when (address.kind) {
                ShippingOptionEvent.KIND -> address in options
                ProductCollectionEvent.KIND -> collections[address]?.shippingOptions()?.all { it.address.kind != ShippingOptionEvent.KIND || it.address.normalized() in options } == true
                else -> true
            }
        }
}

/**
 * The ways one seller can send [CartLine]s to a [Destination], worked out from what they published.
 * It is an estimate: the seller has the last word in the payment request.
 */
@Immutable
data class ShippingQuote(
    val need: DeliveryNeed,
    /** Known prices first, cheapest first when they are in one currency. */
    val choices: List<ShippingChoice>,
    val refused: List<RefusedShipping>,
) {
    /** Some way to send it hasn't loaded, so [choices] may not be all there are. */
    val isIncomplete: Boolean get() = refused.any { it.reason == ShippingRefusal.NOT_FOUND }

    /** The only way there is, which needs no choosing. */
    val onlyChoice: ShippingChoice? get() = if (isIncomplete) null else choices.singleOrNull()

    fun choice(address: Address?): ShippingChoice? = address?.let { wanted -> choices.firstOrNull { it.address.normalized() == wanted.normalized() } }

    companion object {
        val NONE = ShippingQuote(DeliveryNeed.NONE, emptyList(), emptyList())

        fun of(
            lines: List<CartLine>,
            destination: Destination,
            catalog: ShippingCatalog,
        ): ShippingQuote {
            val needs = lines.map { it.product.deliveryNeed() }
            val shipped = lines.filterIndexed { i, _ -> needs[i] == DeliveryNeed.SHIPPED }
            if (shipped.isEmpty()) {
                return if (DeliveryNeed.UNSTATED in needs) ShippingQuote(DeliveryNeed.UNSTATED, emptyList(), emptyList()) else NONE
            }

            val waysPerLine = shipped.map { waysOf(it, catalog) }
            val everyWay = waysPerLine.flatMapTo(LinkedHashSet()) { it.keys }
            val parcel = Parcel(shipped)
            val choices = ArrayList<ShippingChoice>()
            val refused = ArrayList<RefusedShipping>()

            everyWay.forEach { address ->
                val option = catalog.options[address]
                val refusal =
                    when {
                        option == null -> ShippingRefusal.NOT_FOUND
                        waysPerLine.any { address !in it } -> ShippingRefusal.NOT_FOR_EVERY_ITEM
                        else -> null
                    }
                if (option == null || refusal != null) {
                    refused.add(RefusedShipping(address, option, refusal ?: ShippingRefusal.NOT_FOUND))
                    return@forEach
                }
                val unchecked = LinkedHashSet<UncheckedLimit>()
                val limit = refusalOf(option, destination, parcel, unchecked)
                if (limit != null) {
                    refused.add(RefusedShipping(address, option, limit))
                } else {
                    choices.add(ShippingChoice(option, charge(option, destination, parcel, shipped.mapIndexed { i, line -> line to waysPerLine[i].getValue(address) }), unchecked))
                }
            }
            // What a collection offers is unknown until it loads: without this it would look like nothing.
            shipped
                .flatMap { it.product.shippingOptions() }
                .map { it.address.normalized() }
                .distinct()
                .filter { it.kind == ProductCollectionEvent.KIND && it !in catalog.collections }
                .forEach { refused.add(RefusedShipping(it, null, ShippingRefusal.NOT_FOUND)) }
            return ShippingQuote(DeliveryNeed.SHIPPED, choices.sortedWith(CHEAPEST_FIRST), refused)
        }

        /** What one product adds to an option's cost, as written. */
        private class Extra(
            val text: String?,
        )

        /**
         * The options a product points at, itself or through a collection it names in a
         * `shipping_option`. A collection that only lists the product gives it nothing, and what the
         * product says about an option itself comes before what a collection says.
         */
        private fun waysOf(
            line: CartLine,
            catalog: ShippingCatalog,
        ): Map<Address, List<Extra>> {
            val ways = LinkedHashMap<Address, List<Extra>>()
            val references = line.product.shippingOptions()
            references.forEach { reference ->
                if (reference.address.kind != ShippingOptionEvent.KIND) return@forEach
                val option = reference.address.normalized()
                if (option !in ways) ways[option] = listOf(Extra(reference.extraCost))
            }
            references.forEach { reference ->
                if (reference.address.kind != ProductCollectionEvent.KIND) return@forEach
                catalog.collections[reference.address.normalized()]?.shippingOptions()?.forEach { shared ->
                    val option = shared.address.normalized()
                    if (option.kind == ShippingOptionEvent.KIND && option !in ways) ways[option] = listOf(Extra(reference.extraCost), Extra(shared.extraCost))
                }
            }
            return ways
        }

        private fun refusalOf(
            option: ShippingOptionEvent,
            destination: Destination,
            parcel: Parcel,
            unchecked: MutableSet<UncheckedLimit>,
        ): ShippingRefusal? {
            if (!option.isPickup()) placeRefusal(option, destination, unchecked)?.let { return it }

            val grams = parcel.grams
            val lightest = option.minWeight()
            val heaviest = option.maxWeight()
            if (lightest != null || heaviest != null) {
                val min = lightest?.inGrams()
                val max = heaviest?.inGrams()
                if (grams == null || (lightest != null && min == null) || (heaviest != null && max == null)) unchecked.add(UncheckedLimit.WEIGHT)
                if (grams != null && max != null && grams > max * TOLERANCE) return ShippingRefusal.TOO_HEAVY
                if (grams != null && min != null && grams * TOLERANCE < min) return ShippingRefusal.TOO_LIGHT
            }

            // Past the last band of its table the seller ships no such weight.
            val table = option.conduitShippingTable()
            val country = destination.country?.trim()?.ifEmpty { null }
            if (table != null && option.price() == null && grams != null && country != null && table.priceMinor(country, tableGrams(grams)) == null) return ShippingRefusal.TOO_HEAVY

            val smallest = option.minSize()
            val largest = option.maxSize()
            if (smallest != null || largest != null) {
                val min = smallest?.sidesInCentimeters()?.sorted()
                val max = largest?.sidesInCentimeters()?.sorted()
                if (parcel.sizes.any { it == null } || (smallest != null && min == null) || (largest != null && max == null)) unchecked.add(UncheckedLimit.SIZE)
                parcel.sizes.filterNotNull().forEach { size ->
                    if (max != null && !size.fitsIn(max)) return ShippingRefusal.TOO_BIG
                    // Several things make a bigger box, so only one alone can be too small.
                    if (min != null && parcel.isOneThing && !min.fitsIn(size)) return ShippingRefusal.TOO_SMALL
                }
            }
            return null
        }

        private fun placeRefusal(
            option: ShippingOptionEvent,
            destination: Destination,
            unchecked: MutableSet<UncheckedLimit>,
        ): ShippingRefusal? {
            val country =
                destination.country
                    ?.trim()
                    ?.uppercase()
                    ?.ifEmpty { null }
            val named = option.countries().map { it.trim() }.filter { it.isNotEmpty() }
            val table = option.conduitShippingTable()?.countries().orEmpty()
            if (country == null) {
                if (named.isNotEmpty() || table.isNotEmpty()) unchecked.add(UncheckedLimit.COUNTRY)
                return null
            }
            if (named.isNotEmpty() && named.none { it.equals(country, ignoreCase = true) }) {
                // "United Kingdom" where a code belongs: it can't be compared, so the seller has to.
                if (named.none { it.length > 3 }) return ShippingRefusal.COUNTRY
                unchecked.add(UncheckedLimit.COUNTRY)
            }
            if (table.isNotEmpty() && country !in table) return ShippingRefusal.COUNTRY

            // Regions limit only the country they are in: US-FL says nothing about Canada.
            val regions = option.regions().map { it.trim().uppercase() }.filter { it.startsWith("$country-") }
            if (regions.isEmpty()) return null
            val written =
                destination.region
                    ?.trim()
                    ?.uppercase()
                    ?.ifEmpty { null }
            val code = written?.removePrefix("$country-")
            if (code == null || code.length > 3) {
                unchecked.add(UncheckedLimit.REGION)
                return null
            }
            return if ("$country-$code" in regions) null else ShippingRefusal.REGION
        }

        private fun charge(
            option: ShippingOptionEvent,
            destination: Destination,
            parcel: Parcel,
            lines: List<Pair<CartLine, List<Extra>>>,
        ): ShippingCharge {
            val amounts = ArrayList<MarketMoney>()

            val base = MarketMoney.of(option.price())
            val table = option.conduitShippingTable()
            when {
                base != null -> amounts.add(base)
                option.price() == null && table != null -> amounts.add(tableCharge(table, destination, parcel, lines.map { it.first }) { return ShippingCharge.SetBySeller(it) })
                else -> return ShippingCharge.SetBySeller(UnknownCharge.NO_PRICE)
            }

            option.unitPrices().forEach { unit ->
                if (parseBigDecimalOrNull(unit.amount)?.signum() == 0) return@forEach
                if (unit.basis == UnitPriceBasis.DISTANCE) return ShippingCharge.SetBySeller(UnknownCharge.BY_DISTANCE)
                val measure = parcel.measure(unit) { return ShippingCharge.SetBySeller(it) }
                val money = MarketMoney.of(unit.amount, unit.currency) ?: return ShippingCharge.SetBySeller(UnknownCharge.UNREADABLE)
                amounts.add(money * measure)
            }

            lines.forEach { (line, extras) ->
                extras.forEach { extra ->
                    if (extra.text.isNullOrBlank()) return@forEach
                    // The extra is in the product's own currency.
                    val money = MarketMoney.of(extra.text, line.product.price()?.currency) ?: return ShippingCharge.SetBySeller(UnknownCharge.UNREADABLE)
                    if (!money.isZero) amounts.add(money * line.quantity)
                }
            }
            return ShippingCharge.Known(amounts.totals())
        }

        private inline fun tableCharge(
            table: ConduitShippingTable,
            destination: Destination,
            parcel: Parcel,
            lines: List<CartLine>,
            unknown: (UnknownCharge) -> Nothing,
        ): MarketMoney {
            val country = destination.country?.trim()?.ifEmpty { null } ?: unknown(UnknownCharge.COUNTRY_UNKNOWN)
            val grams = parcel.grams ?: unknown(UnknownCharge.PACKAGE_UNKNOWN)
            val price = table.priceMinor(country, tableGrams(grams), subtotalMinor(lines, table.currency)) ?: unknown(UnknownCharge.NO_PRICE)
            return MarketMoney.ofMinor(price, table.currency) ?: unknown(UnknownCharge.UNREADABLE)
        }

        /** Bands are in whole grams: a fraction over is the next one, conversion noise is not. */
        private fun tableGrams(grams: Double): Long = ceil(grams / TOLERANCE).toLong()

        /** The products' total in the table's own currency, for its free-shipping threshold; null when any is in another. */
        private fun subtotalMinor(
            lines: List<CartLine>,
            currency: String,
        ): Long? {
            val one = MarketMoney.ofMinor(1, currency) ?: return null
            val total =
                lines
                    .map { (MarketMoney.of(it.product.price()) ?: return null) * it.quantity }
                    .totals()
                    .singleOrNull()
                    ?.takeIf { it.currency == one.currency } ?: return null
            val minor = total.amount.toDoubleValue() / one.amount.toDoubleValue()
            // Down, so a cent short of the threshold is not free.
            return if (minor > Long.MAX_VALUE / 2) null else (minor + 1e-6).toLong()
        }

        /** Known charges in one currency by amount, then the other known ones, then what the seller sets. */
        private val CHEAPEST_FIRST =
            Comparator<ShippingChoice> { a, b ->
                val first = (a.charge as? ShippingCharge.Known)?.amounts
                val second = (b.charge as? ShippingCharge.Known)?.amounts
                when {
                    first == null || second == null -> compareValues(first == null, second == null)
                    first.size == 1 && second.size == 1 && first[0].currency == second[0].currency -> first[0].amount.compareToValue(second[0].amount)
                    else -> compareValues(first.sortKey(), second.sortKey())
                }
            }

        private fun List<MarketMoney>.sortKey(): String = joinToString(",") { it.currency }

        // Units are converted through doubles: 2 lb of a 2 lb limit must not be too heavy.
        private const val TOLERANCE = 1.000000001
    }
}

/** What the products weigh and measure together, as far as their listings say. */
private class Parcel(
    private val lines: List<CartLine>,
) {
    val isOneThing = lines.singleOrNull()?.quantity == 1L

    /** The whole weight; null when any product leaves its own out. */
    val grams: Double? = sum { line -> line.product.weight()?.inGrams() }

    /** Each product's own sides in centimeters, sorted. */
    val sizes: List<List<Double>?> =
        lines.map { line ->
            line.product
                .packageSize()
                ?.sidesInCentimeters()
                ?.sorted()
        }

    private inline fun sum(of: (CartLine) -> Double?): Double? {
        var total = 0.0
        lines.forEach { line -> total += (of(line) ?: return null) * line.quantity }
        return total
    }

    /** How many of [unit] the parcel is: exact when every product is measured in that same unit. */
    inline fun measure(
        unit: UnitPriceTag,
        unknown: (UnknownCharge) -> Nothing,
    ): BigDecimal {
        val measured = if (unit.basis == UnitPriceBasis.WEIGHT) weightIn(unit.unit) else volumeIn(unit.unit)
        return measured ?: unknown(if (isUnitKnown(unit)) UnknownCharge.PACKAGE_UNKNOWN else UnknownCharge.UNREADABLE)
    }

    fun isUnitKnown(unit: UnitPriceTag): Boolean = if (unit.basis == UnitPriceBasis.WEIGHT) WeightTag("1", unit.unit).inGrams() != null else cubicCentimetersIn(unit.unit) != null

    fun weightIn(unit: String): BigDecimal? {
        val weights = lines.map { (it.product.weight() ?: return null) to it.quantity }
        if (weights.all { (weight, _) -> weight.unit.equals(unit.trim(), ignoreCase = true) }) {
            return weights.fold(BigDecimal(0)) { total, (weight, quantity) -> total.add((parseBigDecimalOrNull(weight.value) ?: return null).multiply(BigDecimal(quantity))) }
        }
        val perUnit = WeightTag("1", unit).inGrams() ?: return null
        return rounded((grams ?: return null) / perUnit)
    }

    fun volumeIn(unit: String): BigDecimal? {
        val perUnit = cubicCentimetersIn(unit) ?: return null
        val volume =
            sum { line ->
                // Two sides are something flat: a volume needs the third.
                line.product
                    .packageSize()
                    ?.sidesInCentimeters()
                    ?.takeIf { it.size == 3 }
                    ?.reduce { a, b -> a * b }
            } ?: return null
        return rounded(volume / perUnit)
    }

    // Nine decimals: past the noise of the conversion, below what any price can tell.
    private fun rounded(value: Double): BigDecimal? {
        if (!value.isFinite() || value > 1e9) return null
        val billionths = (value * 1e9 + 0.5).toLong()
        return BigDecimal(billionths).multiply(BigDecimal("0.000000001"))
    }

    /** "m3", "m³", "cm^3", "l"…; a bare length is that length cubed, which is what sellers mean by it. */
    private fun cubicCentimetersIn(unit: String): Double? {
        val text = unit.trim().lowercase()
        when (text) {
            "l", "liter", "litre" -> return 1_000.0
            "ml", "cc" -> return 1.0
        }
        val length =
            text
                .removePrefix("cubic ")
                .removeSuffix("\u00B3")
                .removeSuffix("^3")
                .removeSuffix("3")
        val side = PackageSizeTag("1x1x1", length).sidesInCentimeters()?.firstOrNull() ?: return null
        return side * side * side
    }
}

/** Both sorted: turned the best way, does every side fit? A flat thing is compared by the sides it has. */
private fun List<Double>.fitsIn(box: List<Double>): Boolean {
    val mine = asReversed()
    val theirs = box.asReversed()
    return mine.indices.all { i -> i >= theirs.size || mine[i] <= theirs[i] * 1.000000001 }
}
