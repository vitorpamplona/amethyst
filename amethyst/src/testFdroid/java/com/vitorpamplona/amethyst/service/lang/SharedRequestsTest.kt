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
package com.vitorpamplona.amethyst.service.lang

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class SharedRequestsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Test
    fun `callers asking for the same key share one run`() =
        runBlocking {
            val requests = SharedRequests<String, String>(scope)
            val runs = AtomicInteger()
            val gate = CompletableDeferred<Unit>()
            val callers =
                (1..3).map {
                    async(Dispatchers.Default) {
                        requests.run("note") {
                            runs.incrementAndGet()
                            gate.await()
                            "translated"
                        }
                    }
                }
            withTimeout(5_000) { while (requests.running() == 0) Thread.sleep(1) }
            Thread.sleep(50)
            gate.complete(Unit)
            assertEquals(listOf("translated", "translated", "translated"), callers.map { it.await() })
            assertEquals(1, runs.get())
            assertEquals(0, requests.running())
        }

    @Test
    fun `the work goes on while another caller still waits`() =
        runBlocking {
            val requests = SharedRequests<String, String>(scope)
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val block: suspend () -> String = {
                started.complete(Unit)
                gate.await()
                "translated"
            }
            val first = async(Dispatchers.Default) { requests.run("note", block) }
            started.await()
            val second = async(Dispatchers.Default) { requests.run("note", block) }
            Thread.sleep(50)
            first.cancelAndJoin()
            gate.complete(Unit)
            assertEquals("translated", second.await())
        }

    @Test
    fun `the work stops when every caller is gone`() =
        runBlocking {
            val requests = SharedRequests<String, String>(scope)
            val started = CompletableDeferred<Unit>()
            val stopped = CompletableDeferred<Unit>()
            val caller =
                async(Dispatchers.Default) {
                    requests.run("note") {
                        started.complete(Unit)
                        try {
                            awaitCancellation()
                        } finally {
                            stopped.complete(Unit)
                        }
                    }
                }
            started.await()
            caller.cancelAndJoin()
            withTimeout(5_000) { stopped.await() }
            assertTrue(caller.isCancelled)
        }

    @Test
    fun `a finished request runs again next time`() =
        runBlocking {
            val requests = SharedRequests<String, Int>(scope)
            val runs = AtomicInteger()
            assertEquals(1, requests.run("note") { runs.incrementAndGet() })
            assertEquals(2, requests.run("note") { runs.incrementAndGet() })
        }

    @Test
    fun `errors reach the caller`() =
        runBlocking {
            val requests = SharedRequests<String, Int>(scope)
            val error =
                runCatching { requests.run("note") { throw TranslationModelUnavailableException() } }
                    .exceptionOrNull()
            assertTrue(error is TranslationModelUnavailableException)
            assertEquals(0, requests.running())
        }
}
