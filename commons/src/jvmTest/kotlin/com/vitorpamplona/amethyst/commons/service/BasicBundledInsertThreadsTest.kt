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
package com.vitorpamplona.amethyst.commons.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Real threads racing the end of a run: every object must reach an update, exactly once. */
class BasicBundledInsertThreadsTest {
    @Test
    fun noObjectIsLostOrRepeatedAcrossThreads() {
        repeat(10) { round ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val seen = ConcurrentHashMap<Int, Int>()
            val concurrentRuns = AtomicInteger(0)
            var overlapped = false
            val insert = BasicBundledInsert<Int>(2, Dispatchers.IO, scope)
            val onUpdate: suspend (Set<Int>) -> Unit = { batch ->
                if (concurrentRuns.incrementAndGet() > 1) overlapped = true
                batch.forEach { seen.merge(it, 1, Int::plus) }
                delay(1)
                concurrentRuns.decrementAndGet()
            }
            (0 until 4)
                .map { t ->
                    thread {
                        repeat(1000) {
                            insert.invalidateList(t * 1000 + it, onUpdate)
                            if (it % 50 == 0) Thread.sleep(1)
                        }
                    }
                }.forEach { it.join() }
            val deadline = System.currentTimeMillis() + 2000
            while (seen.size < 4000 && System.currentTimeMillis() < deadline) Thread.sleep(2)
            scope.cancel()
            assertEquals(4000, seen.size, "round $round: some objects never reached an update")
            assertTrue(seen.values.all { it == 1 }, "round $round: an object was delivered twice")
            assertTrue(!overlapped, "round $round: two updates ran at once")
        }
    }

    @Test
    fun repeatsInOneBatchCollapseInArrivalOrder() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val batches = CopyOnWriteArrayList<List<Int>>()
        val firstStarted = CountDownLatch(1)
        val release = CompletableDeferred<Unit>()
        val done = CountDownLatch(1)
        val insert = BasicBundledInsert<Int>(1, Dispatchers.IO, scope)
        val onUpdate: suspend (Set<Int>) -> Unit = {
            batches.add(it.toList())
            if (batches.size == 1) {
                firstStarted.countDown()
                release.await()
            } else {
                done.countDown()
            }
        }
        insert.invalidateList(1, onUpdate)
        assertTrue(firstStarted.await(5, TimeUnit.SECONDS))
        // These queue while the first update runs, and reach the next one together.
        listOf(3, 2, 3, 1, 9).forEach { insert.invalidateList(it, onUpdate) }
        release.complete(Unit)
        assertTrue(done.await(5, TimeUnit.SECONDS))
        scope.cancel()
        assertEquals(listOf(listOf(1), listOf(3, 2, 1, 9)), batches.toList())
    }

    private class Payload

    @Test
    fun aCancelledInsertKeepsNothingItIsHanded() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val insert = BasicBundledInsert<Payload>(2, Dispatchers.IO, scope)
        scope.cancel()
        // The owner was destroyed, but a late collector still invalidates.
        val refs = List(100) { WeakReference(Payload().also { p -> insert.invalidateList(p) { } }) }
        repeat(20) {
            System.gc()
            Thread.sleep(10)
        }
        assertNull(refs.firstNotNullOfOrNull { it.get() }, "a dead insert still holds what it was handed")
    }
}
