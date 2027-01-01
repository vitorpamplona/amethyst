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

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.ProfileShop
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.CollectionTile
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.ListingGridCells
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_shop_collections
import com.vitorpamplona.amethyst.commons.resources.market_shop_for_sale
import com.vitorpamplona.amethyst.commons.resources.market_shop_sold
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import org.jetbrains.compose.resources.StringResource

/** The Shop tab of a profile: what they sell, their collections, and what is gone. */
@Composable
fun TabShop(
    shop: ProfileShop,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    LazyVerticalGrid(columns = ListingGridCells, contentPadding = PaddingValues(8.dp), modifier = Modifier.fillMaxSize()) {
        section(Res.string.market_shop_for_sale, shop.forSale) { ListingTile(it, accountViewModel, nav, forceEventKind = ClassifiedsEvent.KIND) }
        section(Res.string.market_shop_collections, shop.collections) { CollectionTile(it, accountViewModel, nav) }
        section(Res.string.market_shop_sold, shop.sold) { ListingTile(it, accountViewModel, nav, forceEventKind = ClassifiedsEvent.KIND) }
    }
}

private fun LazyGridScope.section(
    title: StringResource,
    notes: List<Note>,
    tile: @Composable (Note) -> Unit,
) {
    if (notes.isEmpty()) return
    item(key = title.key, span = { GridItemSpan(maxLineSpan) }) {
        Text(
            stringRes(title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 8.dp).semantics { heading() },
        )
    }
    items(notes, key = { it.idHex }) { tile(it) }
}
