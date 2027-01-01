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
package com.vitorpamplona.amethyst.cli.commands

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShellExecTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun aTimeoutStopsWhatTheShellStarted() {
        assumeTrue(File("/bin/sh").exists())
        runBlocking {
            val startedAt = System.nanoTime()
            // `; true` keeps the shell as the parent of the sleep, which holds the pipes.
            val result = ShellExec.run("echo started; sleep 20; true", "", emptyMap(), timeoutSecs = 1, workdir = null)
            assertEquals(ShellExec.TIMED_OUT, result.exit)
            assertEquals("started\n", result.stdout)
            assertTrue((System.nanoTime() - startedAt) / 1_000_000_000 < 10, "it waited for the child")
        }
    }

    @Test
    fun inputEnvironmentAndBothStreamsGoThrough() {
        assumeTrue(File("/bin/sh").exists())
        runBlocking {
            val result = ShellExec.run("cat; printf \"\$WHO\" >&2; exit 3", "the task", mapOf("WHO" to "me"), timeoutSecs = 20, workdir = null)
            assertEquals(3, result.exit)
            assertEquals("the task", result.stdout)
            assertEquals("me", result.stderr)
        }
    }

    @Test
    fun aCommandPastItsTimeoutIsGoneWhenRunReturns() {
        assumeTrue(File("/bin/sh").exists())
        assertEquals(emptyList(), leftRunning(timeoutSecs = 3))
    }

    @Test
    fun aCancelledCommandIsGoneWhenRunReturns() {
        assumeTrue(File("/bin/sh").exists())
        // The first cancel in a JVM loads classes for long enough to hide a command that is still there.
        repeat(3) { assertEquals(emptyList(), leftRunning(timeoutSecs = 20, cancel = true)) }
    }

    /**
     * Runs a shell with two children, until its timeout or, with [cancel], until all three run. Gives
     * those still there right after. The children hold no pipe, so reading the output to its end
     * doesn't wait for them.
     */
    private fun leftRunning(
        timeoutSecs: Long,
        cancel: Boolean = false,
    ): List<ProcessHandle> =
        runBlocking {
            val pids = temp.newFile()
            val command = "sleep 30 >&- 2>&- & echo $! >> \"\$PIDS\"; sleep 30 >&- 2>&- & echo $! >> \"\$PIDS\"; echo $$ >> \"\$PIDS\"; wait"
            val started = CopyOnWriteArrayList<ProcessHandle>()
            var left = emptyList<ProcessHandle>()
            val running =
                // The dispatcher [ShellExec.run] uses, so the check comes right after it, with no switch to another thread.
                launch(Dispatchers.IO) {
                    try {
                        ShellExec.run(command, "", mapOf("PIDS" to pids.path), timeoutSecs, workdir = null)
                    } finally {
                        left = started.filter { it.isAlive }
                        // Here, not later: found too late, they were not checked.
                        assertEquals(3, started.size, "the shell and its two sleeps")
                    }
                }
            while (running.isActive && pids.readText().count { it == '\n' } < 3) delay(10)
            pids.readLines().mapTo(started) { ProcessHandle.of(it.toLong()).orElseThrow() }
            if (cancel) running.cancel()
            running.join()
            left
        }
}
