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
package com.vitorpamplona.amethyst.cli.stores

import com.vitorpamplona.amethyst.cli.CliFailure
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GroupStateLockTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val state by lazy { folder.newFolder("mls_groups") }

    private fun lock(waitMs: Long = 5_000) = GroupStateLock(File(folder.root, "marmot.lock"), waitMs) { listOf(state) }

    @Test
    fun aSecondCommandWaitsForTheFirst() =
        runBlocking {
            val first = lock()
            first.acquire()
            val second = lock()
            val waiting = async { second.acquire() }
            delay(200)
            assertFalse(waiting.isCompleted)
            first.release()
            waiting.await()
            second.release()
        }

    @Test
    fun aCommandThatWaitedTooLongSaysSo() =
        runBlocking {
            val first = lock()
            first.acquire()
            assertEquals("busy", assertFailsWith<CliFailure> { lock(waitMs = 100).acquire() }.code)
            first.release()
        }

    @Test
    fun aRunningCommandSeesWhatAnotherOneChanged() =
        runBlocking {
            val watch = lock()
            watch.acquire()
            watch.release()
            // Its own pass changed nothing.
            assertTrue(watch.resume())
            File(state, "own").writeText("written in its own pass")
            watch.release()
            assertTrue(watch.resume())
            watch.release()

            val other = lock()
            other.acquire()
            File(state, "group").writeText("epoch 2")
            other.release()

            assertFalse(watch.resume())
            assertEquals("state_changed", assertFailsWith<CliFailure> { watch.acquire() }.code)
            // Stale for good: only a new read of the files helps.
            watch.release()
            assertFalse(watch.resume())
            watch.release()
        }
}
