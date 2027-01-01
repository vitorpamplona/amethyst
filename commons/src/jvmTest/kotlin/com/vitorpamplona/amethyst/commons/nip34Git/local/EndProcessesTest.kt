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
package com.vitorpamplona.amethyst.commons.nip34Git.local

import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EndProcessesTest {
    /** A caller that gives up during the wait still cleans up right after it: the interrupt is passed on, not obeyed early. */
    @Test
    fun anInterruptDoesNotCutTheWaitShort() {
        assumeTrue(File("/bin/sleep").canExecute())
        val process = ProcessBuilder("sh", "-c", "sleep 30 & sleep 30 & wait").start()
        while (process.isAlive && process.descendants().count() < 2) Thread.sleep(10)
        val started = process.descendants().toList() + process.toHandle()
        Thread.currentThread().interrupt()
        endWithChildren(listOf(process))
        val left = started.filter { it.isAlive }
        // Also clears it, for the next test on this thread.
        val passedOn = Thread.interrupted()
        assertEquals(3, started.size, "the shell and its two sleeps")
        assertEquals(emptyList(), left)
        assertTrue(passedOn, "the caller still sees the interrupt")
    }
}
