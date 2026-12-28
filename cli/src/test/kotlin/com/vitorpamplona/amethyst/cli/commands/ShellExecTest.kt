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

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShellExecTest {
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
}
