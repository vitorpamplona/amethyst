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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
    )

    private class Cursor(
        /** Null before the first page. */
        var until: Long? = null,
        var isDone: Boolean = false,
        var failures: Int = 0,
    )

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()

    private val loading = Mutex()

    /** Replaced whole, never changed: it is read while a page loads. */
    @Volatile
    private var cursors: Map<String, Cursor> = emptyMap()

    /** Goes up at every [reset], for a page that was asked for before it. */
    @Volatile
    private var generation = 0

    /** What [state] is about: a page of anything else says nothing about its end. */
    @Volatile
    private var current: Set<String> = emptySet()

    /**
     * From here on [state] is about [questions], of which some may already have been read to the
     * end. With none, nothing is known until the next page.
     */
    fun turnTo(questions: List<RelayBasedFilter>) {
        val known = cursors
        val asked = questions.associate { it.key() to it.relay }
        current = asked.keys
        mutableState.update { state ->
            state.copy(
                isExhausted = asked.isNotEmpty() && asked.keys.all { known[it]?.isDone == true },
                silent = asked.filterKeys { (known[it]?.failures ?: 0) > 0 }.values.toSet(),
            )
        }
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
        val keys = questions.map { it.key() }
        current = keys.toSet()
        return loading.withLock {
            val asOf = generation
            val known = cursors + keys.filter { it !in cursors }.associateWith { Cursor() }
            cursors = known
            val pages =
                questions.mapIndexedNotNull { index, question ->
                    val cursor = known.getValue(keys[index])
                    if (cursor.isDone) null else Page(question.relay, question.filter.copy(since = null, until = cursor.until, limit = PAGE_SIZE), cursor)
                }
            if (pages.isEmpty()) {
                if (current == keys.toSet()) mutableState.update { it.copy(isExhausted = questions.isNotEmpty() || it.isExhausted) }
                return@withLock false
            }
            mutableState.update { it.copy(isLoading = true) }
            try {
                val found =
                    client.fetchAllWithHooks(pages.groupBy({ it.relay }, { it.filter }), idleTimeoutMs = IDLE_TIMEOUT_MS) { relay, event ->
                        consume(event, relay)
                        true
                    }
                val byRelay = found.events.groupBy({ it.first }, { it.second })
                pages.forEach { page ->
                    if (found.doneReasons[page.relay] == DONE_REASON_EOSE) {
                        page.advance(byRelay[page.relay].orEmpty())
                    } else if (++page.cursor.failures >= MAX_FAILURES) {
                        page.cursor.isDone = true
                    }
                }
                if (asOf == generation && current == keys.toSet()) {
                    val silent = pages.filter { it.cursor.failures > 0 }.mapTo(HashSet()) { it.relay }
                    mutableState.update { state -> state.copy(silent = silent, isExhausted = pages.all { it.cursor.isDone }) }
                }
                true
            } finally {
                mutableState.update { it.copy(isLoading = false) }
            }
        }
    }

    private fun RelayBasedFilter.key() = relay.url + filter.copy(since = null, until = null, limit = null).toJson()

    private class Page(
        val relay: NormalizedRelayUrl,
        val filter: Filter,
        val cursor: Cursor,
    ) {
        fun advance(answered: List<Event>) {
            cursor.failures = 0
            val oldest = answered.filter { filter.match(it) }.minOfOrNull { it.createdAt }
            // Search answers are the best matches, not a stretch of time: there is no next page.
            if (oldest == null || filter.search != null) {
                cursor.isDone = true
                return
            }
            // `until` includes its own second, which the page may have cut in the middle.
            cursor.until = if (oldest == cursor.until) oldest - 1 else oldest
        }
    }

    private companion object {
        const val PAGE_SIZE = 100
        const val IDLE_TIMEOUT_MS = 6_000L
        const val MAX_FAILURES = 2
    }
}
