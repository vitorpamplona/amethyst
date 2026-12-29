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

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.filterIntoSet
import com.vitorpamplona.amethyst.commons.model.nip28PublicChats.PublicChatChannel
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.global.GlobalTopNavPerRelayFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.global.GlobalTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.relayClient.discover.nip28Chats.filterPublicChatsAuthors
import com.vitorpamplona.amethyst.commons.relayClient.discover.nip28Chats.filterPublicChatsByHashtag
import com.vitorpamplona.amethyst.commons.relayClient.discover.nip28Chats.filterPublicChatsGlobal
import com.vitorpamplona.amethyst.commons.relayClient.discover.nip72Communities.filterCommunitiesAuthors
import com.vitorpamplona.amethyst.commons.relayClient.discover.nip72Communities.filterCommunitiesByHashtag
import com.vitorpamplona.amethyst.commons.relayClient.discover.nip72Communities.filterCommunitiesGlobal
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.groupByRelay
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelCreateEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelMetadataEvent
import com.vitorpamplona.quartz.nip72ModCommunities.approval.CommunityPostApprovalEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent

/**
 * The Public chats and Communities discovery screens over a [OneShotRelayAccess]: the screens' own
 * per-relay filters (everyone's, some authors', or a hashtag's), then the channels and communities
 * they name, most recently active first as the screens order them.
 */
class ChannelDiscoveryLoader(
    private val access: OneShotRelayAccess,
    private val timeoutMs: Long = 8_000,
) {
    val notes = OneShotNoteCache(access, timeoutMs)

    /** Whose channels to look for: everyone's, [Authors]', or the ones tagged with a [Hashtag]. */
    sealed interface Scope {
        data object Everyone : Scope

        class Authors(
            val pubKeys: Set<HexKey>,
        ) : Scope

        class Hashtag(
            val tag: String,
        ) : Scope
    }

    private fun everyRelay(relays: Set<NormalizedRelayUrl>) = GlobalTopNavPerRelayFilterSet(relays.associateWith { GlobalTopNavPerRelayFilter })

    private suspend fun load(filters: List<RelayBasedFilter>) {
        notes.addAll(filters.distinctBy { it.filter.toJson() }.flatMap { access.query(it.filter) }.map { null to it })
        notes.addAll(access.fetch(filters.groupByRelay(), timeoutMs))
    }

    /** NIP-28 channels on [relays], without the ones by someone [hidden] hides. */
    suspend fun publicChats(
        relays: Set<NormalizedRelayUrl>,
        scope: Scope,
        hidden: LiveHiddenUsers?,
        limit: Int,
    ): List<PublicChatChannel> {
        load(
            when (scope) {
                Scope.Everyone -> filterPublicChatsGlobal(everyRelay(relays), null)
                is Scope.Authors -> if (scope.pubKeys.isEmpty()) emptyList() else relays.flatMap { filterPublicChatsAuthors(it, scope.pubKeys) }
                is Scope.Hashtag -> relays.flatMap { filterPublicChatsByHashtag(it, setOf(scope.tag), null) }
            },
        )
        // A message or an edit names a channel whose definition was not in the page.
        val unknown =
            notes.cache.publicChatChannels
                .values()
                .filter { it.event == null }
                .map { it.idHex }
        if (unknown.isNotEmpty()) {
            val definitions = unknown.chunked(MAX_FILTER_VALUES).map { Filter(kinds = listOf(ChannelCreateEvent.KIND), ids = it) }
            notes.addAll(definitions.flatMap { access.query(it) }.map { null to it } + access.fetch(relays.associateWith { definitions }, timeoutMs))
        }
        val shown =
            notes.cache.publicChatChannels
                .values()
                .filter { channel ->
                    val creator = channel.event?.pubKey
                    creator != null && (scope !is Scope.Authors || creator in scope.pubKeys) && (hidden == null || channel.creationEventNote?.isHiddenFor(hidden) != true)
                }.sortedWith(compareByDescending<PublicChatChannel> { it.lastNote?.createdAt() ?: 0L }.thenByDescending { it.event?.createdAt ?: 0L }.thenBy { it.idHex })
                .take(limit)
        // The page may hold a channel without its newest edit. Only the ones shown are asked for: a
        // relay caps an answer to the newest edits overall, which would leave out a quiet channel's.
        val edits = shown.map { it.idHex }.chunked(MAX_FILTER_VALUES).map { Filter(kinds = listOf(ChannelMetadataEvent.KIND), tags = mapOf("e" to it)) }
        if (edits.isNotEmpty()) notes.addAll(edits.flatMap { access.query(it) }.map { null to it } + access.fetch(relays.associateWith { edits }, timeoutMs))
        return shown
    }

    /** NIP-72 communities on [relays], without the ones by someone [hidden] hides. */
    suspend fun communities(
        relays: Set<NormalizedRelayUrl>,
        scope: Scope,
        hidden: LiveHiddenUsers?,
        limit: Int,
    ): List<AddressableNote> {
        load(
            when (scope) {
                Scope.Everyone -> filterCommunitiesGlobal(everyRelay(relays), null)
                is Scope.Authors -> if (scope.pubKeys.isEmpty()) emptyList() else relays.flatMap { filterCommunitiesAuthors(it, scope.pubKeys) }
                is Scope.Hashtag -> relays.flatMap { filterCommunitiesByHashtag(it, setOf(scope.tag), null) }
            },
        )
        // An approval names a community whose definition was not in the page.
        val approvals = notes.cache.notes.filterIntoSet { _, note -> note.event is CommunityPostApprovalEvent }
        val unknown =
            approvals
                .flatMap { (it.event as CommunityPostApprovalEvent).communityAddresses() }
                .filter { it.kind == CommunityDefinitionEvent.KIND && notes.cache.getAddressableNoteIfExists(it)?.event == null }
                .distinct()
        if (unknown.isNotEmpty()) {
            val definitions = unknown.groupBy { it.pubKeyHex }.map { (author, list) -> Filter(kinds = listOf(CommunityDefinitionEvent.KIND), authors = listOf(author), tags = mapOf("d" to list.map { it.dTag })) }
            notes.addAll(definitions.flatMap { access.query(it) }.map { null to it } + access.fetch(relays.associateWith { definitions }, timeoutMs))
        }
        val lastApproval = HashMap<String, Long>()
        approvals.forEach { note ->
            val approval = note.event as CommunityPostApprovalEvent
            approval.communityAddresses().forEach { address -> lastApproval[address.toValue()] = maxOf(lastApproval[address.toValue()] ?: 0L, approval.createdAt) }
        }
        val shown: Set<Note> =
            notes.cache.addressables.filterIntoSet(kinds = listOf(CommunityDefinitionEvent.KIND)) { _, note ->
                val event = note.event as? CommunityDefinitionEvent
                event != null && (scope !is Scope.Authors || event.pubKey in scope.pubKeys) && (hidden == null || !note.isHiddenFor(hidden))
            }
        return shown
            .filterIsInstance<AddressableNote>()
            .sortedWith(compareByDescending<AddressableNote> { lastApproval[it.idHex] ?: 0L }.thenByDescending { it.createdAt() ?: 0L }.thenBy { it.idHex })
            .take(limit)
    }
}
