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
package com.vitorpamplona.agents

import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

// Running a [ContainerExec]'s commands: desktop-only (Process.onExit, Redirect.DISCARD).

private const val CLEANUP_SECONDS = 30L

/**
 * Starts [program] inside the container. When the returned process ends, killed or not, what
 * it left running in the container is ended too.
 */
fun ContainerExec.start(
    workDir: String,
    variables: Map<String, String>,
    program: List<String>,
): Process {
    val runId = UUID.randomUUID().toString()
    val process =
        ProcessBuilder(command(workDir, variables, program, runId))
            .apply {
                environment().clear()
                environment().putAll(processEnvironment(variables))
            }.start()
    process.onExit().thenRunAsync { cleanup(runId) }
    return process
}

private fun ContainerExec.cleanup(runId: String) {
    try {
        val cleanup =
            ProcessBuilder(cleanupCommand(runId))
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .apply {
                    environment().clear()
                    environment().putAll(clientEnvironment)
                }.start()
        if (!cleanup.waitFor(CLEANUP_SECONDS, TimeUnit.SECONDS)) cleanup.destroyForcibly()
    } catch (_: IOException) {
        // The container is gone, or the client is: nothing of the run is left to end.
    }
}
