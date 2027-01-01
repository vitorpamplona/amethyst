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
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ListedProduct
import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketCategory
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.MarketMoney
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.copiesAside
import com.vitorpamplona.amethyst.commons.nip99Classifieds.hasShownImage
import com.vitorpamplona.amethyst.commons.nip99Classifieds.isInCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.isListable
import com.vitorpamplona.amethyst.commons.nip99Classifieds.productGroups
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.compareToValue

/** One product on the marketplace grid. */
@Immutable
data class MarketTile(
    val note: Note,
    /** Every listing with the same title, price, and picture or text, whoever sells it. */
    val alike: List<Note> = emptyList(),
    /** Set only while a country is being filtered for. */
    val shipping: ShippingAnswer? = null,
) {
    /** How many other sellers list the same thing. */
    val otherSellers: Int get() = alike.mapNotNullTo(HashSet()) { copy -> copy.event?.pubKey?.takeIf { it != note.event?.pubKey } }.size
}

/** What the marketplace needs to know beyond the listings. */
class MarketContext(
    val parentNote: (Address) -> Note?,
    val rankOf: (HexKey) -> Int?,
    /** Followed, or in the reader's Web of Trust. */
    val isTrusted: (HexKey) -> Boolean,
    val shipping: ShippingCatalog = ShippingCatalog(),
)

/** The grid, and what the filters left out of it. */
@Immutable
class MarketView(
    val filters: MarketFilters,
    val tiles: List<MarketTile>,
    /** Products loaded, before any filter. */
    val loaded: Int = 0,
    /** Left out only because they don't say where they ship. */
    val withoutShippingAnswer: Int = 0,
    /** The currencies of the loaded listings, most used first. */
    val currencies: List<String> = emptyList(),
    /** The categories of the loaded listings, most used first. */
    val categories: List<MarketCategory> = emptyList(),
) {
    companion object {
        val EMPTY = MarketView(MarketFilters(), emptyList())

        /**
         * [items] as the marketplace shows them: one tile per product, filtered, copies
         * folded behind the sellers the reader trusts, in the order asked for. The first of [keepFirst] stay where
         * they are: the shopper has already scrolled past them.
         */
        fun of(
            items: Collection<Note>,
            filters: MarketFilters,
            context: MarketContext,
            keepFirst: List<Note> = emptyList(),
        ): MarketView {
            // Each listing is read once, here: another thread may replace or delete it meanwhile.
            val groups = productGroups(items.mapNotNull { note -> ListedProduct.of(note)?.takeIf { it.event.isListable() } }, context.parentNote)
            var unanswered = 0
            val currencies = HashMap<String, Int>()
            val categories = HashMap<MarketCategory, Int>()
            val shipping = HashMap<Note, ShippingAnswer>()
            val choicePrices = HashMap<Note, MarketMoney>()

            val matching =
                groups.mapNotNull { group ->
                    val product = group.product.event
                    marketCurrencyOf(product.price()?.currency)?.let { currencies[it] = (currencies[it] ?: 0) + 1 }
                    product.marketCategories().forEach { categories[it] = (categories[it] ?: 0) + 1 }

                    // A product with choices matches when it does, or when one it sells does.
                    val matches = listOf(product) + group.sold.map { it.event }
                    if (!filters.showSold && !product.isInCatalog()) return@mapNotNull null
                    val found = matches.filter { filters.matches(it) }
                    if (found.isEmpty()) return@mapNotNull null
                    // Here for the price of a choice, so that is the price it is ordered by.
                    if (filters.price != null && product !in found) {
                        found.mapNotNull { it.comparablePrice() }.bestFor(filters.sort)?.let { choicePrices[group.tile] = it }
                    }

                    val country = filters.shipsTo
                    if (country != null) {
                        val answers = found.map { it.shippingAnswer(country, context.shipping) }
                        val answer = answers.minBy { it.preference }
                        if (answer == ShippingAnswer.NO) return@mapNotNull null
                        if (answer == ShippingAnswer.ASK && !filters.includeUnknownShipping) {
                            unanswered++
                            return@mapNotNull null
                        }
                        shipping[group.tile] = answer
                    }
                    group.product
                }

            val tiles = copiesAside(matching, context.isTrusted).map { Row(it.shown, MarketTile(it.shown.note, it.alike, shipping[it.shown.note]), choicePrices[it.shown.note]) }
            return MarketView(
                filters = filters,
                tiles = keepingFirst(tiles.sortedAs(filters, context).map { it.tile }, keepFirst),
                loaded = groups.count { filters.showSold || it.product.event.isInCatalog() },
                withoutShippingAnswer = unanswered,
                currencies = currencies.byUse(),
                categories = categories.byUse(),
            )
        }

        private val ShippingAnswer.preference
            get() =
                when (this) {
                    ShippingAnswer.YES -> 0
                    ShippingAnswer.ASK -> 1
                    ShippingAnswer.NO -> 2
                }

        private fun <T : Comparable<T>> Map<T, Int>.byUse(): List<T> = entries.sortedWith(compareByDescending<Map.Entry<T, Int>> { it.value }.thenBy { it.key }).map { it.key }

        private fun keepingFirst(
            sorted: List<MarketTile>,
            first: List<Note>,
        ): List<MarketTile> {
            if (first.isEmpty()) return sorted
            val byNote = sorted.associateBy { it.note }
            val kept = first.mapNotNull { byNote[it] }
            val keptNotes = kept.mapTo(HashSet()) { it.note }
            return kept + sorted.filterNot { it.note in keptNotes }
        }
    }
}

