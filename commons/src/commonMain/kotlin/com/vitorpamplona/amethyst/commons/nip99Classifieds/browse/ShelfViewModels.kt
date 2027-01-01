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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.feeds.sortedByDefaultFeedOrder
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.BookmarkListState
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ListedProduct
import com.vitorpamplona.amethyst.commons.nip99Classifieds.isInCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.isListable
import com.vitorpamplona.amethyst.commons.nip99Classifieds.listingStatus
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.amethyst.commons.nip99Classifieds.productGroups
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** What one seller sells, for the Shop tab of their profile. */
@Immutable
class ProfileShop(
    val forSale: List<Note> = emptyList(),
    val collections: List<Note> = emptyList(),
    val sold: List<Note> = emptyList(),
) {
    val isEmpty get() = forSale.isEmpty() && sold.isEmpty() && collections.isEmpty()

    companion object {
        val EMPTY = ProfileShop()

        /** Newest first, one per product. What the seller hid from their catalog is not here either. */
        fun of(
            notes: Collection<Note>,
            parentNote: (Address) -> Note?,
        ): ProfileShop {
            val listings = productGroups(notes.mapNotNull { note -> ListedProduct.of(note)?.takeIf { it.event.isListable() } }, parentNote).map { it.product }.sortedWith(ListedProduct.NEWEST_FIRST)
            return ProfileShop(
                forSale = listings.filter { it.event.isInCatalog() }.map { it.note },
                collections = notes.filter { (it.event as? ProductCollectionEvent)?.products()?.isNotEmpty() == true }.sortedByDefaultFeedOrder(),
                sold = listings.filter { !it.event.isHidden() && it.event.listingStatus()?.gone == true }.map { it.note },
            )
        }
    }
}

class ProfileShopViewModel(
    seller: HexKey,
) : ViewModel() {
    /** The profile's own subscription fetches these; holding them here keeps them in the cache. */
    val shop: StateFlow<ProfileShop> =
        LocalCache
            .observeNotes(Filter(kinds = listOf(ClassifiedsEvent.KIND, ProductCollectionEvent.KIND), authors = listOf(seller)))
            .map { ProfileShop.of(it, LocalCache::getAddressableNoteIfExists) }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProfileShop.EMPTY)
}

/** The listings among the account's bookmarks (NIP-51), newest saved first. */
fun BookmarkListState.BookmarkList.savedListings(): List<Note> = (private + public).filter { it.savedListingAddress() != null }.distinctBy { it.idHex }

private fun Note.savedListingAddress(): Address? = address()?.normalized()?.takeIf { it.kind == ClassifiedsEvent.KIND }

class SavedListingsViewModel(
    account: Account,
) : ViewModel() {
    /** Null until the bookmarks are read: an empty list is an answer. */
    val saved: StateFlow<List<Note>?> =
        account.bookmarkState.bookmarks
            .map { it.savedListings() }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
