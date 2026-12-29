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

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip72Communities.latestCommunityRules
import com.vitorpamplona.amethyst.commons.model.nip72Communities.violatesCommunityRules
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip72ModCommunities.approval.CommunityPostApprovalEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import com.vitorpamplona.quartz.nip72ModCommunities.isForCommunity
import com.vitorpamplona.quartz.nip72ModCommunities.rules.CommunityRulesValidator

/**
 * Which posts of a community its feed shows and which wait for a moderator: the rule both of the
 * community screen's tabs and `amy community feed|queue` apply to one candidate note. An approval
 * stands for the posts it approves, so a note may answer with several.
 *
 * With a [validator], posts that break the community's NIP-9B rules are in neither.
 */
class CommunityPostSelector(
    private val communityId: String,
    private val moderators: Set<HexKey>,
    private val validator: CommunityRulesValidator?,
) {
    /** A moderator's own new thread, or the ones a moderator's approval names. */
    fun approved(note: Note): List<Note>? {
        val noteEvent = note.event ?: return null
        if (!isCandidate(note) || noteEvent.pubKey !in moderators) return null

        return if (noteEvent is CommunityPostApprovalEvent) {
            note.replyTo?.filter { it.isNewThread() && passesRules(it) }
        } else {
            if (note.isNewThread() && passesRules(note)) listOf(note) else null
        }
    }

    /** Someone else's new thread no moderator has approved, or the ones a non-moderator's approval names. */
    fun pending(note: Note): List<Note>? {
        val noteEvent = note.event ?: return null
        if (!isCandidate(note) || noteEvent.pubKey in moderators) return null

        return if (noteEvent is CommunityPostApprovalEvent) {
            note.replyTo?.filter { it.isNewThread() && !wasApproved(it) && passesRules(it) }
        } else {
            if (note.isNewThread() && !wasApproved(note) && passesRules(note)) listOf(note) else null
        }
    }

    private fun isCandidate(note: Note): Boolean {
        val event = note.event
        return (event is TextNoteEvent || event is CommentEvent || event is CommunityPostApprovalEvent) && event.isForCommunity(communityId)
    }

    private fun wasApproved(note: Note): Boolean =
        note.boosts.any {
            val approvalEvent = it.event
            (approvalEvent is CommunityPostApprovalEvent || approvalEvent is RepostEvent || approvalEvent is GenericRepostEvent) &&
                approvalEvent.pubKey in moderators &&
                approvalEvent.isForCommunity(communityId)
        }

    private fun passesRules(candidate: Note): Boolean = validator == null || !violatesCommunityRules(validator, candidate)

    companion object {
        /**
         * The selector for [community] now. With [hideRulesViolations] it holds the newest NIP-9B
         * rules in [cache], so build one per read of a feed: the rules may change in between.
         */
        fun of(
            community: CommunityDefinitionEvent,
            hideRulesViolations: Boolean,
            cache: EventCache = LocalCache,
        ) = CommunityPostSelector(
            communityId = community.addressTag(),
            moderators = community.moderatorKeys().toSet(),
            validator = if (hideRulesViolations) latestCommunityRules(community, cache)?.let { CommunityRulesValidator(it) } else null,
        )
    }
}
