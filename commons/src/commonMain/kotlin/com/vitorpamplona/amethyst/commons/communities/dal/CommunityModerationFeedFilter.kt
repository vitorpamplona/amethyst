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
package com.vitorpamplona.amethyst.commons.communities.dal

import com.vitorpamplona.amethyst.commons.feeds.AdditiveFeedFilter
import com.vitorpamplona.amethyst.commons.feeds.OwnedUniverseFeedFilter
import com.vitorpamplona.amethyst.commons.feeds.rebuildFeedMapping
import com.vitorpamplona.amethyst.commons.feeds.sortedByDefaultFeedOrder
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.observables.CandidateSet
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent

class CommunityModerationFeedFilter(
    val communityDefNote: AddressableNote,
    val account: Account,
    /** See [CommunityFeedFilter.hideRulesViolations]. */
    val hideRulesViolations: Boolean = false,
) : AdditiveFeedFilter<Note>(),
    OwnedUniverseFeedFilter {
    val approvedFilter = CommunityFeedFilter(communityDefNote, account, hideRulesViolations)

    val communityDefEvent = communityDefNote.event as? CommunityDefinitionEvent
    val moderators = communityDefEvent?.moderatorKeys()?.toSet() ?: emptySet()

    override fun feedKey(): String = account.userProfile().pubkeyHex + "-" + communityDefNote.idHex

    // Posts and approvals that name this community: decided by the event alone. Who posted or
    // approved, and the rules, are checked at each rebuild.
    override val universe = communityUniverse(communityDefNote.idHex)

    override var candidates: CandidateSet? = null

    /** Built per `feed()` / `applyFilter()`: the community's rules may arrive or change in between. */
    private fun selector(): CommunityPostSelector? = communityDefEvent?.let { CommunityPostSelector.of(it, hideRulesViolations) }

    override fun feed(): List<Note> {
        val selector = selector() ?: return emptyList()

        val result =
            rebuildFeedMapping("community/moderation", candidates, rows = { selector.pending(it) }) {
                LocalCache.notes.mapFlattenIntoSet { _, it ->
                    selector.pending(it)
                }
            }

        return sort(result)
    }

    override fun updateListWith(
        oldList: List<Note>,
        newItems: Set<Note>,
    ): List<Note> {
        val approved = approvedFilter.applyFilter(newItems)

        val newOldList =
            if (approved.isNotEmpty()) {
                oldList - approved
            } else {
                oldList
            }

        val newItemsToBeAdded = applyFilter(newItems)
        return if (newItemsToBeAdded.isNotEmpty()) {
            val newList = newOldList.toSet() + newItemsToBeAdded
            sort(newList).take(limit())
        } else {
            newOldList
        }
    }

    override fun applyFilter(newItems: Set<Note>): Set<Note> = innerApplyFilter(newItems)

    private fun innerApplyFilter(collection: Collection<Note>): Set<Note> {
        val selector = selector() ?: return emptySet()

        return collection
            .mapNotNull {
                selector.pending(it)
            }.flatten()
            .toSet()
    }

    override fun sort(items: Set<Note>): List<Note> = items.sortedByDefaultFeedOrder()
}
