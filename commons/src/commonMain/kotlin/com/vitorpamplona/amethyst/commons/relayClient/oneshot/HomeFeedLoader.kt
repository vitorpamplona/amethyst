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
import com.vitorpamplona.amethyst.commons.model.serverList.MergedFollowListsState.AllFollows
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.IFeedTopNavFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.IFeedTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.allFollows.AllFollowsByOutboxTopNavFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.allFollows.AllFollowsByProxyTopNavFilter
import com.vitorpamplona.amethyst.commons.relayClient.home.nip65Follows.homeFeedFilters
import com.vitorpamplona.amethyst.commons.relayClient.home.nip65Follows.removeDisabledHomeKinds
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.groupByRelay
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Loads the Home feed of the people someone follows over a [OneShotRelayAccess], with the
 * Home screen's own code, as [ThreadLoader] does for a thread:
 *
 *  - who and what Home follows is the account's [AllFollows] (`Account.allFollows`: the kind 3
 *    list, follow sets, starter packs, followed hashtags, geohashes and communities), or just a
 *    set of people;
 *  - where and what to ask is the screen's outbox model: [AllFollowsByOutboxTopNavFilter]
 *    groups the follows by their NIP-65 write relays (and communities by their relays) and
 *    [homeFeedFilters] writes the per-relay filters (new threads, replies, and the
 *    low-volume kinds' legs); with proxy relays, [AllFollowsByProxyTopNavFilter] asks only them;
 *  - which notes show is [HomeNewThreadFeedFilter.accepts] (new threads, one card per reposted
 *    note) and [HomeConversationsFeedFilter.accepts] (replies), under the same
 *    [FilterByListParams]: the follow list and the hidden users (the account's
 *    `hiddenUsers` state, or [hiddenUsers]: the mute and block lists as [HiddenUsersState]
 *    reads them).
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

    /** [loadHiddenUsers] for [viewer]: who and what Home leaves out. */
    suspend fun hiddenUsers(
        viewer: HexKey,
        signer: NostrSigner?,
    ): LiveHiddenUsers = loadHiddenUsers(access, notes, viewer, signer, timeoutMs)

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
    ): LoadedFeed = load(AllFollows(authors = follows), hidden, limit, since, until)

    /**
     * Home for [follows], everything an account follows ([com.vitorpamplona.amethyst.commons.model.Account.allFollows]),
     * as the app's All Follows feed reads it ([com.vitorpamplona.amethyst.commons.model.topNavFeeds.allFollows.AllFollowsFeedFlow]):
     * the outbox model, minus [blockedRelays], or only the account's [proxyRelays] when it has some.
     */
    suspend fun load(
        follows: AllFollows,
        hidden: LiveHiddenUsers,
        limit: Int,
        since: Long? = null,
        until: Long? = null,
        blockedRelays: Set<NormalizedRelayUrl> = emptySet(),
        proxyRelays: Set<NormalizedRelayUrl> = emptySet(),
        enabledTypes: Set<HomeFeedType> = HomeFeedType.DEFAULT_ENABLED,
    ): LoadedFeed {
        // Their relay lists decide where Home asks for their posts, the definitions where a community's are.
        notes.addUsers(follows.authors, fetchMissing = true)
        addCommunities(follows.communities)

        // A follow with no usable relay list is looked for on the bootstrap set, which stands
        // in for the app's event-finder relays.
        val bootstrap = access.bootstrapRelays()
        val outboxModel =
            if (proxyRelays.isEmpty()) {
                AllFollowsByOutboxTopNavFilter(
                    authors = follows.authors,
                    hashtags = follows.hashtags,
                    geotags = follows.geotags,
                    communities = follows.communities,
                    defaultRelays = MutableStateFlow(bootstrap),
                    blockedRelays = MutableStateFlow(blockedRelays),
                    fallbackRelays = bootstrap,
                )
            } else {
                null
            }
        val proxied =
            if (outboxModel == null) {
                AllFollowsByProxyTopNavFilter(
                    authors = follows.authors,
                    hashtags = follows.hashtags,
                    geotags = follows.geotags,
                    communities = follows.communities,
                    proxyRelays = proxyRelays,
                )
            } else {
                null
            }
        val topNav: IFeedTopNavFilter = outboxModel ?: proxied!!
        val perRelay = outboxModel?.startValue(notes.cache) ?: proxied!!.startValue(notes.cache)
        return load(topNav, perRelay, hidden, limit, since, until, enabledTypes)
    }

    /**
     * Home under any other top-bar [selection] (global, one relay, a hashtag, a place, a list of
     * people, a community…), asking what the screen asks for it ([homeFeedFilters]).
     */
    suspend fun load(
        selection: IFeedTopNavFilter,
        hidden: LiveHiddenUsers,
        limit: Int,
        since: Long? = null,
        until: Long? = null,
        enabledTypes: Set<HomeFeedType> = HomeFeedType.DEFAULT_ENABLED,
    ): LoadedFeed {
        notes.addUsers(selection.outboxAuthors(), fetchMissing = true)
        return load(selection, selection.startValue(notes.cache), hidden, limit, since, until, enabledTypes)
    }

    private suspend fun load(
        topNav: IFeedTopNavFilter,
        perRelay: IFeedTopNavPerRelayFilterSet,
        hidden: LiveHiddenUsers,
        limit: Int,
        since: Long?,
        until: Long?,
        enabledTypes: Set<HomeFeedType>,
    ): LoadedFeed {
        val disabledKinds = HomeFeedType.disabledKinds(enabledTypes)
        val filters =
            homeFeedFilters(perRelay, null, since, since).removeDisabledHomeKinds(disabledKinds).map {
                if (until == null) it else RelayBasedFilter(it.relay, it.filter.copy(until = until))
            }

        // The store first (once per distinct filter), then the relays.
        val local = filters.distinctBy { it.filter.toJson() }.flatMap { access.query(it.filter) }
        notes.addAll(local.map { null to it })
        notes.addAll(access.fetch(filters.groupByRelay(), timeoutMs))

        val params = FilterByListParams.create(topNav, hidden)
        // What the app's feed card draws as nothing (`isPostHidden`): hidden authors, threads and words.
        val inWindow = { note: Note -> note.event?.createdAt?.let { (since == null || it >= since) && (until == null || it <= until) } == true && !note.isHiddenFor(hidden) }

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

    /** The definitions of [communities] (`34550:<pubkey>:<d>`): the store's, else the bootstrap set's. */
    private suspend fun addCommunities(communities: Set<String>) {
        val addresses = communities.mapNotNull { Address.parse(it) }.filter { it.kind == CommunityDefinitionEvent.KIND }
        if (addresses.isEmpty()) return

        fun filtersFor(wanted: List<Address>) =
            wanted.groupBy { it.pubKeyHex }.map { (author, list) ->
                Filter(kinds = listOf(CommunityDefinitionEvent.KIND), authors = listOf(author), tags = mapOf("d" to list.map { it.dTag }))
            }
        val stored = filtersFor(addresses).flatMap { access.query(it) }
        notes.addAll(stored.map { null to it })
        val found = stored.mapNotNullTo(mutableSetOf()) { (it as? AddressableEvent)?.address() }
        val missing = addresses.filter { it !in found }
        if (missing.isNotEmpty()) {
            notes.addAll(access.fetch(access.bootstrapRelays().associateWith { filtersFor(missing) }, timeoutMs))
        }
    }
}
