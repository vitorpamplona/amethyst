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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.PendingActions
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.SavedListingsViewModel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.ListingGridCells
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_browse_products
import com.vitorpamplona.amethyst.commons.resources.market_save
import com.vitorpamplona.amethyst.commons.resources.market_save_product
import com.vitorpamplona.amethyst.commons.resources.market_saved
import com.vitorpamplona.amethyst.commons.resources.market_saved_button
import com.vitorpamplona.amethyst.commons.resources.market_saved_empty
import com.vitorpamplona.amethyst.commons.resources.market_saved_empty_help
import com.vitorpamplona.amethyst.commons.resources.market_unsave_product
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.observeShown
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent

/** Whether [note] is among the account's bookmarks, private or public. */
@Composable
private fun isSaved(
    note: Note,
    accountViewModel: AccountViewModel,
): Boolean {
    val bookmarks by accountViewModel.account.bookmarkState.bookmarks
        .collectAsStateWithLifecycle()
    // The tap shows from the tap on: signing the list can take seconds.
    val private = observeShown(PendingActions.Key.Bookmark(note.idHex, private = true), note in bookmarks.private, accountViewModel)
    val public = observeShown(PendingActions.Key.Bookmark(note.idHex, private = false), note in bookmarks.public, accountViewModel)
    return private || public
}

/** Saving is a private bookmark: what somebody shops for is theirs to know. */
private fun toggleSaved(
    note: Note,
    isSaved: Boolean,
    accountViewModel: AccountViewModel,
) {
    if (!isSaved) {
        accountViewModel.addPrivateBookmark(note)
        return
    }
    val bookmarks = accountViewModel.account.bookmarkState.bookmarks.value
    if (note in bookmarks.public) accountViewModel.removePublicBookmark(note)
    if (note in bookmarks.private || note !in bookmarks.public) accountViewModel.removePrivateBookmark(note)
}

/** The heart on a marketplace tile. */
@Composable
fun SaveListingIcon(
    note: Note,
    title: String,
    accountViewModel: AccountViewModel,
    modifier: Modifier = Modifier,
) {
    if (!accountViewModel.isWriteable()) return
    val saved = isSaved(note, accountViewModel)
    IconButton(
        onClick = { toggleSaved(note, saved, accountViewModel) },
        modifier = modifier.size(48.dp),
    ) {
        // Smaller than what a finger hits, on its own background: it lies on a photo of any colour.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(36.dp).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f), CircleShape),
        ) {
            Icon(
                symbol = if (saved) MaterialSymbols.Favorite else MaterialSymbols.FavoriteBorder,
                contentDescription = stringRes(if (saved) Res.string.market_unsave_product else Res.string.market_save_product, title),
                tint = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                filled = saved,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** "Save" on a product's own page. */
@Composable
fun SaveListingButton(
    note: Note,
    accountViewModel: AccountViewModel,
    modifier: Modifier = Modifier,
) {
    if (!accountViewModel.isWriteable()) return
    val saved = isSaved(note, accountViewModel)
    OutlinedButton(onClick = { toggleSaved(note, saved, accountViewModel) }, modifier = modifier) {
        Icon(
            symbol = if (saved) MaterialSymbols.Favorite else MaterialSymbols.FavoriteBorder,
            contentDescription = null,
            filled = saved,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(stringRes(if (saved) Res.string.market_saved_button else Res.string.market_save))
    }
}

/** The products among the account's bookmarks, sold ones too: their badge says so. */
@Composable
fun SavedProductsScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val model = rememberViewModel { SavedListingsViewModel(accountViewModel.account) }
    val saved by model.saved.collectAsStateWithLifecycle()
    Scaffold(topBar = { TopBarWithBackButton(stringRes(Res.string.market_saved), nav) }) { pad ->
        SavedProducts(saved, accountViewModel, nav, Modifier.padding(pad))
    }
}

@Composable
fun SavedProducts(
    saved: List<Note>?,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
) {
    when {
        saved == null -> {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }

        saved.isEmpty() -> {
            Column(
                modifier = modifier.fillMaxSize().padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                Text(stringRes(Res.string.market_saved_empty), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringRes(Res.string.market_saved_empty_help),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Button(onClick = { nav.popBack() }) { Text(stringRes(Res.string.market_browse_products)) }
            }
        }

        else -> {
            LazyVerticalGrid(columns = ListingGridCells, contentPadding = PaddingValues(8.dp), modifier = modifier.fillMaxSize()) {
                items(saved, key = { it.idHex }) { note ->
                    ListingTile(note, accountViewModel, nav, forceEventKind = ClassifiedsEvent.KIND)
                }
            }
        }
    }
}