/** A tile on its way to the grid, with the listing it was made from. */
private class Row(
    val listed: ListedProduct,
    val tile: MarketTile,
    /** What the choice that fits costs, when the product itself doesn't fit. */
    val choicePrice: MarketMoney? = null,
)

private val BY_AMOUNT = Comparator<MarketMoney> { a, b -> a.amount.compareToValue(b.amount) }

private fun List<MarketMoney>.bestFor(sort: MarketSort): MarketMoney? = if (sort == MarketSort.PRICIEST) maxWithOrNull(BY_AMOUNT) else minWithOrNull(BY_AMOUNT)

private fun List<Row>.sortedAs(
    filters: MarketFilters,
    context: MarketContext,
): List<Row> {
    val newest = sortedWith(compareBy(ListedProduct.NEWEST_FIRST) { it.listed })
    return when (filters.sort) {
        MarketSort.NEWEST -> newest
        MarketSort.RECOMMENDED -> newest.recommended(context)
        MarketSort.CHEAPEST -> newest.byPrice(BY_AMOUNT)
        MarketSort.PRICIEST -> newest.byPrice(BY_AMOUNT.reversed())
    }
}

private fun List<Row>.byPrice(order: Comparator<MarketMoney>): List<Row> =
    map { it to (it.choicePrice ?: it.listed.event.comparablePrice()) }
        .sortedWith { a, b ->
            val first = a.second
            val second = b.second
            if (first == null || second == null) compareValues(first == null, second == null) else order.compare(first, second)
        }.map { it.first }

/** How many of a seller's newest listings show before those of the next sellers do. */
private const val PER_SELLER = 3

private class Standing(
    val row: Row,
    val hasPhoto: Boolean,
    val trust: Int,
    val isDigital: Boolean,
    val round: Int,
)

/**
 * With a photo before without: most listings without one are automated. Then by trust (whoever the
 * reader trusts, best ranked first in broad steps), things before files and services, and the
 * newest. A seller's listings come [PER_SELLER] at a time, so one who posts thousands leaves room.
 */
private fun List<Row>.recommended(context: MarketContext): List<Row> {
    val seen = HashMap<HexKey, Int>()
    return map { row ->
        val listing = row.listed.event
        val count = seen[listing.pubKey] ?: 0
        seen[listing.pubKey] = count + 1
        val trust = if (context.isTrusted(listing.pubKey)) 1 + (context.rankOf(listing.pubKey) ?: 0) / 25 else 0
        Standing(row, listing.hasShownImage(), trust, listing.listingKind() == ListingKind.DIGITAL, count / PER_SELLER)
    }.sortedWith(
        // Stable, so the newest stay first inside each step.
        compareByDescending<Standing> { it.hasPhoto }
            .thenBy { it.trust == 0 }
            .thenBy { it.isDigital }
            .thenBy { it.round }
            .thenByDescending { it.trust },
    ).map { it.row }
}
