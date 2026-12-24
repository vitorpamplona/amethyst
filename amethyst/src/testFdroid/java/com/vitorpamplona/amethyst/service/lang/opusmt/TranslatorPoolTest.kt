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
package com.vitorpamplona.amethyst.service.lang.opusmt

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class TranslatorPoolTest {
    private class Fake(
        val key: String,
    ) : AutoCloseable {
        val runs = AtomicInteger()

        @Volatile var closed = false

        fun run() {
            check(!closed) { "$key used after close" }
            runs.incrementAndGet()
        }

        override fun close() {
            closed = true
        }
    }

    private val opened = ArrayList<Fake>()

    private fun open(key: String): () -> Fake =
        {
            Fake(key).also { synchronized(opened) { opened.add(it) } }
        }

    @Test
    fun `reuses a loaded model`() =
        runBlocking {
            val pool = TranslatorPool<Fake>(2)
            repeat(3) { pool.use("a", open("a")) { it.run() } }
            assertEquals(1, opened.size)
            assertEquals(3, opened[0].runs.get())
            assertFalse(opened[0].closed)
        }

    @Test
    fun `evicts the least recently used model past capacity`() =
        runBlocking {
            val pool = TranslatorPool<Fake>(2)
            pool.use("a", open("a")) { }
            pool.use("b", open("b")) { }
            pool.use("a", open("a")) { }
            pool.use("c", open("c")) { }
            assertEquals(listOf("a", "c"), pool.keys())
            assertEquals(listOf(false, true, false), opened.map { it.closed })
        }

    @Test
    fun `a model evicted while in use closes only after that use ends`() =
        runBlocking(Dispatchers.Default) {
            val pool = TranslatorPool<Fake>(1)
            val inside = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val running =
                async {
                    pool.use("a", open("a")) { model ->
                        inside.complete(Unit)
                        finish.await()
                        model.run()
                    }
                }
            inside.await()
            pool.use("b", open("b")) { it.run() }
            val a = opened.first { it.key == "a" }
            assertFalse("closed while a translation still ran", a.closed)
            assertEquals(listOf("b"), pool.keys())

            finish.complete(Unit)
            running.await()
            assertTrue(a.closed)
        }

    @Test
    fun `retire takes matching models out and closes idle ones at once`() =
        runBlocking(Dispatchers.Default) {
            val pool = TranslatorPool<Fake>(3)
            pool.use("opus-mt-es-en", open("opus-mt-es-en")) { }
            pool.use("opus-mt-en-de", open("opus-mt-en-de")) { }
            val inside = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val running =
                async {
                    pool.use("opus-mt-es-fr", open("opus-mt-es-fr")) {
                        inside.complete(Unit)
                        finish.await()
                        it.run()
                    }
                }
            inside.await()

            pool.retire { it.startsWith("opus-mt-es-") }
            assertEquals(listOf("opus-mt-en-de"), pool.keys())
            assertTrue(opened.first { it.key == "opus-mt-es-en" }.closed)
            assertFalse(opened.first { it.key == "opus-mt-es-fr" }.closed)

            finish.complete(Unit)
            running.await()
            assertTrue(opened.first { it.key == "opus-mt-es-fr" }.closed)

            // A retired key opens again on the next call.
            pool.use("opus-mt-es-en", open("opus-mt-es-en")) { it.run() }
            assertEquals(2, opened.count { it.key == "opus-mt-es-en" })
        }

    @Test
    fun `callers that need the same model wait for one open`() {
        // Dedicated threads, not Dispatchers.Default: the first open blocks its thread on purpose.
        val opener = Executors.newSingleThreadExecutor()
        val waiters = Executors.newSingleThreadExecutor()
        try {
            runBlocking {
                val pool = TranslatorPool<Fake>(2)
                val opens = AtomicInteger()
                val firstInOpen = CountDownLatch(1)
                val gate = CountDownLatch(1)
                // Only the first open blocks, so a pool that let a second caller open its own copy
                // would finish that copy at once instead of hanging.
                val slowOpen = {
                    if (opens.incrementAndGet() == 1) {
                        firstInOpen.countDown()
                        gate.await(10, TimeUnit.SECONDS)
                    }
                    open("a")()
                }
                val first = async(opener.asCoroutineDispatcher()) { pool.use("a", slowOpen) { it.run() } }
                assertTrue("the first open never started", firstInOpen.await(10, TimeUnit.SECONDS))

                val waiterDispatcher = waiters.asCoroutineDispatcher()
                val rest = (2..8).map { async(waiterDispatcher) { pool.use("a", slowOpen) { it.run() } } }
                // One thread runs the waiters in launch order, each up to its first suspension: once
                // this runs after them, every one of them is already waiting while the first open is
                // still in progress.
                withContext(waiterDispatcher) {}
                gate.countDown()

                withTimeout(10_000) { (rest + first).awaitAll() }
                assertEquals(1, opens.get())
                assertEquals(1, opened.size)
                assertEquals(8, opened[0].runs.get())
            }
        } finally {
            opener.shutdownNow()
            waiters.shutdownNow()
        }
    }

    @Test
    fun `a failed open leaves nothing behind and the next call tries again`() =
        runBlocking {
            val pool = TranslatorPool<Fake>(2)
            val error = runCatching { pool.use("a", { error("truncated decoder") }) { } }.exceptionOrNull()
            assertEquals("truncated decoder", error?.message)
            assertEquals(emptyList<String>(), pool.keys())
            pool.use("a", open("a")) { it.run() }
            assertEquals(1, opened[0].runs.get())
        }

    @Test
    fun `many parallel users never touch a closed model`() =
        runBlocking(Dispatchers.Default) {
            val pool = TranslatorPool<Fake>(1)
            val keys = listOf("a", "b", "c")
            // Fake.run throws if the model was closed, which the pool must never let happen.
            (1..300).map { i -> async { pool.use(keys[i % 3], open(keys[i % 3])) { it.run() } } }.awaitAll()
            assertEquals(300, opened.sumOf { it.runs.get() })
        }
}
