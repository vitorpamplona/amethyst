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
package com.vitorpamplona.amethyst.ios.tor

import platform.posix.usleep
import kotlin.concurrent.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/**
 * The status, rotation and dormancy calls (`arti_set_status_callback`, `arti_rotate_circuits`,
 * `arti_set_dormant`) through the real Rust library on the simulator. Needs no network: each call
 * acts on the client that initialize() creates locally.
 */
class ArtiNativeControlTest {
    private class StatusCollector {
        private val ref = AtomicReference(emptyList<Pair<Int, Boolean>>())

        fun add(
            permille: Int,
            ready: Boolean,
        ) {
            while (true) {
                val current = ref.value
                if (ref.compareAndSet(current, current + (permille to ready))) return
            }
        }

        val statuses: List<Pair<Int, Boolean>> get() = ref.value
    }

    @Test
    fun statusRotationAndDormancyNeedAClientAndWorkOnOne() {
        assertEquals(0, ArtiNative.destroy())
        assertEquals(-1, ArtiNative.rotateCircuits(), "no client yet")
        assertEquals(-1, ArtiNative.setDormant(true), "no client yet")
        assertEquals(-1, ArtiNative.setDormant(false), "no client yet")

        val status = StatusCollector()
        assertEquals(0, ArtiNative.setStatusCallback(status::add))
        try {
            assertEquals(0, ArtiNative.initialize(freshArtiDir("control")))

            // The current status comes first, on Arti's threads, so it may land just after initialize returns.
            val waiting = TimeSource.Monotonic.markNow()
            while (status.statuses.isEmpty() && waiting.elapsedNow().inWholeSeconds < 10) usleep(50_000u)
            val first = status.statuses.firstOrNull()
            println("B12A control: first status $first after ${waiting.elapsedNow().inWholeMilliseconds}ms")
            assertTrue(first != null, "no status pushed after initialize")
            assertTrue(first.first in 0..1000, "permille out of range: $first")

            assertEquals(0, ArtiNative.rotateCircuits())
            assertEquals(0, ArtiNative.setDormant(true))
            assertEquals(0, ArtiNative.setDormant(true), "asking twice is fine")
            assertEquals(0, ArtiNative.setDormant(false))
            assertEquals(0, ArtiNative.rotateCircuits(), "rotating twice is fine")

            assertEquals(0, ArtiNative.destroy())
            assertEquals(-1, ArtiNative.rotateCircuits(), "the client is gone after destroy")
            assertEquals(-1, ArtiNative.setDormant(true), "the client is gone after destroy")

            // Removing the callback stops the pushes from the next initialize on.
            assertEquals(0, ArtiNative.setStatusCallback(null))
            val before = status.statuses.size
            assertEquals(0, ArtiNative.initialize(freshArtiDir("control-off")))
            usleep(1_000_000u)
            assertEquals(before, status.statuses.size, "a removed callback still received ${status.statuses.drop(before)}")
        } finally {
            ArtiNative.setStatusCallback(null)
            ArtiNative.destroy()
        }
    }
}
