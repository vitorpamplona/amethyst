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
package com.vitorpamplona.amethyst.commons.discover.nip99Classifieds

import com.vitorpamplona.amethyst.commons.feeds.AdditiveFeedFilter
import com.vitorpamplona.amethyst.commons.feeds.FilterByListParams
import com.vitorpamplona.amethyst.commons.feeds.rebuildFeed
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.filterIntoSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.amethyst.commons.nip99Classifieds.arrangeCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.marketTrustNow
import com.vitorpamplona.amethyst.commons.nip99Classifieds.isCatalogListing
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent

open class DiscoverMarketplaceFeedFilter(
    val account: Account,
) : AdditiveFeedFilter<Note>() {
    override fun feedKey(): String = account.userProfile().pubkeyHex + "-" + followList().code

    override fun limit() = 150

    open fun followList(): TopFilter = account.settings.defaultDiscoveryFollowList.value

    fun TopFilter.isMuteList() = this is TopFilter.MuteList

    fun TopFilter.isBlockList() = this is TopFilter.PeopleList && this.address == account.blockPeopleList.getBlockListAddress()

    fun TopFilter.wantsToSeeNegativeStuff() = isMuteList() || isBlockList()

    override fun showHiddenKey(): Boolean = followList().wantsToSeeNegativeStuff()

    override fun feed(): List<Note> =
        sort(
            rebuildFeed("discover/marketplace") {
                val params = buildFilterParams(account)

                val notes =
                    LocalCache.addressables.filterIntoSet(ClassifiedsEvent.KIND) { _, it ->
                        val noteEvent = it.event
                        noteEvent is ClassifiedsEvent && it.isCatalogListing() && params.match(noteEvent, it.relays)
                    }
                notes
            },
        )

    override fun applyFilter(newItems: Set<Note>): Set<Note> = innerApplyFilter(newItems)

    fun buildFilterParams(account: Account): FilterByListParams =
        FilterByListParams.create(
            account.liveDiscoveryFollowLists.value,
            account.hiddenUsers.flow.value,
        )

    protected open fun innerApplyFilter(collection: Collection<Note>): Set<Note> {
        val params = buildFilterParams(account)

        return collection.filterTo(HashSet()) {
            val noteEvent = it.event
            noteEvent is ClassifiedsEvent && it.isCatalogListing() && params.match(noteEvent, it.relays)
        }
    }

    /**
     * The additive merge only ever adds: a listing already on screen that its seller has just
     * marked sold, or hidden, leaves here.
     */
    override fun updateListWith(
        oldList: List<Note>,
        newItems: Set<Note>,
    ): List<Note> {
        if (newItems.none { it.event is ClassifiedsEvent }) return oldList
        val forSale = if (oldList.all { it.isCatalogListing() }) oldList else oldList.filter { it.isCatalogListing() }
        return super.updateListWith(forSale, newItems)
    }

    override fun sort(items: Set<Note>): List<Note> = arrangeCatalog(items, LocalCache::getAddressableNoteIfExists, account.marketTrustNow().isTrusted)
}
