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
import com.vitorpamplona.amethyst.commons.model.observables.IFilter
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip72ModCommunities.approval.CommunityPostApprovalEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import com.vitorpamplona.quartz.nip72ModCommunities.isForCommunity

class CommunityFeedFilter(
    val communityDefNote: AddressableNote,
    val account: Account,
    /**
     * When true, candidate events are additionally checked against the latest
     * NIP-9B `kind:34551` rules document for this community and dropped on any
     * violation. No-op when no rules document is cached. Default false preserves
     * pre-9A behaviour for any caller that constructs the filter directly.
     */
    val hideRulesViolations: Boolean = false,
) : AdditiveFeedFilter<Note>(),
    OwnedUniverseFeedFilter {
    val communityDefEvent = communityDefNote.event as? CommunityDefinitionEvent
    val moderators = communityDefEvent?.moderatorKeys()?.toSet() ?: emptySet()

    override fun feedKey(): String = account.userProfile().pubkeyHex + "-" + communityDefNote.idHex

    // Posts and approvals that name this community: decided by the event alone. Who posted or
    // approved, and the rules, are checked at each rebuild.
    override val universe = communityUniverse(communityDefNote.idHex)

    override var candidates: CandidateSet? = null

    override fun applyFilter(newItems: Set<Note>): Set<Note> = innerApplyFilter(newItems)

    /** Built per `feed()` / `applyFilter()`: the community's rules may arrive or change in between. */
    private fun selector(): CommunityPostSelector? = communityDefEvent?.let { CommunityPostSelector.of(it, hideRulesViolations) }

    override fun feed(): List<Note> {
        val selector = selector() ?: return emptyList()

        val result =
            rebuildFeedMapping("community", candidates, rows = { selector.approved(it) }) {
                LocalCache.notes.mapFlattenIntoSet { _, it ->
                    selector.approved(it)
                }
            }

        return sort(result)
    }

    private fun innerApplyFilter(collection: Collection<Note>): Set<Note> {
        val selector = selector() ?: return emptySet()

        return collection
            .mapNotNull {
                selector.approved(it)
            }.flatten()
            .toSet()
    }

    override fun sort(items: Set<Note>): List<Note> = items.sortedByDefaultFeedOrder()
}

/** Text notes, comments and approvals for the community at [communityId], whoever wrote them. */
fun communityUniverse(communityId: String) =
    IFilter { note ->
        val event = note.event
        (event is TextNoteEvent || event is CommentEvent || event is CommunityPostApprovalEvent) && event.isForCommunity(communityId)
    }
