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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.ListingKind
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketFilters
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketView
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.label
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_clear_search
import com.vitorpamplona.amethyst.commons.resources.market_filters
import com.vitorpamplona.amethyst.commons.resources.market_filters_active
import com.vitorpamplona.amethyst.commons.resources.market_remove_filter
import com.vitorpamplona.amethyst.commons.resources.market_saved
import com.vitorpamplona.amethyst.commons.resources.market_search_products
import com.vitorpamplona.amethyst.commons.resources.market_sort_chip
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes

/** How many category chips wait beside the active ones; the rest are in the sheet. */
private const val QUICK_CATEGORIES = 8

/** Under the marketplace's top bar: search in it, its filters as chips, and the way to the rest. */
@Composable
fun MarketFilterBar(
    filters: MarketFilters,
    view: MarketView,
    onChange: ((MarketFilters) -> MarketFilters) -> Unit,
    onOpenFilters: () -> Unit,
    onOpenSaved: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
            ) {
                MarketSearchField(filters.query, Modifier.weight(1f)) { typed -> onChange { it.copy(query = typed) } }
                FiltersButton(filters.activeCount, onOpenFilters)
                IconButton(onClick = onOpenSaved, modifier = Modifier.size(48.dp)) {
                    Icon(MaterialSymbols.FavoriteBorder, contentDescription = stringRes(Res.string.market_saved), modifier = Modifier.size(24.dp))
                }
            }
            MarketFilterChips(filters, view, onChange, onOpenFilters)
        }
    }
}

@Composable
private fun MarketSearchField(
    query: String,
    modifier: Modifier,
    onChange: (String) -> Unit,
) {
    // Its own copy, so the cursor doesn't jump while the grid catches up; replaced when a chip clears it.
    var typed by remember { mutableStateOf(query) }
    var last by remember { mutableStateOf(query) }
    if (query != last) {
        last = query
        if (query != typed) typed = query
    }
    val focus = LocalFocusManager.current
    FormTextField(
        value = typed,
        onValueChange = {
            typed = it
            onChange(it)
        },
        modifier = modifier,
        placeholder = stringRes(Res.string.market_search_products),
        leadingIcon = MaterialSymbols.Search,
        trailingIcon =
            if (typed.isEmpty()) {
                null
            } else {
                {
                    IconButton(
                        onClick = {
                            typed = ""
                            onChange("")
                        },
                    ) { Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.market_clear_search), modifier = Modifier.size(20.dp)) }
                }
            },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
}

@Composable
private fun FiltersButton(
    active: Int,
    onClick: () -> Unit,
) {
    val label = if (active == 0) stringRes(Res.string.market_filters) else pluralStringRes(Res.plurals.market_filters_active, active, active)
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp).semantics { contentDescription = label }) {
        BadgedBox(badge = { if (active > 0) Badge { Text("$active") } }) {
            Icon(MaterialSymbols.Tune, contentDescription = null, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun MarketFilterChips(
    filters: MarketFilters,
    view: MarketView,
    onChange: ((MarketFilters) -> MarketFilters) -> Unit,
    onOpenFilters: () -> Unit,
) {
    val active = filters.activeFilters()
    val quick = view.categories.filter { it !in filters.categories }.take(QUICK_CATEGORIES)
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(horizontal = 12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        item {
            AssistChip(
                onClick = onOpenFilters,
                label = { Text(stringRes(Res.string.market_sort_chip, stringRes(filters.sort.label()))) },
            )
        }
        items(active) { filter ->
            val remove = stringRes(Res.string.market_remove_filter, filter.label)
            InputChip(
                selected = true,
                onClick = { onChange(filter.without) },
                label = { Text(filter.label, maxLines = 1) },
                trailingIcon = { Icon(MaterialSymbols.Close, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.semantics { contentDescription = remove },
            )
        }
        if (filters.kind == null) {
            items(ListingKind.entries) { kind ->
                FilterChip(selected = false, onClick = { onChange { it.copy(kind = kind) } }, label = { Text(stringRes(kind.label())) })
            }
        }
        items(quick, key = { it.tag }) { category ->
            FilterChip(selected = false, onClick = { onChange { it.toggled(category) } }, label = { Text(category.label()) })
        }
    }
}
