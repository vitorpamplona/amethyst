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
package com.vitorpamplona.amethyst.commons.devices.ios

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A simulator this app booted goes when the app does, however it went, and not before. */
class SimulatorExitWatchTest {
    // The watcher is a /bin/sh script: where there is none (Windows), skip before anything starts.
    init {
        assumeTrue("no /bin/sh to run the watcher", File("/bin/sh").canExecute())
    }

    private val dir = Files.createTempDirectory("exit-watch").toFile()
    private val log = File(dir, "calls.log")

    /** Stands in for xcrun: writes what it was asked to do. */
    private val xcrun =
        File(dir, "xcrun").apply {
            writeText("#!/bin/sh\necho \"$*\" >> '${log.path}'\n")
            check(setExecutable(true)) { "could not make $this executable" }
        }

    /** Stands in for the app. */
    private val app = ProcessBuilder("sleep", "60").start()

    @AfterTest
    fun cleanUp() {
        app.destroyForcibly()
        dir.deleteRecursively()
    }

    private fun calls(): List<String> = if (log.exists()) log.readLines() else emptyList()

    private fun awaitExit(watch: Process) = assertTrue(watch.waitFor(SimulatorExitWatch.POLL_SECONDS * 4L, TimeUnit.SECONDS), "the watcher never finished")

    @Test
    fun aKilledAppShutsItsSimulatorDown() {
        val watch = SimulatorExitWatch.start(xcrun, "SIM-1", delete = false, appPid = app.pid())
        assertTrue(calls().isEmpty())
        app.destroyForcibly().waitFor()
        awaitExit(watch)
        assertEquals(listOf("simctl shutdown SIM-1"), calls())
    }

    @Test
    fun aWorkstreamsCopyIsDeletedToo() {
        val watch = SimulatorExitWatch.start(xcrun, "COPY-1", delete = true, appPid = app.pid())
        app.destroyForcibly().waitFor()
        awaitExit(watch)
        assertEquals(listOf("simctl shutdown COPY-1", "simctl delete COPY-1"), calls())
    }

    @Test
    fun nothingHappensWhileTheAppRuns() {
        val watch = SimulatorExitWatch.start(xcrun, "SIM-2", delete = false, appPid = app.pid())
        assertTrue(!watch.waitFor(SimulatorExitWatch.POLL_SECONDS + 1L, TimeUnit.SECONDS))
        assertTrue(calls().isEmpty())
        // The app stopped the simulator itself: its watcher goes, and does nothing.
        watch.destroyForcibly().waitFor()
        app.destroyForcibly().waitFor()
        Thread.sleep(SimulatorExitWatch.POLL_SECONDS * 1000L + 500)
        assertTrue(calls().isEmpty())
    }
}
