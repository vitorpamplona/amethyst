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
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.serverList.MergedFollowListsState.AllFollows
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.IFeedTopNavFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.IFeedTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.allFollows.AllFollowsByOutboxTopNavFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.allFollows.AllFollowsByProxyTopNavFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.aroundMe.LocationTopNavFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.global.GlobalTopNavFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.hashtag.HashtagTopNavFilter
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.groupByRelay
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtagAlts
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Loads one of the app's list screens (calendars, geocaches, nests, polls, …) over a
 * [OneShotRelayAccess], as [HomeFeedLoader] does for Home: the screen's top-bar choice is a
 * [Scope], the screen's own `make…Filter` writes what to ask each relay, and [Loaded.shows] is the
 * app's test for what that choice lists, without what the account hides.
 *
 * The store answers first, then the relays; the caller reads the notes out of [notes].
 */
class ScopedFeedLoader(
    private val access: OneShotRelayAccess,
    private val timeoutMs: Long = 8_000,
) {
    val notes = OneShotNoteCache(access, timeoutMs)

    /** Whose events to list: the choices of the app's top bar. */
    sealed interface Scope {
        /** People, hashtags and places an account follows, or just a set of people. */
        class Follows(
            val follows: AllFollows,
        ) : Scope

        data object Global : Scope

        class Hashtag(
            val tag: String,
        ) : Scope

        class Geohash(
            val code: String,
        ) : Scope
    }

    class Loaded(
        private val params: FilterByListParams,
        private val hidden: LiveHiddenUsers,
        val queriedRelays: Set<NormalizedRelayUrl>,
    ) {
        fun shows(note: Note): Boolean {
            val event = note.event ?: return false
            return params.match(event, note.relays) && !note.isHiddenFor(hidden)
        }
    }

    /**
     * Loads what [filters] asks for in [scope]. People are asked on their own write relays, minus
     * [blockedRelays], unless [onlyRelays] says where to ask; every other scope is asked on
     * [onlyRelays], else [openRelays].
     */
    suspend fun load(
        scope: Scope,
        hidden: LiveHiddenUsers,
        openRelays: Set<NormalizedRelayUrl>,
        onlyRelays: Set<NormalizedRelayUrl> = emptySet(),
        blockedRelays: Set<NormalizedRelayUrl> = emptySet(),
        filters: (IFeedTopNavPerRelayFilterSet) -> List<RelayBasedFilter>,
    ): Loaded {
        val open = onlyRelays.ifEmpty { openRelays }
        val topNav: IFeedTopNavFilter =
            when (scope) {
                is Scope.Follows -> followsFilter(scope.follows, onlyRelays, blockedRelays)
                Scope.Global -> GlobalTopNavFilter(MutableStateFlow(open), MutableStateFlow(emptySet()), MutableStateFlow(emptySet()))
                is Scope.Hashtag -> HashtagTopNavFilter(hashtagAlts(scope.tag).toSet(), open)
                is Scope.Geohash -> LocationTopNavFilter(setOf(scope.code), open)
            }
        val asked = filters(topNav.startValue(notes.cache))

        val local = asked.distinctBy { it.filter.toJson() }.flatMap { access.query(it.filter) }
        notes.addAll(local.map { null to it })
        notes.addAll(access.fetch(asked.groupByRelay(), timeoutMs))

        return Loaded(FilterByListParams.create(topNav, hidden), hidden, asked.mapTo(mutableSetOf()) { it.relay })
    }

    private suspend fun followsFilter(
        follows: AllFollows,
        onlyRelays: Set<NormalizedRelayUrl>,
        blockedRelays: Set<NormalizedRelayUrl>,
    ): IFeedTopNavFilter {
        if (onlyRelays.isNotEmpty()) {
            return AllFollowsByProxyTopNavFilter(
                authors = follows.authors,
                hashtags = follows.hashtags,
                geotags = follows.geotags,
                communities = follows.communities,
                proxyRelays = onlyRelays,
            )
        }
        // Their relay lists decide where they are asked; a follow without one is looked for on the
        // bootstrap set, which stands in for the app's event-finder relays.
        notes.addUsers(follows.authors, fetchMissing = true)
        val bootstrap = access.bootstrapRelays()
        return AllFollowsByOutboxTopNavFilter(
            authors = follows.authors,
            hashtags = follows.hashtags,
            geotags = follows.geotags,
            communities = follows.communities,
            defaultRelays = MutableStateFlow(bootstrap),
            blockedRelays = MutableStateFlow(blockedRelays),
            fallbackRelays = bootstrap,
        )
    }
}
