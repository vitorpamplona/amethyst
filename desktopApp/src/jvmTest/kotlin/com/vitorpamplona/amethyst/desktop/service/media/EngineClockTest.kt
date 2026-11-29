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
package com.vitorpamplona.amethyst.desktop.service.media

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EngineClockTest {
    // Stands in for a GStreamer pipeline that failed: its position query never returns.
    private class Engine(
        val hangs: Boolean,
    ) {
        val asked = AtomicInteger()
    }

    private val release = CountDownLatch(1)

    private val clock =
        EngineClock<Engine>(timeoutMs = 200) { engine ->
            engine.asked.incrementAndGet()
            if (engine.hangs) release.await()
            EngineTime(currentTime = 12.5, duration = 60.0)
        }

    @AfterTest
    fun freeTheStuckReader() = release.countDown()

    @Test
    fun answersFromAHealthyEngine() =
        runBlocking {
            val engine = Engine(hangs = false)
            assertEquals(EngineTime(12.5, 60.0), clock.read(engine))
            assertFalse(clock.isStuck(engine))
        }

    @Test
    fun aClockThatNeverAnswersDoesNotHoldTheCaller() =
        runBlocking {
            val engine = Engine(hangs = true)
            val started = System.nanoTime()
            assertNull(clock.read(engine))
            val waitedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
            assertTrue(waitedMs < 2_000, "waited $waitedMs ms for an engine that never answers")
            assertTrue(clock.isStuck(engine))
        }

    @Test
    fun aStuckEngineIsNotAskedAgain() =
        runBlocking {
            val engine = Engine(hangs = true)
            assertNull(clock.read(engine))
            repeat(5) { assertNull(clock.read(engine)) }
            // One thread stays blocked in the first read; none more were sent after it.
            assertEquals(1, engine.asked.get())
        }

    @Test
    fun callersWhileAReadIsOutShareIt() =
        runBlocking {
            val engine = Engine(hangs = true)
            val answers = List(5) { async { clock.read(engine) } }.awaitAll()
            assertTrue(answers.all { it == null })
            // Five callers, one blocked thread.
            assertEquals(1, engine.asked.get())
            assertTrue(clock.isStuck(engine))
        }

    @Test
    fun aFailingReadIsNotStuck() =
        runBlocking {
            val failing = EngineClock<Engine>(timeoutMs = 200) { error("no pipeline") }
            val engine = Engine(hangs = false)
            assertNull(failing.read(engine))
            assertFalse(failing.isStuck(engine))
        }

    @Test
    fun positionIsTheShareOfTheLength() {
        assertEquals(0.25f, EngineTime(15.0, 60.0).positionOr(0f))
        assertEquals(0.4f, EngineTime(15.0, 0.0).positionOr(0.4f))
    }
}
