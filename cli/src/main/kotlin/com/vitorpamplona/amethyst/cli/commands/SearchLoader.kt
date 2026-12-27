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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.commons.actions.SearchActions
import com.vitorpamplona.amethyst.commons.actions.SearchRanking
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.NamedUser
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ProfileLookup
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UnresolvedUser
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UserInput
import com.vitorpamplona.amethyst.commons.search.SearchQuery
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip50Search.SearchRelayListEvent
import kotlinx.collections.immutable.toImmutableList

/** One search over [ctx]'s relays, for `amy search` and `amy mcp`: commons' filters and ranking, asked once. */
internal class SearchLoader(
    private val ctx: Context,
) {
    class Found(
        val events: List<Event>,
        val asked: Set<NormalizedRelayUrl>,
        /** The relays among [asked] that did not answer, and why. */
        val errors: Map<NormalizedRelayUrl, RelayError> = emptyMap(),
    )

    /** What each relay sent, in its own order: an event several of them hold is there for each. */
    private class Drained(
        val byRelay: List<Pair<NormalizedRelayUrl, Event>>,
        val errors: Map<NormalizedRelayUrl, RelayError>,
    ) {
        val events: List<Event> get() = byRelay.map { it.second }.distinctBy { it.id }
    }

    /** The people [query] finds: the one it names by key or `name@domain`, else those whose profile matches it. */
    suspend fun users(
        query: String,
        relays: Set<NormalizedRelayUrl>,
        limit: Int,
        timeoutMs: Long,
        newestFirst: Boolean = false,
    ): Found {
        personNamed(query)?.let { user ->
            val found = ProfileLookup.find(NoteSupport.access(ctx), user, timeoutMs, relays)
            return Found(listOfNotNull(found.event), found.asked)
        }
        val filter = SearchActions.searchProfilesFilter(query, askFor(limit)) ?: return Found(emptyList(), emptySet())
        val asked = relays.ifEmpty { searchRelays() }
        val received = drain(asked, listOf(filter), timeoutMs)
        val ranked = SearchRanking.profiles(received.byRelay, query)
        return Found((if (newestFirst) ranked.sortedByDescending { it.createdAt } else ranked).take(limit), asked, received.errors)
    }

    /** What [query] finds, over [kinds] or else every kind the app renders; null when it asks for nothing. */
    suspend fun notes(
        query: SearchQuery,
        kinds: List<Int>?,
        relays: Set<NormalizedRelayUrl>,
        limit: Int,
        timeoutMs: Long,
        newestFirst: Boolean = false,
    ): Found? {
        val filters = SearchActions.searchNotesFilters(query, kinds = kinds, limit = askFor(limit)).ifEmpty { return null }
        val asked = relays.ifEmpty { authorRelays(query, timeoutMs) }.ifEmpty { searchRelays() }
        val received = drain(asked, filters, timeoutMs)
        val kept = SearchActions.keep(received.events, query, kinds)
        val ranked = if (newestFirst) kept.sortedByDescending { it.createdAt } else SearchRanking.notes(kept, query)
        return Found(ranked.take(limit), asked, received.errors)
    }

    /**
     * What [filter] finds, whatever its kinds: a search for a program, which may not be able to show
     * a kind the app does and vice versa. Best match first.
     */
    suspend fun matching(
        filter: Filter,
        timeoutMs: Long,
    ): Found {
        val query = SearchQuery(text = filter.search.orEmpty(), authors = filter.authors.orEmpty().toImmutableList())
        val asked = authorRelays(query, timeoutMs).ifEmpty { searchRelays() }
        val limit = filter.limit ?: MIN_ASKED
        val received = drain(asked, listOf(filter.copy(limit = askFor(limit))), timeoutMs)
        return Found(SearchRanking.notes(received.events, query).take(limit), asked, received.errors)
    }

    /** Null for a query that is a name to search for, or a `name@domain` nobody answers to. */
    private suspend fun personNamed(query: String): NamedUser? {
        UserInput.refusal(query)?.let { throw UnresolvedUser(it) }
        UserInput.keyOrNull(query)?.let { return it }
        val text = query.trim()
        if (text.any(Char::isWhitespace) || '@' !in text.drop(1) || '.' !in text.substringAfterLast('@')) return null
        return try {
            UserInput.resolve(text, ctx.nip05Client)
        } catch (e: UnresolvedUser) {
            System.err.println("warning: ${e.message}. Searching for the text instead")
            null
        }
    }

    private suspend fun authorRelays(
        query: SearchQuery,
        timeoutMs: Long,
    ): Set<NormalizedRelayUrl> {
        if (query.authors.isEmpty() || query.text.isBlank()) return emptySet()
        val access = NoteSupport.access(ctx)
        return SearchRanking.relaysOfAuthors(
            authors = query.authors,
            writeRelaysOf = { EventLocator.authorOutboxRelays(access, it, timeoutMs) },
            infoOf = ctx::relayInfo,
        )
    }

    private suspend fun searchRelays(): Set<NormalizedRelayUrl> = SearchActions.resolveSearchRelays(signer = ctx.signer, currentList = loadOwnSearchList())

    private suspend fun drain(
        relays: Set<NormalizedRelayUrl>,
        filters: List<Filter>,
        timeoutMs: Long,
    ): Drained {
        val result = ctx.drainResult(relays.associateWith { filters }, timeoutMs)
        val errors = relayErrorsOf(result)
        errors.forEach { (relay, error) -> System.err.println("warning: ${relay.url} ${error.describe()}") }
        return Drained(result.events, errors)
    }

    /**
     * A relay cuts its answer to the limit in an order of its own, so a small limit is asked wider:
     * the best hit has to arrive before it can be ranked first.
     */
    private fun askFor(limit: Int) = maxOf(limit, MIN_ASKED)

    /** The caller's own kind:10007 from the local store; null when amy has never seen one. */
    private suspend fun loadOwnSearchList(): SearchRelayListEvent? =
        ctx.store
            .query<Event>(Filter(authors = listOf(ctx.identity.pubKeyHex), kinds = listOf(SearchRelayListEvent.KIND), limit = 1))
            .firstOrNull() as? SearchRelayListEvent

    private companion object {
        const val MIN_ASKED = 50
    }
}
