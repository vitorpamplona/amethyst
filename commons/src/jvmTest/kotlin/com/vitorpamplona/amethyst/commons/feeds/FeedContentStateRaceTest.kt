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
package com.vitorpamplona.amethyst.commons.feeds

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.StubCache
import com.vitorpamplona.amethyst.commons.model.cache.ICacheProvider
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [FeedContentState]'s writers — the insert bundler, the full refresh, deletions and the
 * memory-pressure trim — run on different IO coroutines and each read the list, transform it
 * and write it back. Unserialized, a deletion that landed while an insert batch was merging was
 * overwritten by the insert's stale copy, and the deleted note stayed in the feed until the
 * next full rebuild. The merge is slow, so the fix must not make a deletion wait for it either.
 */
class FeedContentStateRaceTest {
    private val a = Note("a".repeat(64))
    private val b = Note("b".repeat(64))
    private val deleted = Note("d".repeat(64))

    /** Holds the merge open until the test lets it go, so the deletion lands mid-merge. */
    private class SlowMergeFilter(
        private val initial: List<Note>,
    ) : AdditiveFeedFilter<Note>() {
        val merging = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun feedKey(): Any = "feed"

        override fun feed(): List<Note> = initial

        override fun applyFilter(newItems: Set<Note>): Set<Note> {
            merging.countDown()
            release.await(5, TimeUnit.SECONDS)
            return newItems
        }

        override fun sort(items: Set<Note>): List<Note> = items.sortedBy { it.idHex }
    }

