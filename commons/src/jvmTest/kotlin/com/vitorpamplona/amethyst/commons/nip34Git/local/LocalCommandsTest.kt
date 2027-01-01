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
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LocalCommandsTest {
    @get:Rule val temp = TemporaryFolder()

    private val here = File(".").absoluteFile

    @Test
    fun aCommandThatAnswersWhileItReadsDoesNotHang() {
        assumeTrue(File("/bin/cat").canExecute())
        // Far past what the two pipes hold, so writing it all before reading any would wait forever.
        val input = "0123456789\n".repeat(200_000)
        val result = LocalCommands.run(here, listOf("cat"), timeoutSeconds = 20, input = input)
        assertEquals(0, result.code)
        assertEquals(input.length, result.output.length)
    }

    @Test
    fun aCommandThatNeverReadsStillTimesOut() {
        assumeTrue(File("/bin/sleep").canExecute())
        assertEquals(-1, LocalCommands.run(here, listOf("sleep", "30"), timeoutSeconds = 1, input = "x".repeat(1_000_000)).code)
    }

    @Test
    fun aCommandPastItsTimeoutIsGoneWhenRunReturns() {
        assumeTrue(File("/bin/sleep").canExecute())
        assertEquals(emptyList(), leftRunning(timeoutSeconds = 2) { })
    }

    @Test
    fun anInterruptedCommandIsGoneWhenRunReturns() {
        assumeTrue(File("/bin/sleep").canExecute())
        assertEquals(emptyList(), leftRunning(timeoutSeconds = 20) { caller -> caller.interrupt() })
    }

    /** Windows deletes no folder a program still runs in. Elsewhere this passes whether or not the command is gone. */
    @Test
    fun theFolderOfACommandPastItsTimeoutCanBeDeleted() {
        val windows = System.getProperty("os.name").startsWith("Windows")
        val slow = if (windows) listOf("cmd", "/c", "ping -n 30 127.0.0.1") else listOf("sleep", "30")
        val folder = temp.newFolder()
        val result = LocalCommands.run(folder, slow, timeoutSeconds = 1)
        assertTrue("timed out" in result.output, result.output)
        assertTrue(folder.deleteRecursively())
    }

    /**
     * Runs a shell with two children, which a stopped command leaves behind as much as itself, calls
     * [stop] once all three run, and gives those still there when [LocalCommands.run] returns.
     */
    private fun leftRunning(
        timeoutSeconds: Long,
        stop: (caller: Thread) -> Unit,
    ): List<ProcessHandle> {
        val pids = File(temp.root, "pids")
        val command = listOf("sh", "-c", "sleep 30 & echo $! >> pids; sleep 30 & echo $! >> pids; echo $$ >> pids; wait")
        val started = CopyOnWriteArrayList<ProcessHandle>()
        var left: List<ProcessHandle>? = null
        val caller =
            thread {
                try {
                    LocalCommands.run(temp.root, command, timeoutSeconds)
                } catch (_: InterruptedException) {
                    // Stopped by the test.
                } finally {
                    // At once, on this thread: a killed process is gone a few milliseconds later anyway.
                    left = started.filter { it.isAlive }
                }
            }
        while (caller.isAlive && (!pids.exists() || pids.readText().count { it == '\n' } < 3)) Thread.sleep(10)
        pids.readLines().mapTo(started) { ProcessHandle.of(it.toLong()).orElseThrow() }
        stop(caller)
        caller.join()
        assertEquals(3, started.size, "the shell and its two sleeps")
        return assertNotNull(left)
    }
}
