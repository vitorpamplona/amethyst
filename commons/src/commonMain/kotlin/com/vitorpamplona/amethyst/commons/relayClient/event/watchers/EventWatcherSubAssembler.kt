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
package com.vitorpamplona.amethyst.commons.relayClient.event.watchers

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.FilterShape
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.SingleSubEoseManager
import com.vitorpamplona.amethyst.commons.relayClient.event.EventFinderQueryState
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.concurrent.Volatile

class EventWatcherSubAssembler(
    client: INostrClient,
    allKeys: () -> Set<EventFinderQueryState>,
) : SingleSubEoseManager<EventFinderQueryState>(client, allKeys) {
    var lastNotesOnFilter = emptyList<Note>()
        private set(value) {
            field = value
            watchedById = value.associateBy { it.idHex }
            plansLock.withLock { plansByRelay = HashMap() }
        }

    // By id, made once per pass rather than on every answer.
    @Volatile
    private var watchedById = emptyMap<String, Note>()

    /**
     * Each watched note keeps its own cursors ([Note.childCursors]), because it holds the replies,
     * reactions and zaps they vouch for. They used to live here, by note id, so a note LocalCache
     * had dropped and rebuilt (after an account switch away and back, with none of its children)
     * kept the old cursor and was only asked for what came after it: jack's top note showed 5
     * replies and 36 likes instead of 119 and 424, and stayed there.
     *
     * An answer reaches a note only for filters that name it, and only when the filter asked from
     * scratch or from no later than the note's own cursor: a REQ planned for the object it replaced
     * fetched only what that one lacked.
     */
    override fun newEose(
        relay: NormalizedRelayUrl,
        time: Long,
        filters: List<Filter>?,
    ) {
        if (!filters.isNullOrEmpty()) {
            val plan = answerPlanFor(relay, filters)
            if (plan.notes.isNotEmpty()) {
                // Cut at its limit: what it names may lack older replies or reactions.
                val cut = BooleanArray(plan.live.size) { wasCut(relay, plan.live[it]) }
                plan.notes.forEachIndexed { n, note ->
                    val named = plan.filtersOf[n]
                    val own = note.childCursorsOrNull()?.since(relay, cursorSource)
                    // Every filter naming the note must count: one planned for the object it
                    // replaced, or cut, leaves the note where it was.
                    val accepted =
                        named.all { i ->
                            val since = plan.live[i].since
                            !cut[i] && (since == null || (own != null && own >= since))
                        }
                    if (accepted) note.childCursors().newEose(relay, plan.shapesOf[n], time, cursorSource)
                }
            }
        }
        super.newEose(relay, time, filters)
    }

    /**
     * Which watched notes each live filter of a request names, with each note's shapes, made once
     * per request on a relay ([filters] by identity, as the pool reports every answer to it) and
     * watched set. A live reaction under a screen of 300 notes otherwise copied every filter into a
     * new shape and every note into a new shape list, so each note's cursor merged its shapes again.
     */
    private class AnswerPlan(
        val filters: List<Filter>,
        val watched: Map<String, Note>,
        val live: List<Filter>,
        val notes: List<Note>,
        // Per note, the indices in [live] of the filters naming it, once per time it is named.
        val filtersOf: List<IntArray>,
        val shapesOf: List<List<FilterShape>>,
    )

    private val plansLock = KmpLock()

    // Dropped with each new watched set, so it never keeps notes the screen let go of.
    private var plansByRelay = HashMap<NormalizedRelayUrl, AnswerPlan>()

    private fun answerPlanFor(
        relay: NormalizedRelayUrl,
        filters: List<Filter>,
    ): AnswerPlan {
        val watched = watchedById
        plansLock.withLock {
            val known = plansByRelay[relay]
            if (known != null && known.filters === filters && known.watched === watched) return known
        }
        val live = filters.filter { it.until == null }
        // One shape per filter, shared by every note it names: a filter of 300 ids is not copied 300 times.
        val shapes = live.map { FilterShape.of(it) }
        val named = LinkedHashMap<Note, MutableList<Int>>()
        live.forEachIndexed { i, filter ->
            filter.tags?.forEach { (tag, values) ->
                if (tag !in WATCHED_TAGS) return@forEach
                values.forEach { id ->
                    val note = watched[id] ?: return@forEach
                    named.getOrPut(note) { mutableListOf() }.add(i)
                }
            }
        }
        val plan =
            AnswerPlan(
                filters = filters,
                watched = watched,
                live = live,
                notes = named.keys.toList(),
                filtersOf = named.values.map { it.toIntArray() },
                shapesOf = named.values.map { indices -> indices.map { shapes[it] } },
            )
        plansLock.withLock { if (watchedById === watched) plansByRelay[relay] = plan }
        return plan
    }

    private fun sinceByRelay(note: Note) = note.childCursorsOrNull()?.sinceByRelay(cursorSource).orEmpty()

    /**
     * Per relay, at most two sets of filters: one for the notes asked from scratch there, one for
     * those caught up there, from the oldest of their cursors on that relay ([WatchedPerRelay]). A
     * set is at most 5 filters for event notes (4, and 1 for git items) plus 6 for addressables (5,
     * and 1 for magazines), so a feed of plain notes asks a relay for 4 or 8 however many are on
     * screen, and a screen of every kind at most 22 before new versions. The new versions of the
     * addressables add the loader's filters there, one per kind and author, more for a long `#d`
     * list ([filterNewVersionsOfAddresses]): built once, not per set.
     *
     * From scratch first, then caught up, then new versions: a relay that keeps only the first
     * filters of a REQ serves the notes that have nothing yet.
     */
    override fun updateFilter(
        keys: List<EventFinderQueryState>,
        since: SincePerRelayMap?,
    ): List<RelayBasedFilter>? {
        if (keys.isEmpty()) {
            // Nothing is watched: let go of the last batch rather than holding it until the next.
            lastNotesOnFilter = emptyList()
            return null
        }

        lastNotesOnFilter = keys.map { it.note }

        // Attributed only when one account is watching. The notes here are whatever is rendered, not
        // anything an account owns, so with several accounts active no single one is the honest owner —
        // and splitting would re-request the same replies/zaps once per account.
        // Deduped by pubkey, not by `Account`: that class uses identity equality, so two objects for
        // the same logged-in user would look like two accounts and suppress attribution entirely.
        val soleAccountPubKey =
            keys
                .mapTo(mutableSetOf()) { it.account.userFinderPubkeyHex }
                .singleOrNull()

        val addressables = lastNotesOnFilter.filterIsInstance<AddressableNote>()
        val events = lastNotesOnFilter.filter { it !is AddressableNote }

        val accountOf = keys.associateBy({ it.note }, { it.account })
        val restrictedTo: RestrictedRelays = { it.privateGitRelays() ?: accountOf[it]?.privatelyFollowedRepositoryRelays(it.address) }

        val engagement =
            filterRepliesAndReactionsToNotes(events, ::sinceByRelay, soleAccountPubKey).orEmpty() +
                filterRepliesAndReactionsToAddresses(addressables, ::sinceByRelay, soleAccountPubKey, restrictedTo).orEmpty()

        // Stable: each builder's order holds inside a set.
        return engagement.sortedBy { it.filter.since != null } + filterNewVersionsOfAddresses(addressables, restrictedTo).orEmpty()
    }

    override fun distinct(key: EventFinderQueryState) = key.note

    companion object {
        // The tags the reply, reaction and zap filters name a watched note by: its id or address.
        private val WATCHED_TAGS = setOf("e", "E", "q", "a", "A")
    }
}
