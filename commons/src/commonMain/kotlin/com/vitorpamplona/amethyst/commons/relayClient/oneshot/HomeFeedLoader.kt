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

import com.vitorpamplona.amethyst.commons.feeds.FilterByListParams
import com.vitorpamplona.amethyst.commons.feeds.sortedByDefaultFeedOrder
import com.vitorpamplona.amethyst.commons.home.dal.HomeConversationsFeedFilter
import com.vitorpamplona.amethyst.commons.home.dal.HomeNewThreadFeedFilter
import com.vitorpamplona.amethyst.commons.model.HomeFeedType
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.filterIntoSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenUsersState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.followSets.FollowSetDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteList.MuteListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.allFollows.AllFollowsByOutboxTopNavFilter
import com.vitorpamplona.amethyst.commons.relayClient.home.nip65Follows.filterHomePostsByAllFollows
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.groupByRelay
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.mutedUsersAndWords
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.MuteTag
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Loads the Home feed of the people someone follows over a [OneShotRelayAccess], with the
 * Home screen's own code, as [ThreadLoader] does for a thread:
 *
 *  - where and what to ask is the screen's outbox model: [AllFollowsByOutboxTopNavFilter]
 *    groups the follows by their NIP-65 write relays and [filterHomePostsByAllFollows] writes
 *    the per-relay filters (new threads, replies, and the low-volume kinds' legs);
 *  - which notes show is [HomeNewThreadFeedFilter.accepts] (new threads, one card per reposted
 *    note) and [HomeConversationsFeedFilter.accepts] (replies), under the same
 *    [FilterByListParams]: the follow list and the hidden users ([hiddenUsers], the mute and
 *    block lists as [HiddenUsersState] reads them).
 *
 * The store answers first, then the relays; one round, since Home asks no follow-up.
 */
class HomeFeedLoader(
    private val access: OneShotRelayAccess,
    private val timeoutMs: Long = 8_000,
) {
    val notes = OneShotNoteCache(access, timeoutMs)

    class LoadedFeed(
        /** Home's "New threads" tab, newest first. */
        val threads: List<Note>,
        /** Home's "Conversations" tab, newest first. */
        val conversations: List<Note>,
        val queriedRelays: Set<NormalizedRelayUrl>,
    )

    /**
     * What [viewer]'s mute list (kind 10000) and block list (the `mute` follow set) hide, their
     * private parts decrypted by [signer] when it can (a read-only login sees the public part).
     * The store's copies first, else the ones [viewer]'s outbox serves.
     */
    suspend fun hiddenUsers(
        viewer: HexKey,
        signer: NostrSigner?,
    ): LiveHiddenUsers {
        val muteFilter = Filter(kinds = listOf(MuteListEvent.KIND), authors = listOf(viewer), limit = 1)
        val blockAddress = FollowSetEvent.createBlockAddress(viewer)
        val blockFilter = Filter(kinds = listOf(FollowSetEvent.KIND), authors = listOf(viewer), tags = mapOf("d" to listOf(blockAddress.dTag)), limit = 1)

        var mute = access.query(muteFilter).firstOrNull() as? MuteListEvent
        var block = access.query(blockFilter).firstOrNull() as? FollowSetEvent
        if (mute == null || block == null) {
            notes.addUsers(listOf(viewer), fetchMissing = true)
            val relays =
                notes
                    .user(viewer)
                    .outboxRelays()
                    ?.toSet()
                    ?.ifEmpty { null } ?: access.bootstrapRelays()
            val wanted = listOfNotNull(muteFilter.takeIf { mute == null }, blockFilter.takeIf { block == null })
            val received = access.fetch(relays.associateWith { wanted }, timeoutMs).map { it.second }
            mute = mute ?: received.filterIsInstance<MuteListEvent>().maxByOrNull { it.createdAt }
            block = block ?: received.filterIsInstance<FollowSetEvent>().filter { it.dTag() == blockAddress.dTag }.maxByOrNull { it.createdAt }
        }

        val muteTags: List<MuteTag> =
            mute?.let { if (signer != null) MuteListDecryptionCache(signer).mutedUsersAndWords(it) else it.tags.mutedUsersAndWords() } ?: emptyList()
        val blockTags: List<MuteTag> =
            block?.let { if (signer != null) FollowSetDecryptionCache(signer).usersAndWords(it) else it.tags.mutedUsersAndWords() } ?: emptyList()
        return HiddenUsersState.liveHiddenUsers(blockList = blockTags, muteList = muteTags)
    }

    /**
     * Home for someone who follows [follows], under [hidden]: at most [limit] notes per tab, in
     * the window [since]..[until] when given.
     */
    suspend fun load(
        follows: Set<HexKey>,
        hidden: LiveHiddenUsers,
        limit: Int,
        since: Long? = null,
        until: Long? = null,
    ): LoadedFeed {
        // Their relay lists decide where Home asks for their posts.
        notes.addUsers(follows, fetchMissing = true)

        val topNav =
            AllFollowsByOutboxTopNavFilter(
                authors = follows,
                defaultRelays = MutableStateFlow(access.bootstrapRelays()),
                blockedRelays = MutableStateFlow(emptySet()),
            )
        val filters =
            filterHomePostsByAllFollows(topNav.startValue(notes.cache), null, since, since).map {
                if (until == null) it else RelayBasedFilter(it.relay, it.filter.copy(until = until))
            }

        // The store first (once per distinct filter), then the relays.
        val local = filters.distinctBy { it.filter.toJson() }.flatMap { access.query(it.filter) }
        notes.addAll(local.map { null to it })
        notes.addAll(access.fetch(filters.groupByRelay(), timeoutMs))

        val params = FilterByListParams.create(topNav, hidden)
        val disabledKinds = HomeFeedType.disabledKinds(HomeFeedType.DEFAULT_ENABLED)
        val inWindow = { note: Note -> note.event?.createdAt?.let { (since == null || it >= since) && (until == null || it <= until) } == true }

        val latestRsvps = lazy(LazyThreadSafetyMode.NONE) { HomeNewThreadFeedFilter.rsvpAnswers(notes.cache) }
        val acceptsThread = { note: Note -> inWindow(note) && HomeNewThreadFeedFilter.accepts(note, params, disabledKinds, latestRsvps) }
        val threads =
            notes.cache.notes.filterIntoSet { _, note -> (note.event?.kind ?: 99999) < 10000 && acceptsThread(note) } +
                notes.cache.addressables.filterIntoSet(kinds = HomeNewThreadFeedFilter.ADDRESSABLE_KINDS) { _, note -> acceptsThread(note) }
        val conversations = notes.cache.notes.filterIntoSet { _, note -> inWindow(note) && HomeConversationsFeedFilter.accepts(note, params, disabledKinds) }

        return LoadedFeed(
            threads = HomeNewThreadFeedFilter.sortThreads(threads).take(limit),
            conversations = conversations.sortedByDefaultFeedOrder().take(limit),
            queriedRelays = filters.mapTo(mutableSetOf()) { it.relay },
        )
    }
}
