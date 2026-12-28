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

import com.vitorpamplona.amethyst.cli.withoutKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Runs the operator's shell commands for the Buzz runners (`buzz agent serve`, `buzz workflow run`). */
internal object ShellExec {
    class Result(
        val exit: Int,
        val stdout: String,
        val stderr: String,
    )

    /** The exit code of a command stopped by its timeout, as `timeout(1)` has it. */
    const val TIMED_OUT = 124

    /**
     * Runs `sh -c CMD` in [workdir] with [input] on stdin and [env] exported, and captures both
     * streams. After [timeoutSecs] (0: none), or when the caller is cancelled, the command is
     * stopped with everything it started: killing only the shell leaves the agent running, and
     * holding the pipes.
     */
    suspend fun run(
        cmd: String,
        input: String,
        env: Map<String, String>,
        timeoutSecs: Long,
        workdir: String?,
    ): Result =
        runInterruptible(Dispatchers.IO) {
            val builder = ProcessBuilder("sh", "-c", cmd).withoutKeys()
            workdir?.let { builder.directory(File(it)) }
            builder.environment().putAll(env)
            val process = builder.start()
            // Each pipe has its own thread, so a full one never blocks the others.
            val out = Reader(process.inputStream)
            val err = Reader(process.errorStream)
            thread(isDaemon = true, name = "amy-exec-stdin") {
                try {
                    process.outputStream.use { it.write(input.encodeToByteArray()) }
                } catch (_: IOException) {
                    // A command that never reads its input closes the pipe first.
                }
            }
            try {
                val finished =
                    if (timeoutSecs > 0) {
                        process.waitFor(timeoutSecs, TimeUnit.SECONDS)
                    } else {
                        process.waitFor()
                        true
                    }
                if (finished) {
                    Result(process.exitValue(), out.text(), err.text())
                } else {
                    stopWithChildren(process)
                    Result(TIMED_OUT, out.text(), "exec timed out after ${timeoutSecs}s")
                }
            } catch (e: InterruptedException) {
                stopWithChildren(process)
                throw e
            }
        }

    /**
     * The parent goes first: a shell that sees its running child die moves on to its next step. Its
     * children are listed before that, while they are still its own.
     */
    private fun stopWithChildren(process: Process) {
        val children = process.descendants().toList()
        process.destroyForcibly()
        children.forEach { it.destroyForcibly() }
    }

    /** Collects [stream]. A process left in the background may hold it open, so [text] waits only so long. */
    private class Reader(
        stream: InputStream,
    ) {
        private val bytes = ByteArrayOutputStream()
        private val reader =
            thread(isDaemon = true, name = "amy-exec-output") {
                try {
                    stream.copyTo(bytes)
                } catch (_: IOException) {
                    // Closed under us when the process was stopped: what came until then is the output.
                }
            }

        fun text(): String {
            reader.join(LINGER_MS)
            return bytes.toByteArray().decodeToString()
        }
    }

    private const val LINGER_MS = 5_000L
}
