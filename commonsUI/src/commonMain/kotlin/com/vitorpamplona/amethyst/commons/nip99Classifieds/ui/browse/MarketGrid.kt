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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketFilters
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketPager
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketView
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.ListingGridCells
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_clear_filters
import com.vitorpamplona.amethyst.commons.resources.market_end_of_list
import com.vitorpamplona.amethyst.commons.resources.market_look_further
import com.vitorpamplona.amethyst.commons.resources.market_looking_for_more
import com.vitorpamplona.amethyst.commons.resources.market_no_matches
import com.vitorpamplona.amethyst.commons.resources.market_no_matches_help
import com.vitorpamplona.amethyst.commons.resources.market_no_matches_yet
import com.vitorpamplona.amethyst.commons.resources.market_relays_card_body
import com.vitorpamplona.amethyst.commons.resources.market_relays_card_no
import com.vitorpamplona.amethyst.commons.resources.market_relays_card_title
import com.vitorpamplona.amethyst.commons.resources.market_relays_card_yes
import com.vitorpamplona.amethyst.commons.resources.market_show_unknown_shipping
import com.vitorpamplona.amethyst.commons.resources.market_unknown_shipping
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged

/** How close to the end of the grid the next page is asked for, in tiles. */
private const val NEAR_THE_END = 10

/** Longer than the wait before a new filter asks the relays. */
private const val SETTLE_MS = 1_200L

/** What the marketplace grid can ask for. */
class MarketGridActions(
    val onChange: ((MarketFilters) -> MarketFilters) -> Unit,
    val onLookFurther: () -> Unit,
    val onScrolledTo: (firstVisible: Int) -> Unit,
    /** Yes or no to the market relays card; null when it has been answered. */
    val onMarketRelays: ((Boolean) -> Unit)?,
)

/**
 * The marketplace's products. It says what is happening at its end, and never looks finished
 * while the relays are still being asked.
 */
@Composable
fun MarketGrid(
    view: MarketView,
    paging: MarketPager.State,
    actions: MarketGridActions,
    accountViewModel: AccountViewModel,
    nav: INav,
    state: LazyGridState,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    /** The page of a list that has nothing at all, whatever the filters. */
    emptyList: @Composable () -> Unit,
) {
    LaunchedEffect(state) {
        snapshotFlow { state.firstVisibleItemIndex }.distinctUntilChanged().collect(actions.onScrolledTo)
    }
    LaunchedEffect(state) {
        snapshotFlow {
            val layout = state.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            // Only once the reader scrolls: filling an empty screen is not this grid's to decide.
            state.firstVisibleItemIndex > 0 && last >= layout.totalItemsCount - NEAR_THE_END
        }.distinctUntilChanged().collect { if (it) actions.onLookFurther() }
    }

    // Nothing yet is not nothing: the relays get a moment before the page says it is empty.
    var isSettled by remember(view.filters) { mutableStateOf(false) }
    LaunchedEffect(view.filters) {
        delay(SETTLE_MS)
        isSettled = true
    }
    val isLooking = paging.isLoading || !isSettled

    LazyVerticalGrid(columns = ListingGridCells, state = state, contentPadding = contentPadding, modifier = modifier) {
        actions.onMarketRelays?.let { answer -> wide("relays") { MarketRelaysCard(answer) } }
        if (view.withoutShippingAnswer > 0) {
            wide("unknown-shipping") { UnknownShippingNote(view.withoutShippingAnswer) { actions.onChange { it.copy(includeUnknownShipping = true) } } }
        }
        items(view.tiles, key = { it.note.idHex }) { tile -> MarketTileCard(tile, accountViewModel, nav) }
        wide("end") {
            when {
                view.tiles.isNotEmpty() -> EndOfGrid(paging, actions)
                view.loaded == 0 && !isLooking && !view.filters.isActive -> Box(Modifier.padding(vertical = 48.dp)) { emptyList() }
                else -> NoMatches(view, isLooking, paging.isExhausted, actions)
            }
        }
    }
}

private fun LazyGridScope.wide(
    key: String,
    content: @Composable () -> Unit,
) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

/** Asked once: nothing contacts these relays before the reader says yes. */
@Composable
fun MarketRelaysCard(onAnswer: (Boolean) -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(8.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringRes(Res.string.market_relays_card_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(stringRes(Res.string.market_relays_card_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { onAnswer(false) }) { Text(stringRes(Res.string.market_relays_card_no)) }
                Button(onClick = { onAnswer(true) }) { Text(stringRes(Res.string.market_relays_card_yes)) }
            }
        }
    }
}

@Composable
private fun UnknownShippingNote(
    count: Int,
    onShow: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
    ) {
        Text(
            pluralStringRes(Res.plurals.market_unknown_shipping, count, count),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onShow) { Text(stringRes(Res.string.market_show_unknown_shipping)) }
    }
}

/** Nothing fits: still looking, or how to see more. */
@Composable
private fun NoMatches(
    view: MarketView,
    isLooking: Boolean,
    isExhausted: Boolean,
    actions: MarketGridActions,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
    ) {
        if (isLooking) {
            CircularProgressIndicator()
            Text(stringRes(Res.string.market_looking_for_more), style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        Text(stringRes(if (isExhausted) Res.string.market_no_matches else Res.string.market_no_matches_yet), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            pluralStringRes(Res.plurals.market_no_matches_help, view.loaded, view.loaded),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (view.filters.isActive) {
            Button(onClick = { actions.onChange { it.cleared() } }) { Text(stringRes(Res.string.market_clear_filters)) }
        }
        if (!isExhausted) OutlinedButton(onClick = actions.onLookFurther) { Text(stringRes(Res.string.market_look_further)) }
    }
}

@Composable
private fun EndOfGrid(
    paging: MarketPager.State,
    actions: MarketGridActions,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        when {
            paging.isLoading -> {
                CircularProgressIndicator(Modifier.size(28.dp))
            }

            paging.isExhausted -> {
                Text(
                    stringRes(Res.string.market_end_of_list),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }

            else -> {
                OutlinedButton(onClick = actions.onLookFurther) { Text(stringRes(Res.string.market_look_further)) }
            }
        }
    }
}
