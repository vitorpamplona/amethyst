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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.nip15Marketplace.marketCurrencyLabel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketCategory
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.ItemCondition
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.ListingKind
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketFilters
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketSort
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketView
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.PriceRange
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.MarketMoney
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.CountryPickerDialog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.MarketTextField
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.label
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_clear_all
import com.vitorpamplona.amethyst.commons.resources.market_condition
import com.vitorpamplona.amethyst.commons.resources.market_filter_any
import com.vitorpamplona.amethyst.commons.resources.market_filter_category
import com.vitorpamplona.amethyst.commons.resources.market_filter_currency
import com.vitorpamplona.amethyst.commons.resources.market_filter_currency_help
import com.vitorpamplona.amethyst.commons.resources.market_filter_kind
import com.vitorpamplona.amethyst.commons.resources.market_filter_ships_to
import com.vitorpamplona.amethyst.commons.resources.market_filter_ships_to_unknown
import com.vitorpamplona.amethyst.commons.resources.market_filter_ships_to_unknown_help
import com.vitorpamplona.amethyst.commons.resources.market_filters
import com.vitorpamplona.amethyst.commons.resources.market_pick_country
import com.vitorpamplona.amethyst.commons.resources.market_price_from
import com.vitorpamplona.amethyst.commons.resources.market_price_up_to
import com.vitorpamplona.amethyst.commons.resources.market_relays_switch
import com.vitorpamplona.amethyst.commons.resources.market_relays_switch_help
import com.vitorpamplona.amethyst.commons.resources.market_show_products
import com.vitorpamplona.amethyst.commons.resources.market_show_sold
import com.vitorpamplona.amethyst.commons.resources.market_sort
import com.vitorpamplona.amethyst.commons.ui.components.AdaptiveModal
import com.vitorpamplona.amethyst.commons.ui.components.FormSwitchRow
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.quartz.utils.toPlainStringValue
import org.jetbrains.compose.resources.StringResource

/** Currencies to pick from when the listings loaded so far name none. */
private val COMMON_CURRENCIES = listOf(MarketMoney.SATS, "USD", "EUR")
private const val MAX_CURRENCIES = 12

@Composable
fun MarketFilterSheet(
    filters: MarketFilters,
    view: MarketView,
    usesMarketRelays: Boolean,
    onChange: ((MarketFilters) -> MarketFilters) -> Unit,
    onUseMarketRelays: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    AdaptiveModal(onDismiss) { close ->
        MarketFilterForm(filters, view, usesMarketRelays, onChange, onUseMarketRelays, Modifier.weight(1f, fill = false))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(enabled = filters.isActive, onClick = { onChange { it.cleared() } }) { Text(stringRes(Res.string.market_clear_all)) }
            Button(onClick = close, modifier = Modifier.weight(1f)) {
                val count = view.tiles.size
                Text(pluralStringRes(Res.plurals.market_show_products, count, count))
            }
        }
    }
}

