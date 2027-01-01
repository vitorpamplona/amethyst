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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.filterIntoSet
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketTile
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.ShippingAnswer
import com.vitorpamplona.amethyst.commons.nip99Classifieds.copiesOf
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.ListingGridCells
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_also_listed_by
import com.vitorpamplona.amethyst.commons.resources.market_ask_shipping
import com.vitorpamplona.amethyst.commons.resources.market_same_product
import com.vitorpamplona.amethyst.commons.resources.market_same_product_help
import com.vitorpamplona.amethyst.commons.ui.components.AdaptiveModal
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.discover.ChannelCardCompose
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A product as the marketplace, a shop and the saved list draw it, with the heart that saves it. */
@Composable
fun ListingTile(
    note: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
    forceEventKind: Int? = null,
) {
    Box(modifier.fillMaxWidth()) {
        ChannelCardCompose(
            baseNote = note,
            routeForLastRead = null,
            modifier = Modifier,
            forceEventKind = forceEventKind,
            accountViewModel = accountViewModel,
            nav = nav,
        )
        val title = (note.event as? ClassifiedsEvent)?.title()?.trim()
        if (title != null) SaveListingIcon(note, title, accountViewModel, Modifier.align(Alignment.TopEnd))
    }
}

/** [ListingTile] with what the marketplace knows beside the listing. */
@Composable
fun MarketTileCard(
    tile: MarketTile,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        ListingTile(tile.note, accountViewModel, nav, forceEventKind = ClassifiedsEvent.KIND)
        if (tile.shipping == ShippingAnswer.ASK) {
            Text(
                stringRes(Res.string.market_ask_shipping),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
        OtherSellers(tile.note, tile.alike, accountViewModel, nav)
    }
}

/** "Also listed by 12 others", which shows them: a picture and a price are easy to copy. */
@Composable
private fun OtherSellers(
    note: Note,
    alike: List<Note>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val sellers = remember(note, alike) { MarketTile(note, alike).otherSellers }
    if (sellers == 0) return
    var isOpen by remember { mutableStateOf(false) }
    TextButton(onClick = { isOpen = true }) {
        Text(pluralStringRes(Res.plurals.market_also_listed_by, sellers, sellers), style = MaterialTheme.typography.bodySmall)
    }
    if (isOpen) {
        AdaptiveModal({ isOpen = false }) { _ ->
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(stringRes(Res.string.market_same_product), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                Text(stringRes(Res.string.market_same_product_help), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LazyVerticalGrid(columns = ListingGridCells, modifier = Modifier.padding(12.dp).heightIn(max = 520.dp)) {
                items(listOf(note) + alike.filter { it != note }, key = { it.idHex }) { ListingTile(it, accountViewModel, nav) }
            }
        }
    }
}

/** On a product's page: who else lists the same thing, among the listings already loaded. */
@Composable
fun SameProductElsewhere(
    event: ClassifiedsEvent,
    note: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    var copies by remember(event) { mutableStateOf<List<Note>>(emptyList()) }
    LaunchedEffect(event) {
        copies =
            withContext(Dispatchers.Default) {
                val hidden = accountViewModel.account.hiddenUsers.flow.value
                val shown = LocalCache.addressables.filterIntoSet(ClassifiedsEvent.KIND) { address, other -> other.event is ClassifiedsEvent && !hidden.isUserHidden(address.pubKeyHex) }
                copiesOf(note, shown)
            }
    }
    OtherSellers(note, copies, accountViewModel, nav)
}
