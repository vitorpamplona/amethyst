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
package com.vitorpamplona.amethyst.commons.model.cache

import com.vitorpamplona.amethyst.commons.model.Note
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/**
 * Relay traffic reaches the feeds in 1 s batches. While a batch window is open (a busy feed), the
 * user's own post, boost or delete must not wait it out: it goes to the feeds as soon as the
 * cache has it.
 */
class LocalCacheFlowOwnEventTest {
    private val flow = LocalCacheFlow()

    /** Sends one relay note through [send] and waits for it, which opens the 1 s batch window. */
    private suspend fun CoroutineScope.openBatchWindow(
        bundles: Flow<Set<Note>>,
        id: Char,
        send: (Note) -> Unit,
    ) {
        val relayNote = Note(id.toString().repeat(64))
        val first = async(start = CoroutineStart.UNDISPATCHED) { bundles.first { relayNote in it } }
        send(relayNote)
        withTimeout(5_000) { first.await() }
    }

    @Test
    fun ownNoteSkipsAnOpenBatchWindow() =
        runBlocking {
            openBatchWindow(flow.newEventBundles, '1') { flow.newNote(it) }

            val note = Note("a".repeat(64))
            val received = async(start = CoroutineStart.UNDISPATCHED) { flow.newEventBundles.first { note in it } }
            val start = TimeSource.Monotonic.markNow()
            flow.whileConsumingOwn(listOf(note.idHex)) { flow.newNote(note) }
            val bundle = withTimeout(5_000) { received.await() }

            assertEquals(setOf(note), bundle)
            assertTrue(start.elapsedNow().inWholeMilliseconds < 500, "took ${start.elapsedNow()}")
            assertTrue(flow.isRecentlyOwn(note))
        }

    @Test
    fun ownDeletionSkipsAnOpenBatchWindow() =
        runBlocking {
            openBatchWindow(flow.deletedEventBundles, '2') { flow.removedNote(it) }

            val note = Note("b".repeat(64))
            val received = async(start = CoroutineStart.UNDISPATCHED) { flow.deletedEventBundles.first { note in it } }
            val start = TimeSource.Monotonic.markNow()
            flow.whileConsumingOwn(listOf(note.idHex)) { flow.removedNote(note) }
            val bundle = withTimeout(5_000) { received.await() }

            assertEquals(setOf(note), bundle)
            assertTrue(start.elapsedNow().inWholeMilliseconds < 500, "took ${start.elapsedNow()}")
        }

    @Test
    fun relayNotesStillWaitOutTheBatchWindow() =
        runBlocking {
            openBatchWindow(flow.newEventBundles, '3') { flow.newNote(it) }

            val note = Note("c".repeat(64))
            val received = async(start = CoroutineStart.UNDISPATCHED) { flow.newEventBundles.first { note in it } }
            val start = TimeSource.Monotonic.markNow()
            flow.newNote(note)
            withTimeout(5_000) { received.await() }

            assertTrue(start.elapsedNow().inWholeMilliseconds >= 500, "a relay note skipped the batch")
            assertFalse(flow.isRecentlyOwn(note))
        }

    @Test
    fun onlyTheNotesTheOwnEventNamesSkipTheBatch() =
        runBlocking {
            val own = Note("d".repeat(64))
            val other = Note("e".repeat(64))

            flow.whileConsumingOwn(listOf(own.idHex)) {
                flow.newNote(own)
                flow.newNote(other)
            }

            assertTrue(flow.isRecentlyOwn(own))
            assertFalse(flow.isRecentlyOwn(other), "a note the cache consumed alongside is not the user's")
        }
}
