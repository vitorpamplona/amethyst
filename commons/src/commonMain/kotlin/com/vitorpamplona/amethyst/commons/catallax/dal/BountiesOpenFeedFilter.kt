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
package com.vitorpamplona.amethyst.commons.catallax.dal

import com.vitorpamplona.amethyst.commons.catallax.state.CatallaxTaskState
import com.vitorpamplona.amethyst.commons.feeds.AdditiveFeedFilter
import com.vitorpamplona.amethyst.commons.feeds.FilterByListParams
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.filterIntoSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.quartz.catallax.conclusion.CatallaxTaskConclusionEvent
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent

/** How the Open tab orders bounties: what a worker scans by. */
enum class BountiesSort {
    NEWEST,
    REWARD,
    DEADLINE,
}

/**
 * Open Catallax task proposals the reader's Bounties top-nav filter admits, newest first.
 *
 * Kind 33401 is shared with other protocols, so a note counts only when it parsed as a
 * [CatallaxTaskEvent]. "Open" is read off [CatallaxTaskState], not only the task's own status:
 * a task its arbiter concluded is gone from here even if the patron never updated it. A task is
 * one card, the patron's, however many of its versions the arbiter and the worker signed.
 */
class BountiesOpenFeedFilter(
    val account: Account,
) : AdditiveFeedFilter<Note>() {
    /** Set by the screen; part of [feedKey], so a change rebuilds the list in the new order. */
    var sortBy: BountiesSort = BountiesSort.NEWEST

    override fun feedKey(): String = account.userProfile().pubkeyHex + "-bounties-open-" + followList().code + "-" + sortBy.name

    override fun limit() = 400

    fun followList(): TopFilter = account.settings.defaultBountiesFollowList.value

    fun TopFilter.isMuteList() = this is TopFilter.MuteList

    fun TopFilter.isBlockList() = this is TopFilter.PeopleList && this.address == account.blockPeopleList.getBlockListAddress()

    fun TopFilter.wantsToSeeNegativeStuff() = isMuteList() || isBlockList()

    override fun showHiddenKey(): Boolean = followList().wantsToSeeNegativeStuff()

    fun buildFilterParams(account: Account): FilterByListParams =
        FilterByListParams.create(
            account.liveBountiesFollowLists.value,
            account.hiddenUsers.flow.value,
        )

    private fun acceptable(
        note: Note,
        params: FilterByListParams,
    ): Boolean {
        val noteEvent = note.event
        return noteEvent is CatallaxTaskEvent && CatallaxTaskState.isCard(note) && params.match(noteEvent, note.relays) && CatallaxTaskState.of(note)?.isOpen == true
    }

    override fun feed(): List<Note> {
        val params = buildFilterParams(account)
        return sort(LocalCache.addressables.filterIntoSet(CatallaxTaskEvent.KIND) { _, it -> acceptable(it, params) })
    }

    override fun applyFilter(newItems: Set<Note>): Set<Note> {
        val params = buildFilterParams(account)
        return newItems.filterTo(HashSet()) { acceptable(it, params) }
    }

    /**
     * New items only add, but a conclusion (or a task's next version) can close a task already
     * shown: when one arrives, the list is checked again and closed tasks drop out.
     */
    override fun updateListWith(
        oldList: List<Note>,
        newItems: Set<Note>,
    ): List<Note> {
        val merged = super.updateListWith(oldList, newItems)
        // A copy the arbiter or the worker signed can close the patron's card, or stand in for it.
        val mayClose = newItems.any { it.event is CatallaxTaskConclusionEvent || it.event is CatallaxTaskEvent }
        return if (mayClose) merged.filter { CatallaxTaskState.isCard(it) && CatallaxTaskState.of(it)?.isOpen == true } else merged
    }

    override fun sort(items: Set<Note>): List<Note> {
        val newest = compareByDescending<Note> { it.createdAt() }.thenBy { it.idHex }
        val order =
            when (sortBy) {
                BountiesSort.NEWEST -> newest

                BountiesSort.REWARD -> compareByDescending<Note> { (it.event as? CatallaxTaskEvent)?.amountInSats() ?: 0L }.then(newest)

                // Bounties without a deadline go last; the soonest of the rest first.
                BountiesSort.DEADLINE -> compareBy<Note> { (it.event as? CatallaxTaskEvent)?.deadline() ?: Long.MAX_VALUE }.then(newest)
            }
        return items.sortedWith(order)
    }
}
