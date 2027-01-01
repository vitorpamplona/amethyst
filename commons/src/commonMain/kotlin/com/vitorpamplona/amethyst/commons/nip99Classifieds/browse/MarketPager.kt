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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.browse

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DONE_REASON_EOSE
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile

/**
 * Goes back in time through the marketplace, a page from every relay at once. The live
 * subscription only brings the newest listings of each relay, and a listing sells for months: half
 * of what is for sale is older than a hundred days.
 */
class MarketPager(
    private val client: INostrClient,
    private val consume: (Event, NormalizedRelayUrl) -> Unit,
) {
    @Immutable
    data class State(
        val isLoading: Boolean = false,
        /** Every relay has nothing older, or doesn't answer. */
        val isExhausted: Boolean = false,
        /** Relays that did not answer, so what is shown may not be everything. */
        val silent: Set<NormalizedRelayUrl> = emptySet(),
    ) {
        /** Every relay was read to its end. With some silent there may be more, and asking again may find it. */
        val isAtEnd get() = isExhausted && silent.isEmpty()
    }

    private class Cursor(
        /** Null before the first page. */
        var until: Long? = null,
        /** [until] is a second with more listings than a page holds: it is asked for alone. */
        var isCrowded: Boolean = false,
        /** The most one page has brought, which tells a full page from the last of a second. */
        var fullest: Int = 0,
        var isDone: Boolean = false,
        var failures: Int = 0,
    ) {
        /** Done without an answer, which says nothing about what the relay has. */
        val isGivenUp get() = isDone && failures >= MAX_FAILURES
        val isRead get() = isDone && !isGivenUp

        fun forgive() {
            if (!isGivenUp) return
            isDone = false
            failures = 0
        }
    }

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()

    private val loading = Mutex()

    /** Replaced whole, never changed: it is read while a page loads. */
    @Volatile
    private var cursors: Map<String, Cursor> = emptyMap()

    /** Goes up at every [reset], for a page that was asked for before it. */
    @Volatile
    private var generation = 0

    /** Relays that were given up on are worth asking again. */
    @Volatile
    private var forgives = false

    /** What [state] is about: a page of anything else says nothing about its end. */
    @Volatile
    private var current: Set<String> = emptySet()

    /**
     * From here on [state] is about [questions], of which some may already have been read to the
     * end. With none, nothing is known until the next page. Relays given up on are asked again.
     */
    fun turnTo(questions: List<RelayBasedFilter>) {
        val known = cursors
        val asked = questions.associate { it.key() to it.relay }
        current = asked.keys
        forgives = true
        mutableState.update { state ->
            state.copy(
                isExhausted = asked.isNotEmpty() && asked.keys.all { known[it]?.isRead == true },
                silent = asked.filterKeys { (known[it]?.failures ?: 0) > 0 }.values.toSet(),
            )
        }
    }

    /** The next page asks the relays that were given up on too: the network may be back. */
    fun tryAgain() {
        forgives = true
    }

    /** Starts over: what was loaded is no longer held. */
    fun reset() {
        generation++
        cursors = emptyMap()
        mutableState.update { it.copy(isExhausted = false, silent = emptySet()) }
    }

    /**
     * The next page of every one of [questions], whose own `since`, `until` and `limit` are
     * replaced. False when there is nothing left to ask.
     */
    suspend fun loadMore(questions: List<RelayBasedFilter>): Boolean {
        val asked = questions.associateBy { it.key() }
        val keys = asked.keys
        current = keys
        return loading.withLock {
            val asOf = generation
            val known = cursors + keys.filter { it !in cursors }.associateWith { Cursor() }
            cursors = known
            if (forgives) {
                forgives = false
                keys.forEach { known.getValue(it).forgive() }
            }
            val pages =
                asked.mapNotNull { (key, question) ->
                    val cursor = known.getValue(key)
                    if (cursor.isDone) null else Page(question.relay, cursor.pageOf(question.filter), cursor)
                }
            if (pages.isEmpty()) {
                if (current == keys) mutableState.update { it.copy(isExhausted = questions.isNotEmpty() || it.isExhausted) }
                return@withLock false
            }
            mutableState.update { it.copy(isLoading = true) }
            try {
                coroutineScope { inLanes(pages).map { lane -> launch { load(lane) } }.joinAll() }
                if (asOf == generation && current == keys) {
                    val silent = asked.filterKeys { known.getValue(it).failures > 0 }.values.mapTo(HashSet()) { it.relay }
                    mutableState.update { state -> state.copy(silent = silent, isExhausted = pages.all { it.cursor.isDone }) }
                }
                true
            } finally {
                mutableState.update { it.copy(isLoading = false) }
            }
        }
    }

    /**
     * [pages] with each relay at most once in a lane. A relay doesn't say which question an event
     * answers, and one that fits two would move the wrong one's place, so each has its own request.
     */
    private fun inLanes(pages: List<Page>): List<List<Page>> {
        val perRelay = pages.groupBy { it.relay }.values
        return List(perRelay.maxOf { it.size }) { lane -> perRelay.mapNotNull { it.getOrNull(lane) } }
    }

    private suspend fun load(lane: List<Page>) {
        val found =
            client.fetchAllWithHooks(lane.associate { it.relay to listOf(it.filter) }, idleTimeoutMs = IDLE_TIMEOUT_MS) { relay, event ->
                consume(event, relay)
                true
            }
        val byRelay = found.events.groupBy({ it.first }, { it.second })
        lane.forEach { page ->
            if (found.doneReasons[page.relay] == DONE_REASON_EOSE) page.advance(byRelay[page.relay].orEmpty()) else page.fail()
        }
    }

    private fun Cursor.pageOf(question: Filter) = if (isCrowded) question.copy(since = until, until = until, limit = CROWD_SIZE) else question.copy(since = null, until = until, limit = PAGE_SIZE)

    private fun RelayBasedFilter.key() = relay.url + filter.copy(since = null, until = null, limit = null).toJson()

    private class Page(
        val relay: NormalizedRelayUrl,
        val filter: Filter,
        val cursor: Cursor,
    ) {
        fun advance(answered: List<Event>) {
            cursor.failures = 0
            // All a relay will give of a second; what is beyond its own limit can't be asked for.
            if (cursor.isCrowded) return cursor.leaveSecond()
            val oldest = answered.filter { filter.match(it) }.minOfOrNull { it.createdAt }
            // Search answers are the best matches, not a stretch of time: there is no next page.
            if (oldest == null || filter.search != null) {
                cursor.isDone = true
                return
            }
            val isFull = answered.size >= cursor.fullest
            cursor.fullest = maxOf(cursor.fullest, answered.size)
            if (oldest != cursor.until) {
                // `until` includes its own second, which this page may have cut in the middle.
                cursor.until = oldest
            } else if (isFull) {
                // Nothing but that second, and maybe not all of it.
                cursor.isCrowded = true
            } else {
                cursor.until = oldest - 1
            }
        }

        fun fail() {
            // Asking for that much at once is what it may refuse, so what it gave has to do.
            if (cursor.isCrowded) {
                cursor.leaveSecond()
            } else if (++cursor.failures >= MAX_FAILURES) {
                cursor.isDone = true
            }
        }

        private fun Cursor.leaveSecond() {
            isCrowded = false
            until = until?.minus(1)
        }
    }

    private companion object {
        const val PAGE_SIZE = 100

        /** More than any relay gives at once: one seller's tool can post hundreds of listings in a second. */
        const val CROWD_SIZE = 5_000
        const val IDLE_TIMEOUT_MS = 6_000L
        const val MAX_FAILURES = 2
    }
}
