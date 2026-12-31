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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.vitorpamplona.amethyst.commons.nip15Marketplace.formatMarketPrice
import com.vitorpamplona.amethyst.commons.nip15Marketplace.marketCurrencyLabel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.ItemCondition
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.ListingKind
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketFilters
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketSort
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.PriceRange
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.MarketMoney
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.label
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_condition_new
import com.vitorpamplona.amethyst.commons.resources.market_condition_used
import com.vitorpamplona.amethyst.commons.resources.market_kind_digital
import com.vitorpamplona.amethyst.commons.resources.market_kind_physical
import com.vitorpamplona.amethyst.commons.resources.market_price_at_least
import com.vitorpamplona.amethyst.commons.resources.market_price_at_most
import com.vitorpamplona.amethyst.commons.resources.market_price_between
import com.vitorpamplona.amethyst.commons.resources.market_price_in
import com.vitorpamplona.amethyst.commons.resources.market_search_chip
import com.vitorpamplona.amethyst.commons.resources.market_ships_to
import com.vitorpamplona.amethyst.commons.resources.market_show_sold
import com.vitorpamplona.amethyst.commons.resources.market_sort_cheapest
import com.vitorpamplona.amethyst.commons.resources.market_sort_newest
import com.vitorpamplona.amethyst.commons.resources.market_sort_priciest
import com.vitorpamplona.amethyst.commons.resources.market_sort_recommended
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.availableCountries
import com.vitorpamplona.quartz.utils.toPlainStringValue
import org.jetbrains.compose.resources.StringResource

fun MarketSort.label(): StringResource =
    when (this) {
        MarketSort.RECOMMENDED -> Res.string.market_sort_recommended
        MarketSort.NEWEST -> Res.string.market_sort_newest
        MarketSort.CHEAPEST -> Res.string.market_sort_cheapest
        MarketSort.PRICIEST -> Res.string.market_sort_priciest
    }

fun ListingKind.label(): StringResource =
    when (this) {
        ListingKind.PHYSICAL -> Res.string.market_kind_physical
        ListingKind.DIGITAL -> Res.string.market_kind_digital
    }

fun ItemCondition.label(): StringResource =
    when (this) {
        ItemCondition.NEW -> Res.string.market_condition_new
        ItemCondition.USED -> Res.string.market_condition_used
    }

@Composable
fun countryName(code: String): String = remember(code) { availableCountries().firstOrNull { it.code == code }?.displayName ?: code }

private fun MarketMoney.text(): String = formatMarketPrice(amount.toPlainStringValue(), currency)

/** "Prices in EUR", "5 to 50 EUR", "5 EUR or more". */
@Composable
fun PriceRange.label(): String {
    val low = min
    val high = max
    return when {
        low != null && high != null -> stringRes(Res.string.market_price_between, low.text(), high.text())
        low != null -> stringRes(Res.string.market_price_at_least, low.text())
        high != null -> stringRes(Res.string.market_price_at_most, high.text())
        else -> stringRes(Res.string.market_price_in, marketCurrencyLabel(currency).orEmpty())
    }
}

/** One filter that is on: what it says, and the filters without it. */
class ActiveFilter(
    val label: String,
    val without: (MarketFilters) -> MarketFilters,
)

/** Every filter that is on, in the order of the sheet. */
@Composable
fun MarketFilters.activeFilters(): List<ActiveFilter> =
    buildList {
        if (query.isNotBlank()) add(ActiveFilter(stringRes(Res.string.market_search_chip, query.trim())) { it.copy(query = "") })
        kind?.let { add(ActiveFilter(stringRes(it.label())) { on -> on.copy(kind = null) }) }
        categories.forEach { category -> add(ActiveFilter(category.label()) { it.copy(categories = it.categories - category) }) }
        condition?.let { add(ActiveFilter(stringRes(it.label())) { on -> on.copy(condition = null) }) }
        price?.let { add(ActiveFilter(it.label()) { on -> on.withPrice(null) }) }
        shipsTo?.let { add(ActiveFilter(stringRes(Res.string.market_ships_to, countryName(it))) { on -> on.copy(shipsTo = null, includeUnknownShipping = false) }) }
        if (showSold) add(ActiveFilter(stringRes(Res.string.market_show_sold)) { it.copy(showSold = false) })
    }
