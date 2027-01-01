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
package com.vitorpamplona.amethyst.desktop.napplet

import java.lang.management.ManagementFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CefMessagePumpTest {
    @Volatile private var pages = 1

    @Volatile private var over = false
    private val worked = AtomicInteger()
    private val threads = ConcurrentHashMap.newKeySet<Thread>()
    private var onWork: () -> Unit = {}
    private val pump =
        CefMessagePump(
            work = {
                worked.incrementAndGet()
                threads += Thread.currentThread()
                onWork()
            },
            // As JCEF, which has no CefApp to ask once it is over.
            hasPages = { if (over) error("CefApp was terminated") else pages > 0 },
            isOver = { over },
        )

    private fun worksIn(millis: Long): Int {
        val before = worked.get()
        Thread.sleep(millis)
        return worked.get() - before
    }

    /**
     * Whether the pump keeps up with a timer of JCEF's interval running beside it. The timer is the
     * measure because a busy machine delivers far fewer than 30 events a second to either of them.
     */
    private fun assertAtJcefsRate(millis: Long) {
        val ticks = AtomicInteger()
        val timer = Timer(CefMessagePump.ACTIVE_INTERVAL_MS) { ticks.incrementAndGet() }
        timer.start()
        val works = worksIn(millis)
        timer.stop()
        assertTrue(works >= ticks.get() / 2, "$works iterations in ${ticks.get()} ticks")
        // JCEF's cap, with room for the work asked for at once.
        assertTrue(works <= millis / CefMessagePump.ACTIVE_INTERVAL_MS + 5, "$works iterations in $millis ms")
    }

    private fun becomeIdle() {
        pages = 0
        Thread.sleep(CefMessagePump.LINGER_MS + 200)
    }

    @Test
    fun anOpenPageIsPumpedAtJcefsRate() {
        // What Chromium asks for while it works doesn't change it.
        onWork = { pump.schedule(500) }
        pump.schedule(0)
        assertAtJcefsRate(2_000)
        SwingUtilities.invokeAndWait { over = true }
    }

    @Test
    fun withoutPagesItGoesByWhatChromiumAsksFor() {
        pump.schedule(0)
        // Just closed: still at the full rate while Chromium tears the page down.
        pages = 0
        assertAtJcefsRate(1_000)
        becomeIdle()

        val idle = worksIn(3_000)
        assertTrue(idle in 5..13, "$idle")

        // On the thread it started on: AWT ends an event thread that has nothing to do and no window.
        assertEquals(1, threads.size)

        // Work asked for now runs now, and work asked for later runs then, not at the next look.
        // Once is enough: a busy machine may be late, but waiting for the look never makes it in time.
        val inTime =
            (1..5).any {
                val ran = CountDownLatch(2)
                onWork = {
                    if (ran.count == 2L) pump.schedule(20)
                    ran.countDown()
                }
                pump.schedule(0)
                ran.await(200, TimeUnit.MILLISECONDS)
            }
        assertTrue(inTime)
        onWork = {}

        // The next page brings the rate back with the work that creates it.
        pages = 1
        pump.schedule(0)
        assertAtJcefsRate(1_000)
        SwingUtilities.invokeAndWait { over = true }
    }

    @Test
    fun nothingIsPumpedOnceChromiumIsGone() {
        pump.schedule(0)
        Thread.sleep(200)
        val thrown = CopyOnWriteArrayList<Throwable>()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> thrown += e }
        try {
            // On the event thread, where JCEF shuts down: never halfway through an iteration.
            SwingUtilities.invokeAndWait { over = true }
            Thread.sleep(100)
            assertEquals(0, worksIn(300))
            pump.schedule(0)
            pump.schedule(10)
            assertEquals(0, worksIn(300))
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
        assertEquals(emptyList(), thrown.toList())
    }

    /** Opt-in: `AMETHYST_PUMP_BENCH=1`. The CPU of the pump alone (Chromium's own work is a no-op here). */
    @Test
    fun benchmarkIdlePump() {
        if (System.getenv("AMETHYST_PUMP_BENCH") != "1") return
        val os = ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean

        fun cpuOver20s(name: String) {
            val works = worked.get()
            val before = os.processCpuTime
            Thread.sleep(20_000)
            println("pump $name: ${(os.processCpuTime - before) / 1_000_000} ms CPU, ${worked.get() - works} iterations in 20 s")
        }
        pump.schedule(0)
        cpuOver20s("page open (JCEF's rate)")
        becomeIdle()
        cpuOver20s("no page")
        SwingUtilities.invokeAndWait { over = true }
    }
}