/** Every filter; each change shows on the grid behind at once. */
@Composable
fun MarketFilterForm(
    filters: MarketFilters,
    view: MarketView,
    usesMarketRelays: Boolean,
    onChange: ((MarketFilters) -> MarketFilters) -> Unit,
    onUseMarketRelays: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    // The order stands while the sheet is open: counts change as listings load, and a chip that moves gets mistapped.
    val firstCurrencies = remember { (view.currencies.take(MAX_CURRENCIES) + COMMON_CURRENCIES).distinct() }
    val currencies =
        remember(view.currencies, filters.price) {
            (firstCurrencies + view.currencies.take(MAX_CURRENCIES) + listOfNotNull(filters.price?.currency)).distinct()
        }
    Column(
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
    ) {
        Text(stringRes(Res.string.market_filters), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })

        ChipGroup(Res.string.market_sort) {
            MarketSort.entries.forEach { sort ->
                // By price means in one currency: the one already picked, or the most used.
                Choice(stringRes(sort.label()), filters.sort == sort) { onChange { it.sortedBy(sort, filters.price?.currency ?: currencies.first()) } }
            }
        }

        ChipGroup(Res.string.market_filter_kind) {
            Choice(stringRes(Res.string.market_filter_any), filters.kind == null) { onChange { it.copy(kind = null) } }
            ListingKind.entries.forEach { kind -> Choice(stringRes(kind.label()), filters.kind == kind) { onChange { it.copy(kind = kind) } } }
        }

        ChipGroup(Res.string.market_filter_category) {
            MarketCategory.entries.forEach { category -> Choice(category.label(), category in filters.categories) { onChange { it.toggled(category) } } }
        }

        PriceFilter(filters, currencies, onChange)

        ShipsToFilter(filters, onChange)

        ChipGroup(Res.string.market_condition) {
            Choice(stringRes(Res.string.market_filter_any), filters.condition == null) { onChange { it.copy(condition = null) } }
            ItemCondition.entries.forEach { condition -> Choice(stringRes(condition.label()), filters.condition == condition) { onChange { it.copy(condition = condition) } } }
        }

        Column {
            FormSwitchRow(stringRes(Res.string.market_show_sold), filters.showSold, { on -> onChange { it.copy(showSold = on) } })
            FormSwitchRow(
                title = stringRes(Res.string.market_relays_switch),
                checked = usesMarketRelays,
                onCheckedChange = onUseMarketRelays,
                subtitle = stringRes(Res.string.market_relays_switch_help),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipGroup(
    title: StringResource,
    help: String? = null,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringRes(title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        help?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun Choice(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}

/** One currency, then the limits in it: a price in another currency is never compared. */
@Composable
private fun PriceFilter(
    filters: MarketFilters,
    currencies: List<String>,
    onChange: ((MarketFilters) -> MarketFilters) -> Unit,
) {
    val currency = filters.price?.currency
    ChipGroup(Res.string.market_filter_currency, stringRes(Res.string.market_filter_currency_help)) {
        Choice(stringRes(Res.string.market_filter_any), currency == null) { onChange { it.withPrice(null) } }
        currencies.forEach { code -> Choice(marketCurrencyLabel(code) ?: code, code == currency) { onChange { if (it.price?.currency == code) it else it.withPrice(PriceRange(code)) } } }
    }
    if (currency == null) return

    // What is typed stays as typed; the filter takes what can be read of it.
    var from by remember(currency) {
        mutableStateOf(
            filters.price
                ?.min
                ?.amount
                ?.toPlainStringValue()
                .orEmpty(),
        )
    }
    var upTo by remember(currency) {
        mutableStateOf(
            filters.price
                ?.max
                ?.amount
                ?.toPlainStringValue()
                .orEmpty(),
        )
    }

    fun apply() = onChange { it.withPrice(PriceRange.of(currency, from, upTo)) }

    val unit = marketCurrencyLabel(currency) ?: currency
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MarketTextField(
            label = Res.string.market_price_from,
            value = from,
            onValueChange = {
                from = it
                apply()
            },
            modifier = Modifier.weight(1f),
            isNumber = true,
            suffix = unit,
        )
        MarketTextField(
            label = Res.string.market_price_up_to,
            value = upTo,
            onValueChange = {
                upTo = it
                apply()
            },
            modifier = Modifier.weight(1f),
            isNumber = true,
            suffix = unit,
        )
    }
}

@Composable
private fun ShipsToFilter(
    filters: MarketFilters,
    onChange: ((MarketFilters) -> MarketFilters) -> Unit,
) {
    var isPicking by remember { mutableStateOf(false) }
    val country = filters.shipsTo
    Column {
        ChipGroup(Res.string.market_filter_ships_to) {
            Choice(stringRes(Res.string.market_filter_any), country == null) { onChange { it.copy(shipsTo = null, includeUnknownShipping = false) } }
            if (country != null) Choice(countryName(country), true) { isPicking = true }
            OutlinedButton(onClick = { isPicking = true }) { Text(stringRes(Res.string.market_pick_country)) }
        }
        if (country != null) {
            FormSwitchRow(
                title = stringRes(Res.string.market_filter_ships_to_unknown),
                checked = filters.includeUnknownShipping,
                onCheckedChange = { on -> onChange { it.copy(includeUnknownShipping = on) } },
                subtitle = stringRes(Res.string.market_filter_ships_to_unknown_help),
            )
        }
    }
    if (isPicking) {
        CountryPickerDialog(
            selected = listOfNotNull(country),
            onToggle = { code ->
                onChange { it.copy(shipsTo = if (it.shipsTo == code) null else code) }
                isPicking = false
            },
            onDismiss = { isPicking = false },
        )
    }
}
