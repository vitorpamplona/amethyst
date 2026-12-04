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

import java.io.File

/**
 * Shuts a simulator this app booted down once the app is gone, however it went: a JVM shutdown
 * hook runs on a clean exit only, and a simulator, unlike an Android emulator (a child of this
 * process), belongs to CoreSimulator and outlives a killed app.
 *
 * A small `/bin/sh` watcher, started beside the simulator, polls for [appPid] and then runs
 * `simctl shutdown` (and `delete` for a workstream's copy, as a clean exit does). It ignores the
 * terminal's interrupt and hangup, which reach the app's whole process group; the app destroys it
 * when it stops the simulator itself.
 */
internal object SimulatorExitWatch {
    /** How often the watcher looks for the app. */
    const val POLL_SECONDS = 2

    private val SCRIPT =
        """
        trap '' INT HUP
        while kill -0 "${'$'}1" 2>/dev/null; do sleep $POLL_SECONDS; done
        "${'$'}2" simctl shutdown "${'$'}3" >/dev/null 2>&1
        if [ "${'$'}4" = delete ]; then "${'$'}2" simctl delete "${'$'}3" >/dev/null 2>&1; fi
        """.trimIndent()

    fun start(
        xcrun: File,
        udid: String,
        delete: Boolean,
        appPid: Long = ProcessHandle.current().pid(),
        environment: Map<String, String> = emptyMap(),
    ): Process =
        ProcessBuilder("/bin/sh", "-c", SCRIPT, "simulator-exit-watch", appPid.toString(), xcrun.path, udid, if (delete) "delete" else "keep")
            .redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .also { it.environment().putAll(environment) }
            .start()
}
