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
package com.vitorpamplona.amethyst.commons.products.dal

import com.vitorpamplona.amethyst.commons.feeds.AdditiveFeedFilter
import com.vitorpamplona.amethyst.commons.feeds.FilterByListParams
import com.vitorpamplona.amethyst.commons.feeds.sortedByDefaultFeedOrder
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.filterIntoSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.amethyst.commons.nip99Classifieds.isListable
import com.vitorpamplona.amethyst.commons.nip99Classifieds.parentAddress
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import kotlin.concurrent.Volatile

/**
 * Every listing loaded for the chosen list, sold ones included: `MarketView` filters, groups and
 * orders them, and this feed is what keeps them from leaving the cache meanwhile.
 */
class ProductsFeedFilter(
    val account: Account,
) : AdditiveFeedFilter<Note>() {
    /**
     * What stays loaded beyond [limit] because the shopper is looking for it: a narrow filter goes
     * back years for a few listings, all older than the newest thousands.
     */
    @Volatile
    var isWanted: (ClassifiedsEvent) -> Boolean = { false }

    /** Set when listings were left out for being beyond [limit]: they are not in the cache for long. */
    @Volatile
    var hasLetGo = false

    override fun feedKey(): String = account.userProfile().pubkeyHex + "-" + followList().code

    /** The newest, whatever they are. [isWanted] is kept beside them. */
    override fun limit() = 3000

    fun followList(): TopFilter = account.settings.defaultProductsFollowList.value

    fun TopFilter.isMuteList() = this is TopFilter.MuteList

    fun TopFilter.isBlockList() = this is TopFilter.PeopleList && this.address == account.blockPeopleList.getBlockListAddress()

    fun TopFilter.wantsToSeeNegativeStuff() = isMuteList() || isBlockList()

    override fun showHiddenKey(): Boolean = followList().wantsToSeeNegativeStuff()

    override fun loadTop(): List<Note> = capped(feed())

    override fun feed(): List<Note> {
        val params = buildFilterParams(account)

        val notes =
            LocalCache.addressables.filterIntoSet(ClassifiedsEvent.KIND) { _, it ->
                val noteEvent = it.event
                noteEvent is ClassifiedsEvent && noteEvent.isForBrowsing() && params.match(noteEvent, it.relays)
            }

        return sort(notes)
    }

    override fun applyFilter(newItems: Set<Note>): Set<Note> = innerApplyFilter(newItems)

    fun buildFilterParams(account: Account): FilterByListParams =
        FilterByListParams.create(
            account.liveProductsFollowLists.value,
            account.hiddenUsers.flow.value,
        )

    private fun innerApplyFilter(collection: Collection<Note>): Set<Note> {
        val params = buildFilterParams(account)

        return collection.filterTo(HashSet()) {
            val noteEvent = it.event
            noteEvent is ClassifiedsEvent && noteEvent.isForBrowsing() && params.match(noteEvent, it.relays)
        }
    }

    private fun ClassifiedsEvent.isForBrowsing() = isListable() && !isHidden()

    /** The additive merge only ever adds: a listing its seller has just hidden leaves here. */
    override fun updateListWith(
        oldList: List<Note>,
        newItems: Set<Note>,
    ): List<Note> {
        // Bundles of every other kind come here too, several times a second.
        if (newItems.none { it.event is ClassifiedsEvent }) return oldList

        fun Note.isKept() = (event as? ClassifiedsEvent)?.isForBrowsing() == true
        val kept = if (oldList.all { it.isKept() }) oldList else oldList.filter { it.isKept() }
        val added = applyFilter(newItems)
        return if (added.isEmpty()) kept else capped(sort(kept.toSet() + added))
    }

    private fun capped(sorted: List<Note>): List<Note> {
        if (sorted.size <= limit()) return sorted
        val older = sorted.subList(limit(), sorted.size)
        val wanted = older.filterTo(HashSet()) { note -> (note.event as? ClassifiedsEvent)?.let { isWanted(it) } == true }
        // A variation is shown as its product, which nothing else holds in the cache.
        val products = wanted.mapNotNullTo(HashSet()) { it.parentAddress() }
        val kept = older.filter { it in wanted || (it as? AddressableNote)?.address in products }
        if (kept.size < older.size) hasLetGo = true
        return sorted.subList(0, limit()) + kept
    }

    override fun sort(items: Set<Note>): List<Note> = items.sortedByDefaultFeedOrder()
}