    @Test
    fun aDeletionDuringAnInsertMergeIsNotUndone() {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val filter = SlowMergeFilter(listOf(a, deleted))
            val state = FeedContentState(filter, scope, StubCache())
            state.refreshSuspended()
            assertEquals(listOf(a, deleted), state.visibleNotes())

            val insert = thread { state.refreshFromOldState(setOf(b)) }
            assertTrue(filter.merging.await(5, TimeUnit.SECONDS), "the insert never started merging")

            val delete = thread { state.deleteFromFeed(setOf(deleted)) }
            delete.join(2_000)
            assertTrue(!delete.isAlive, "the deletion waited for the merge")
            assertEquals(listOf(a), state.visibleNotes(), "the deletion did not show until the merge ended")

            filter.release.countDown()
            insert.join(5_000)

            assertEquals(listOf(a, b), state.visibleNotes())
        } finally {
            scope.cancel()
        }
    }

    /** Holds the full rebuild open, the slowest writer, so the deletion lands mid-rebuild. */
    private class SlowLoadFilter(
        private val all: List<Note>,
    ) : AdditiveFeedFilter<Note>() {
        @Volatile var slow = false
        val loading = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun feedKey(): Any = "feed"

        override fun feed(): List<Note> {
            if (slow) {
                loading.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
            return all
        }

        override fun applyFilter(newItems: Set<Note>): Set<Note> = newItems

        override fun sort(items: Set<Note>): List<Note> = items.sortedBy { it.idHex }
    }

    @Test
    fun aDeletionDuringAFullRefreshIsNotUndoneNorDelayed() {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val filter = SlowLoadFilter(listOf(a, deleted))
            val state = FeedContentState(filter, scope, StubCache())
            state.refreshSuspended()

            filter.slow = true
            val refresh = thread { state.refreshSuspended() }
            assertTrue(filter.loading.await(5, TimeUnit.SECONDS), "the refresh never started loading")

            val delete = thread { state.deleteFromFeed(setOf(deleted)) }
            delete.join(2_000)
            assertTrue(!delete.isAlive, "the deletion waited for the refresh")

            // The rebuild read the cache before the deletion, so its copy still holds the note.
            filter.release.countDown()
            refresh.join(5_000)

            assertEquals(listOf(a), state.visibleNotes())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aNoteThatArrivesDuringAFullRefreshIsKept() {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val filter = SlowLoadFilter(listOf(a))
            val state = FeedContentState(filter, scope, StubCache())
            state.refreshSuspended()

            filter.slow = true
            val refresh = thread { state.refreshSuspended() }
            assertTrue(filter.loading.await(5, TimeUnit.SECONDS), "the refresh never started loading")

            val insert = thread { state.refreshFromOldState(setOf(b)) }
            insert.join(2_000)
            assertTrue(!insert.isAlive, "the insert waited for the refresh")
            assertEquals(listOf(a, b), state.visibleNotes())

            // The rebuild read the cache before the note arrived, so its copy lacks it.
            filter.release.countDown()
            refresh.join(5_000)

            assertEquals(listOf(a, b), state.visibleNotes())
        } finally {
            scope.cancel()
        }
    }

    /** Holds the merge open while the test changes what the cache holds ([all]). */
    private class ChangingFilter(
        @Volatile var all: List<Note>,
    ) : AdditiveFeedFilter<Note>() {
        val merging = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun feedKey(): Any = "feed"

        override fun feed(): List<Note> = all

        override fun applyFilter(newItems: Set<Note>): Set<Note> {
            merging.countDown()
            release.await(5, TimeUnit.SECONDS)
            return newItems
        }

        override fun sort(items: Set<Note>): List<Note> = items.sortedBy { it.idHex }
    }

    @Test
    fun anInsertDoesNotUndoARefreshThatFinishedDuringIt() {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val c = Note("c".repeat(64))
            val filter = ChangingFilter(listOf(a))
            val state = FeedContentState(filter, scope, StubCache())
            state.refreshSuspended()

            val insert = thread { state.refreshFromOldState(setOf(b)) }
            assertTrue(filter.merging.await(5, TimeUnit.SECONDS), "the insert never started merging")

            // A note only a rebuild can bring, an unmuted author's.
            filter.all = listOf(a, c)
            val refresh = thread { state.refreshSuspended() }
            Thread.sleep(200)
            filter.release.countDown()
            insert.join(5_000)
            refresh.join(5_000)

            assertEquals(listOf(a, b, c), state.visibleNotes())
        } finally {
            scope.cancel()
        }
    }

    /** Not additive, like a thread: every change is a full refresh. The first after [slow] waits. */
    private class SlowOnceFilter(
        @Volatile var all: List<Note>,
    ) : FeedFilter<Note>() {
        @Volatile var slow = false
        val loading = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun feedKey(): Any = "feed"

        override fun limit() = 100

        override fun feed(): List<Note> {
            val read = all
            if (slow) {
                slow = false
                loading.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
            return read
        }
    }

    @Test
    fun anOlderRefreshThatFinishesLastDoesNotUndoANewerOne() {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val filter = SlowOnceFilter(listOf(a))
            val state = FeedContentState(filter, scope, StubCache())
            state.refreshSuspended()

            filter.slow = true
            val older = thread { state.refreshSuspended() }
            assertTrue(filter.loading.await(5, TimeUnit.SECONDS), "the refresh never started loading")

            // The user's own reply rebuilds the thread at once, beside the running rebuild.
            filter.all = listOf(a, b)
            state.refreshSuspended()
            assertEquals(listOf(a, b), state.visibleNotes())

            filter.release.countDown()
            older.join(5_000)

            assertEquals(listOf(a, b), state.visibleNotes())
        } finally {
            scope.cancel()
        }
    }

    private fun post(
        idChar: String,
        createdAt: Long,
    ) = Note(idChar.repeat(64)).also { it.event = TextNoteEvent(idChar.repeat(64), "e".repeat(64), createdAt, emptyArray(), "", "0".repeat(128)) }

    private val gone = mutableSetOf<Note>()

    private val cache =
        object : ICacheProvider by StubCache() {
            override fun hasBeenDeleted(event: Any) = gone.any { it.event === event }
        }

    private fun deletionOf(note: Note) = Note("f".repeat(64)).also { it.event = DeletionRequestEvent(it.idHex, "e".repeat(64), 100, arrayOf(arrayOf("e", note.idHex)), "", "0".repeat(128)) }

    private fun waitFor(
        expected: List<Note>,
        state: FeedContentState,
    ) {
        val deadline = System.currentTimeMillis() + 5_000
        while (state.visibleNotes() != expected && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertEquals(expected, state.visibleNotes())
    }

    @Test
    fun aNoteWhoseDeletionCameFirstIsNotAdded() {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val late = post("d", 2)
            val state = FeedContentState(SlowLoadFilter(listOf(a)), scope, cache)
            state.refreshSuspended()

            // The two travel in bundles of their own, and the deletion's went out first.
            gone += late
            state.deleteFromFeed(setOf(late))
            state.refreshFromOldState(setOf(late, deletionOf(late), b))

            assertEquals(false, late in state.visibleNotes())
            assertTrue(b in state.visibleNotes())
        } finally {
            scope.cancel()
        }
    }

    /** Reads the mutes when a rebuild starts, as the account's filters do. */
    private class MutingFilter(
        private val all: List<Note>,
    ) : AdditiveFeedFilter<Note>() {
        @Volatile var muted = emptySet<Note>()

        @Volatile var slow = false
        val loading = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun feedKey(): Any = "feed"

        override fun feed(): List<Note> {
            val read = muted
            if (slow) {
                loading.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
            return all.filterNot { it in read }
        }

        override fun applyFilter(newItems: Set<Note>): Set<Note> = newItems - muted

        override fun sort(items: Set<Note>): List<Note> = items.sortedBy { it.idHex }
    }

    @Test
    fun aMuteDuringARebuildIsNotUndone() {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val filter = MutingFilter(listOf(a, b))
            val state = FeedContentState(filter, scope, StubCache())
            state.refreshSuspended()

            filter.slow = true
            val rebuild = thread { state.refreshSuspended() }
            assertTrue(filter.loading.await(5, TimeUnit.SECONDS), "the rebuild never started loading")

            filter.muted = setOf(b)
            state.refilterShown()
            assertEquals(listOf(a), state.visibleNotes())

            filter.release.countDown()
            rebuild.join(5_000)
            assertEquals(listOf(a), state.visibleNotes())
        } finally {
            scope.cancel()
        }
    }

    /** One room, like the Messages list: its row is the newest message left. */
    private class RoomFilter(
        val messages: MutableList<Note>,
    ) : AdditiveFeedFilter<Note>(),
        NewestPerRoomFilter {
        @Volatile var slow = false
        val loading = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun messageOf(row: Note): Note? = null

        override fun feedKey(): Any = "rooms"

        override fun feed(): List<Note> {
            val newest = messages.maxByOrNull { it.createdAt()!! }
            if (slow) {
                slow = false
                loading.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
            return listOfNotNull(newest)
        }

        override fun applyFilter(newItems: Set<Note>): Set<Note> = newItems.filterTo(mutableSetOf()) { it.event is TextNoteEvent }

        override fun sort(items: Set<Note>): List<Note> = items.sortedByDescending { it.createdAt() }.take(1)
    }

    private val older = post("1", 1)
    private val newest = post("2", 2)

    private fun rooms(test: (RoomFilter, FeedContentState) -> Unit) {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val filter = RoomFilter(mutableListOf(older, newest))
            val state = FeedContentState(filter, scope, cache)
            state.refreshSuspended()
            assertEquals(listOf(newest), state.visibleNotes())
            test(filter, state)
        } finally {
            scope.cancel()
        }
    }

    private fun delete(
        note: Note,
        from: RoomFilter,
    ) {
        from.messages -= note
        gone += note
    }

    @Test
    fun aRoomWhoseNewestMessageIsDeletedShowsTheOneBefore() {
        rooms { filter, state ->
            delete(newest, filter)
            state.deleteFromFeed(setOf(newest))
            waitFor(listOf(older), state)
        }
    }

    @Test
    fun aRoomSurvivesADeletionRequestInABundle() {
        // Alone, and with the message it deletes.
        for (withMessage in listOf(false, true)) {
            gone.clear()
            rooms { filter, state ->
                delete(newest, filter)
                state.refreshFromOldState(setOfNotNull(deletionOf(newest), newest.takeIf { withMessage }))
                assertEquals(listOf(older), state.visibleNotes())
            }
        }
    }

    @Test
    fun aMessageDeletedDuringARebuildDoesNotTakeItsRoomBack() {
        rooms { filter, state ->
            val short = post("3", 3)
            filter.slow = true
            val rebuild = thread { state.refreshSuspended() }
            assertTrue(filter.loading.await(5, TimeUnit.SECONDS), "the rebuild never started loading")

            filter.messages += short
            state.refreshFromOldState(setOf(short))
            assertEquals(listOf(short), state.visibleNotes())
            delete(short, filter)
            state.deleteFromFeed(setOf(short))

            filter.release.countDown()
            rebuild.join(5_000)
            waitFor(listOf(newest), state)
        }
    }
}
