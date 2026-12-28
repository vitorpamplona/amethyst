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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.amethyst.commons.communities.dal.CommunityPostSelector
import com.vitorpamplona.amethyst.commons.feeds.sortedByDefaultFeedOrder
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.nip72Communities.latestCommunityRules
import com.vitorpamplona.amethyst.commons.relayClient.communities.filterCommunityPostsFromEverybody
import com.vitorpamplona.amethyst.commons.relayClient.communities.filterCommunityPostsFromModerators
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.groupByRelay
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip72ModCommunities.approval.CommunityPostApprovalEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import com.vitorpamplona.quartz.nip72ModCommunities.rules.CommunityRulesEvent

/**
 * Loads a NIP-72 community's posts over a [OneShotRelayAccess] with the community screen's own
 * code: the relays and filters its subscription asks (the community's relays for everyone's posts,
 * the moderators' write relays for theirs and their approvals) and [CommunityPostSelector], the
 * rule its Feed and Mod queue tabs apply.
 */
class CommunityLoader(
    private val access: OneShotRelayAccess,
    private val timeoutMs: Long = 8_000,
) {
    val notes = OneShotNoteCache(access, timeoutMs)

    /** Where [community] lives: the relays it names, else where it was found ([seenOn]). */
    fun relaysOf(
        community: CommunityDefinitionEvent,
        seenOn: Collection<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl> = community.relayUrls().toSet() + seenOn

    /** The newest NIP-9B rules (kind 34551) of [community] by its owner or a moderator, or null. */
    suspend fun rules(
        community: CommunityDefinitionEvent,
        seenOn: Collection<NormalizedRelayUrl> = emptyList(),
    ): CommunityRulesEvent? {
        val filter =
            Filter(
                kinds = listOf(CommunityRulesEvent.KIND),
                authors = community.moderatorKeys().distinct().sorted(),
                tags = mapOf("a" to listOf(community.addressTag())),
                limit = 5,
            )
        notes.addAll(access.query(filter).map { null to it } + access.fetch(relaysOf(community, seenOn), filter, timeoutMs))
        return latestCommunityRules(community, notes.cache)
    }

    class LoadedCommunity(
        /** The Feed tab: moderators' posts and the ones they approved, newest first. */
        val approved: List<Note>,
        /** The Mod queue tab: posts waiting for a moderator, newest first. */
        val pending: List<Note>,
        val queriedRelays: Set<NormalizedRelayUrl>,
    )

    /** Both of [community]'s tabs without what [hidden] hides. [hideRulesViolations] also drops what breaks its rules, as the app does. */
    suspend fun load(
        community: CommunityDefinitionEvent,
        hidden: LiveHiddenUsers?,
        seenOn: Collection<NormalizedRelayUrl> = emptyList(),
        hideRulesViolations: Boolean = true,
    ): LoadedCommunity {
        notes.add(community)
        val moderators = community.moderatorKeys().toSet()
        // Their approvals are on their own write relays.
        notes.addUsers(moderators, fetchMissing = true, alsoAsk = relaysOf(community, seenOn))
        if (hideRulesViolations) rules(community, seenOn)

        val communityRelays = relaysOf(community, seenOn)
        val moderatorsOutbox = LinkedHashMap<NormalizedRelayUrl, MutableSet<HexKey>>()
        moderators.forEach { key ->
            (notes.user(key).outboxRelays().orEmpty() + communityRelays).forEach { moderatorsOutbox.getOrPut(it) { mutableSetOf() }.add(key) }
        }
        val filters: List<RelayBasedFilter> =
            moderatorsOutbox.map { (relay, authors) -> filterCommunityPostsFromModerators(relay, authors, community, null) } +
                communityRelays.map { filterCommunityPostsFromEverybody(it, community, null) }

        val stored = filters.distinctBy { it.filter.toJson() }.flatMap { access.query(it.filter) }
        val fetched = access.fetch(filters.groupByRelay(), timeoutMs)
        notes.addAll(stored.map { null to it } + fetched)
        // An approval carries the post it approves, which may be on no relay we asked. The copy is only
        // as good as its own signature: a moderator can approve a post, not write one for someone.
        val approvals = (stored + fetched.map { it.second }).filterIsInstance<CommunityPostApprovalEvent>().distinctBy { it.id }
        val copies = approvals.filter { it.pubKey in moderators }.mapNotNull { it.containedPost() }.distinctBy { it.id }
        notes.addAll(copies.filter { it.verify() }.map { null to it })

        val selector = CommunityPostSelector.of(community, hideRulesViolations, notes.cache)
        val approved = notes.cache.notes.mapFlattenIntoSet { _, note -> selector.approved(note) }
        val pending = notes.cache.notes.mapFlattenIntoSet { _, note -> selector.pending(note) }
        val shown = { note: Note -> note.event != null && (hidden == null || !note.isHiddenFor(hidden)) }
        return LoadedCommunity(
            approved = approved.filter(shown).sortedByDefaultFeedOrder(),
            pending = pending.filter { it !in approved && shown(it) }.sortedByDefaultFeedOrder(),
            queriedRelays = filters.mapTo(mutableSetOf()) { it.relay },
        )
    }
}
