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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.amethyst.commons.defaults.DefaultSearchRelayList
import com.vitorpamplona.amethyst.commons.search.QueryParser
import com.vitorpamplona.amethyst.commons.search.RenderableKinds
import com.vitorpamplona.amethyst.commons.search.SearchPipeline
import com.vitorpamplona.amethyst.commons.search.SearchQuery
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip50Search.SearchRelayListEvent

/**
 * Pure NIP-50 search-filter assembly + search-relay resolution.
 *
 * Builds [Filter]s and picks relays — caller drives subscription / drain.
 * Non-UI callers should layer the following on top to match Amethyst's
 * in-app search behavior:
 *
 *  * **Drain / subscribe.** A function-call API (amy `search`, Gemini App
 *    Functions) usually wants `client.subscribe(...)` until every relay
 *    sends EOSE or a short timeout elapses, then unsubscribe. The Amethyst
 *    foreground UI uses a live subscription instead — it stays open as the
 *    user types.
 *  * **Dedup.** Profile search dedups by `pubKey` (multiple kind:0 events
 *    per author); note search dedups by event id. Both pick the freshest
 *    revision via `sortedByDescending { createdAt }.distinctBy { … }`.
 *  * **Pseudo-kind filtering.** Negated terms and the `kind:reply` /
 *    `kind:media` pseudo-kinds can't be asked of a relay: run [keep] over
 *    what the drain returned.
 *  * **Debounce.** Interactive callers should debounce input. The
 *    Amethyst UI uses 300 ms before issuing a new subscription; one-shot
 *    callers (amy, App Functions) skip this.
 */
object SearchActions {
    /**
     * Build a NIP-50 filter for searching kind:0 profile metadata.
     *
     * Returns null for a blank [query] — callers should treat as "no
     * results" rather than issuing an unconstrained search that most
     * relays would reject anyway.
     */
    fun searchProfilesFilter(
        query: String,
        limit: Int = 20,
    ): Filter? {
        val q = query.trim()
        if (q.isEmpty()) return null
        return Filter(
            kinds = listOf(MetadataEvent.KIND),
            search = q,
            limit = limit,
        )
    }

    /**
     * The NIP-50 REQs a note search sends: the app's search, the one the search screen runs
     * (`searchPostsByText`), amy's `search note` and the AppFunctions adapter all build theirs
     * here. [query] is parsed by [QueryParser] first: `from:`, `to:`, `since:`, `#tag`,
     * `kind:` and the other chips become NIP-01 filter fields and only the leftover text travels
     * as `search`. A query naming its own `kind:` asks that window; otherwise [kinds] does, and
     * with no [kinds] every kind Amethyst can render ([RenderableKinds]), asked in groups of
     * at most [RenderableKinds.MAX_KINDS_PER_FILTER] (most relays refuse longer kind lists).
     *
     * [since] and [until] narrow every filter further. Empty for a blank query or one that
     * can express nothing (an unresolved `from:name` alone).
     *
     * Apply [keep] to what comes back: negations and the `kind:reply` / `kind:media`
     * pseudo-kinds can only be applied client-side.
     */
    fun searchNotesFilters(
        query: String,
        kinds: List<Int>? = null,
        limit: Int = 100,
        since: Long? = null,
        until: Long? = null,
    ): List<Filter> = searchNotesFilters(QueryParser.parse(query), kinds, limit, since, until)

    /** [searchNotesFilters] for an already parsed [query]. */
    fun searchNotesFilters(
        query: SearchQuery,
        kinds: List<Int>? = null,
        limit: Int = 100,
        since: Long? = null,
        until: Long? = null,
    ): List<Filter> {
        if (query.isEmpty) return emptyList()
        // One group when the query or the caller names the window — SearchPipeline.filters lets a
        // `kind:` win over the caller's, so splitting here would ask for a narrowing it rejects.
        val kindGroups: List<List<Int>?> = if (query.kinds.isNotEmpty() || kinds != null) listOf(kinds) else RenderableKinds.GROUPS
        // Each group's union repeats its window-free arms (a room's metadata, its chat), so the
        // same filter would ride the REQ once per group; a Buzz relay refuses a REQ past 10 filters.
        return kindGroups
            .flatMap { group ->
                SearchPipeline.filters(query, group, limit).map { filter ->
                    if (since == null && until == null) {
                        filter
                    } else {
                        filter.copy(
                            since = listOfNotNull(filter.since, since).maxOrNull(),
                            until = listOfNotNull(filter.until, until).minOrNull(),
                        )
                    }
                }
            }.distinctBy { it.toJson() }
    }

    /**
     * What of [events] the search shows: the parts of [query] no relay can be asked
     * (negated terms, `kind:reply`, `kind:media`), and only the kinds it asked for.
     */
    fun keep(
        events: List<Event>,
        query: SearchQuery,
        kinds: List<Int>? = null,
    ): List<Event> {
        val window = query.kinds.takeIf { it.isNotEmpty() }?.toSet() ?: kinds?.toSet() ?: RenderableKinds.ALL.toSet()
        return SearchPipeline.keep(events.filter { it.kind in window }, query) { it }
    }

    /**
     * Pick the relay set to query for NIP-50 search.
     *
     * Strategy: when [currentList] (the user's kind:10007 search-relay
     * list) is present, use its public + decrypted-private relays.
     * Otherwise fall back to [fallback] (defaults to Amethyst's curated
     * [DefaultSearchRelayList] — the same set the Android UI uses when
     * the user hasn't configured their own).
     *
     * [signer] is only consulted when [currentList] is non-null and has
     * private (NIP-44 encrypted) relay entries; an internal/local signer
     * is fine, a NIP-46/NIP-55 signer will cost a round-trip.
     */
    suspend fun resolveSearchRelays(
        signer: NostrSigner,
        currentList: SearchRelayListEvent?,
        fallback: Collection<NormalizedRelayUrl> = DefaultSearchRelayList,
    ): Set<NormalizedRelayUrl> {
        if (currentList == null) return fallback.toSet()
        val combined = currentList.relays(signer)
        return if (combined.isEmpty()) fallback.toSet() else combined.toSet()
    }
}
