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
package com.vitorpamplona.amethyst.commons.notifications

import com.vitorpamplona.amethyst.commons.feeds.AdditiveFeedFilter
import com.vitorpamplona.amethyst.commons.feeds.DatedNote
import com.vitorpamplona.amethyst.commons.feeds.NewestFirstFeed
import com.vitorpamplona.amethyst.commons.feeds.NewestFirstNotes
import com.vitorpamplona.amethyst.commons.feeds.sortedByDefaultFeedOrder
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A card feed that reads its notes newest first and stops when the list is full. */
class CardFeedNewestFirstTest {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @AfterTest
    fun tearDown() = scope.cancel()

    private class LazyFilter(
        @Volatile var all: List<Note>,
        val cap: Int,
    ) : AdditiveFeedFilter<Note>(),
        NewestFirstFeed {
        val checked = AtomicInteger()
        val walks = AtomicInteger()

        @Volatile var key: Any = "cards"

        override fun feedKey(): Any = key

        override fun limit() = cap

        override fun feed(): List<Note> = error("the whole feed was read")

        override fun newestFirst(): NewestFirstNotes {
            walks.incrementAndGet()
            return NewestFirstNotes(
                emptyList(),
                sort(all.toSet()).asSequence().map {
                    checked.incrementAndGet()
                    DatedNote(it, it.createdAt()!!)
                },
            )
        }

        override fun applyFilter(newItems: Set<Note>): Set<Note> = newItems

        override fun sort(items: Set<Note>): List<Note> = items.sortedByDefaultFeedOrder()
    }

    /** Ten mentions a day, a minute apart; [i] 0 is the newest. */
    private fun mention(i: Int) =
        Note("%064x".format(i + 2)).also {
            it.event = TextNoteEvent(it.idHex, "a".repeat(64), START - (i / 10) * 86_400L - (i % 10) * 60L, emptyArray(), "hi", "")
        }

    private val mentions = (0 until 400).map(::mention)

    private fun waitUntil(
        what: String,
        done: () -> Boolean,
    ) {
        val end = System.currentTimeMillis() + 5_000
        while (!done()) {
            if (System.currentTimeMillis() > end) error("timed out waiting for $what")
            Thread.sleep(5)
        }
    }

    private fun CardFeedContentState.ids() = visibleNotes().map { it.id() }

    private fun built(filter: LazyFilter): CardFeedContentState {
        val state = CardFeedContentState(filter, scope)
        state.invalidateData()
        waitUntil("the first build") { state.visibleNotes().isNotEmpty() }
        return state
    }

    /** Runs a refresh that does not clear, past the bundler's 1 s pause, and waits for it to end. */
    private fun refresh(
        state: CardFeedContentState,
        filter: LazyFilter,
    ) {
        val before = filter.walks.get()
        state.refresh()
        waitUntil("the refresh") { filter.walks.get() > before && !state.isRefreshing.value }
    }

    @Test
    fun aFullListLeavesTheOlderNotesUnread() {
        val filter = LazyFilter(mentions, cap = 50)
        val state = built(filter)

        assertEquals(mentions.take(50).map { it.idHex }, state.ids())
        assertTrue(filter.checked.get() < 80, "read ${filter.checked.get()} notes for 50 cards")
    }

    @Test
    fun aRefreshOfATrimmedListBringsNoOlderNotesBack() {
        val filter = LazyFilter(mentions, cap = 50)
        val state = built(filter)
        state.trimToSize(20)

        refresh(state, filter)
        assertEquals(mentions.take(20).map { it.idHex }, state.ids(), "older notes came back under a hole")

        // What is really new still comes in.
        val fresh = mention(-1).also { it.event = TextNoteEvent(it.idHex, "a".repeat(64), START + 60, emptyArray(), "new", "") }
        filter.all = mentions + fresh
        refresh(state, filter)
        assertEquals(listOf(fresh.idHex) + mentions.take(20).map { it.idHex }, state.ids())
    }

    @Test
    fun anOldNoteSeenAgainDoesNotJoinATrimmedList() {
        val filter = LazyFilter(mentions, cap = 50)
        val state = built(filter)
        state.trimToSize(20)

        // The new one tells when the live update has run.
        val fresh = mention(-1).also { it.event = TextNoteEvent(it.idHex, "a".repeat(64), START + 60, emptyArray(), "new", "") }
        state.updateFeedWith(setOf(mentions[300], fresh))
        waitUntil("the live update") { fresh.idHex in state.ids() }
        assertEquals(listOf(fresh.idHex) + mentions.take(20).map { it.idHex }, state.ids())
    }

    @Test
    fun aRefreshAfterTheListChangedShowsOnlyTheNewList() {
        val filter = LazyFilter(mentions, cap = 50)
        val state = built(filter)

        // Another list was picked, and a refresh gets there before the screen's checkKeys does.
        filter.all = mentions.drop(200)
        filter.key = "another list"
        refresh(state, filter)
        assertEquals(mentions.drop(200).take(50).map { it.idHex }, state.ids())
    }

    @Test
    fun aDeletedNoteLetsTheNextOlderOneIn() {
        val filter = LazyFilter(mentions, cap = 50)
        val state = built(filter)

        filter.all = mentions - mentions[3]
        state.deleteFromFeed(setOf(mentions[3]))
        val expected = (mentions - mentions[3]).take(50).map { it.idHex }
        waitUntil("the rebuild") { state.ids() == expected }
    }

    @Test
    fun aShortFeedTakesOlderNotesAsTheyLoad() {
        val filter = LazyFilter(mentions.take(30), cap = 50)
        val state = built(filter)
        assertEquals(30, state.ids().size)

        filter.all = mentions.take(45)
        refresh(state, filter)
        assertEquals(mentions.take(45).map { it.idHex }, state.ids())
    }

    private companion object {
        // Noon UTC: ten notes a minute apart stay in one local day in the zones tests run in.
        const val START = 1_700_049_600L
    }
}
