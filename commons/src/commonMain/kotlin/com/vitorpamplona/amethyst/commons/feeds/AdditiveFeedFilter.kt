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
package com.vitorpamplona.amethyst.commons.feeds

import com.vitorpamplona.amethyst.commons.util.logTime

abstract class AdditiveFeedFilter<T> :
    FeedFilter<T>(),
    IAdditiveFeedFilter<T> {
    /**
     * The order [sort] puts items in, when [sort] is just that comparator (it groups, drops or
     * reorders nothing else). With it, a bundle of new items is sorted alone and merged into the
     * shown list, which is already in this order, instead of the whole list being sorted again.
     * Null keeps the full sort.
     */
    open fun mergeOrder(): Comparator<in T>? = null

    open fun updateListWith(
        oldList: List<T>,
        newItems: Set<T>,
    ): List<T> =
        logTime(
            debugMessage = { "${this::class.simpleName} AdditiveFeedFilter updating ${newItems.size} new items to ${it.size} items" },
        ) {
            val newItemsToBeAdded = applyFilter(newItems)
            if (newItemsToBeAdded.isNotEmpty()) {
                val order = mergeOrder()
                val merged = if (order != null) mergeIntoSorted(oldList, newItemsToBeAdded, order) else null
                merged ?: sort(oldList.toSet() + newItemsToBeAdded).take(limit())
            } else {
                oldList
            }
        }

    /**
     * [oldList] with [newItems] in their places, capped at [limit], or null when [oldList] is not
     * in [order] (a note whose date moved since it was placed): the full sort fixes that. Returns
     * [oldList] itself when nothing changes, so the caller can tell.
     */
    private fun mergeIntoSorted(
        oldList: List<T>,
        newItems: Set<T>,
        order: Comparator<in T>,
    ): List<T>? {
        for (i in 1 until oldList.size) {
            if (order.compare(oldList[i - 1], oldList[i]) > 0) return null
        }

        val limit = limit()
        // A full list that nothing new gets ahead of the last of: a relay paging back in time.
        if (oldList.size == limit && limit > 0) {
            val tail = oldList[limit - 1]
            if (newItems.all { order.compare(it, tail) >= 0 }) return oldList
        }

        // The filter's own sort: it snapshots what it sorts by, so a date that moves mid-sort
        // cannot break the sort's contract.
        val sortedNew = sort(newItems)
        val merged = ArrayList<T>(minOf(limit, oldList.size + sortedNew.size))
        var i = 0
        var j = 0
        var changed = false
        while (merged.size < limit) {
            // A new copy of a shown item takes its new place.
            while (i < oldList.size && oldList[i] in newItems) {
                i++
                changed = true
            }
            if (i >= oldList.size && j >= sortedNew.size) break
            // Ties keep the shown item first, as the full sort of the shown list followed by the new did.
            if (j >= sortedNew.size || (i < oldList.size && order.compare(oldList[i], sortedNew[j]) <= 0)) {
                merged.add(oldList[i++])
            } else {
                merged.add(sortedNew[j++])
                changed = true
            }
        }
        if (i < oldList.size) changed = true
        return if (changed) merged else oldList
    }
}
