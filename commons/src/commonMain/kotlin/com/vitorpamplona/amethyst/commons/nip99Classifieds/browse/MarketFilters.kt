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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketCategory
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.MarketMoney
import com.vitorpamplona.amethyst.commons.nip99Classifieds.isInCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.knownCondition
import com.vitorpamplona.amethyst.commons.nip99Classifieds.locationText
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.ConditionTag
import com.vitorpamplona.quartz.utils.compareToValue

enum class MarketSort {
    /** With a photo first, then sellers the reader trusts, then the newest. */
    RECOMMENDED,
    NEWEST,

    /** Within one currency only: [MarketFilters.price] names it. */
    CHEAPEST,
    PRICIEST,
}

enum class ItemCondition { NEW, USED }

/**
 * Prices in one currency. Bitcoin's units are one currency, compared in sats; nothing else is
 * ever converted, so a listing in another currency is outside the range, not inside or cheaper.
 */
@Immutable
data class PriceRange(
    /** As [MarketMoney.normalizeCurrency] spells it, and SATS for every unit of bitcoin. */
    val currency: String,
    val min: MarketMoney? = null,
    val max: MarketMoney? = null,
) {
    val isOpen get() = min == null && max == null

    fun contains(price: MarketMoney): Boolean {
        if (price.currency != currency) return false
        if (min != null && price.amount.compareToValue(min.amount) < 0) return false
        return max == null || price.amount.compareToValue(max.amount) <= 0
    }

    companion object {
        /** A range from what was typed. An amount that is not a number is no limit; an upside-down range is turned round. */
        fun of(
            currency: String,
            min: String,
            max: String,
        ): PriceRange? {
            val code = marketCurrencyOf(currency) ?: return null
            val low = min.ifBlank { null }?.let { MarketMoney.of(it, currency)?.comparable() }
            val high = max.ifBlank { null }?.let { MarketMoney.of(it, currency)?.comparable() }
            val isUpsideDown = low != null && high != null && low.amount.compareToValue(high.amount) > 0
            return if (isUpsideDown) PriceRange(code, high, low) else PriceRange(code, low, high)
        }
    }
}

/** What a shopper narrowed the marketplace to, beside the top bar's own list. */
@Immutable
data class MarketFilters(
    val query: String = "",
    val categories: Set<MarketCategory> = emptySet(),
    val price: PriceRange? = null,
    val kind: ListingKind? = null,
    val condition: ItemCondition? = null,
    /** ISO 3166-1 alpha-2. */
    val shipsTo: String? = null,
    /** With [shipsTo], also list what doesn't say where it ships: the shopper has to ask. */
    val includeUnknownShipping: Boolean = false,
    val showSold: Boolean = false,
    val sort: MarketSort = MarketSort.RECOMMENDED,
) {
    /** The sort only orders, so it is not counted. */
    val activeCount: Int
        get() =
            categories.size + (if (query.isNotBlank()) 1 else 0) + (if (price != null) 1 else 0) + (if (kind != null) 1 else 0) +
                (if (condition != null) 1 else 0) + (if (shipsTo != null) 1 else 0) + (if (showSold) 1 else 0)

    val isActive: Boolean get() = activeCount > 0

    val isPriceSort: Boolean get() = sort == MarketSort.CHEAPEST || sort == MarketSort.PRICIEST

    /** Everything off but the order, which goes back too when it needs the currency that is gone. */
    fun cleared() = MarketFilters(sort = if (isPriceSort) MarketSort.RECOMMENDED else sort)

    fun toggled(category: MarketCategory) = copy(categories = if (category in categories) categories - category else categories + category)

    fun withPrice(range: PriceRange?) = copy(price = range, sort = if (range == null && isPriceSort) MarketSort.RECOMMENDED else sort)

    /** Prices are only ordered in one currency, so ordering by price also asks for [currency]. */
    fun sortedBy(
        sort: MarketSort,
        currency: String?,
    ): MarketFilters {
        val next = copy(sort = sort)
        if (!next.isPriceSort || price != null) return next
        val code = marketCurrencyOf(currency) ?: return copy(sort = MarketSort.RECOMMENDED)
        return next.copy(price = PriceRange(code))
    }

    /** Every filter but shipping, which needs more than the listing: see [shippingAnswer]. */
    fun matches(listing: ClassifiedsEvent): Boolean =
        (showSold || listing.isInCatalog()) &&
            (categories.isEmpty() || listing.marketCategories().any { it in categories }) &&
            (kind == null || listing.listingKind() == kind) &&
            (condition == null || listing.itemCondition() == condition) &&
            (price == null || listing.comparablePrice()?.let(price::contains) == true) &&
            (query.isBlank() || listing.says(query))
}

/** The one spelling of [currency] prices are grouped under: bitcoin in any unit is SATS. */
fun marketCurrencyOf(currency: String?): String? =
    when (val code = MarketMoney.normalizeCurrency(currency)) {
        MarketMoney.BTC, MarketMoney.MSAT -> MarketMoney.SATS
        else -> code
    }

private fun MarketMoney.comparable(): MarketMoney? = if (isBitcoin && currency != MarketMoney.SATS) toSats()?.let(MarketMoney::sats) else this

/** What it costs, in the one unit of its currency; null for a price that can't be read. */
fun ClassifiedsEvent.comparablePrice(): MarketMoney? = MarketMoney.of(price())?.comparable()

fun ClassifiedsEvent.marketCategories(): Set<MarketCategory> = topics().mapNotNullTo(LinkedHashSet(), MarketCategory::of)

/** New or used; null when the seller didn't say it in NIP-99's words. */
fun ClassifiedsEvent.itemCondition(): ItemCondition? =
    when (knownCondition()) {
        null -> if (condition()?.trim().equals("used", ignoreCase = true)) ItemCondition.USED else null
        ConditionTag.CONDITION.NEW -> ItemCondition.NEW
        else -> ItemCondition.USED
    }

/** Every word of [query] is somewhere in what the listing says. */
private fun ClassifiedsEvent.says(query: String): Boolean {
    val texts = listOfNotNull(title(), summary(), locationText(), content)
    val topics = topics()
    return query.trim().split(WHITESPACE).all { word ->
        val bare = word.removePrefix("#")
        texts.any { it.contains(bare, ignoreCase = true) } || topics.any { it.contains(bare, ignoreCase = true) }
    }
}

private val WHITESPACE = Regex("""\s+""")
