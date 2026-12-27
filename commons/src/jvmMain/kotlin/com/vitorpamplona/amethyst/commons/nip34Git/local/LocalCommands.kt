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

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Runs the user's own programs (git, gh) in a folder of this computer. */
object LocalCommands {
    /** A command's exit code (-1 when it couldn't run or timed out) and its output, errors included. */
    class Result(
        val code: Int,
        val output: String,
    )

    /**
     * Runs [command] in [dir] and gives its exit code and output. The output is read on a
     * thread of its own, so [timeoutSeconds] holds even for a command that keeps its output open
     * (a fetch from a slow host); past it the command and what it started are stopped. Git never
     * waits on a terminal password prompt here: there is no terminal to answer it. With
     * [noLoginWindow] it opens no login window either (Git Credential Manager): for hosts named
     * in events, which anyone can publish. The user's own push keeps it. [input] goes to the
     * command's standard input, and [environment] is added to its environment. Git works on [dir]
     * whatever repository the caller was started in ([forgetInheritedRepository]).
     */
    fun run(
        dir: File,
        command: List<String>,
        timeoutSeconds: Long = 60,
        noLoginWindow: Boolean = false,
        input: String? = null,
        environment: Map<String, String> = emptyMap(),
    ): Result {
        val process =
            try {
                ProcessBuilder(command)
                    .directory(dir)
                    .redirectErrorStream(true)
                    .apply {
                        forgetInheritedRepository(environment())
                        environment()["GIT_TERMINAL_PROMPT"] = "0"
                        if (noLoginWindow) environment()["GCM_INTERACTIVE"] = "never"
                        environment().putAll(environment)
                    }.start()
            } catch (e: IOException) {
                return Result(-1, e.message ?: "${command.first()} could not run")
            }
        val output = StringBuilder()
        val reader =
            Thread({
                try {
                    process.inputStream.bufferedReader().use { r ->
                        val buffer = CharArray(8192)
                        while (true) {
                            val n = r.read(buffer)
                            if (n < 0) break
                            synchronized(output) { output.appendRange(buffer, 0, n) }
                        }
                    }
                } catch (e: IOException) {
                    // The process was stopped: what it said so far is kept.
                }
            }, "git-output").apply {
                isDaemon = true
                start()
            }
        // Written on a thread of its own too: a command answers while it reads, and with both pipes
        // full each side would wait for the other, past any timeout.
        if (input == null) {
            closeQuietly(process)
        } else {
            Thread({
                try {
                    process.outputStream.use { it.write(input.toByteArray()) }
                } catch (e: IOException) {
                    // The command ended without reading it all: its exit code says what happened.
                }
            }, "git-input").apply {
                isDaemon = true
                start()
            }
        }
        val finished =
            try {
                process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            } catch (e: InterruptedException) {
                // The caller gave up (a cancelled, interruptible coroutine): the command goes too.
                stopWithChildren(process)
                throw e
            }
        if (!finished) {
            stopWithChildren(process)
            reader.join(1_000)
            return Result(-1, "${command.first()} timed out after ${timeoutSeconds}s")
        }
        reader.join(5_000)
        return Result(process.exitValue(), synchronized(output) { output.toString() })
    }

    private fun closeQuietly(process: Process) {
        try {
            process.outputStream.close()
        } catch (e: IOException) {
            // The command ended already.
        }
    }

    /**
     * Stops [process] and everything it started. The parent goes first: a shell or a git that sees
     * its running child die moves on to its next step, so stopping the children first let a
     * cancelled `sleep 3; touch …` touch anyway. Its children are listed before it is stopped,
     * while they are still its own.
     */
    private fun stopWithChildren(process: Process) {
        val children = process.descendants().toList()
        process.destroyForcibly()
        children.forEach { it.destroyForcibly() }
    }

    /**
     * Drops the variables that tell git which repository to use: `git rev-parse --local-env-vars`
     * less the config ones, which carry the user's own settings. A process started from a git hook,
     * or from a shell inside one, inherits GIT_DIR and GIT_INDEX_FILE, and those win over the
     * directory git runs in: a `git init` or `git commit` meant for that directory lands in the
     * other repository instead.
     */
    fun forgetInheritedRepository(environment: MutableMap<String, String>) {
        REPOSITORY_GIT_ENV.forEach { environment.remove(it) }
    }

    private val REPOSITORY_GIT_ENV =
        listOf(
            "GIT_ALTERNATE_OBJECT_DIRECTORIES",
            "GIT_OBJECT_DIRECTORY",
            "GIT_DIR",
            "GIT_WORK_TREE",
            "GIT_IMPLICIT_WORK_TREE",
            "GIT_GRAFT_FILE",
            "GIT_INDEX_FILE",
            "GIT_NO_REPLACE_OBJECTS",
            "GIT_REPLACE_REF_BASE",
            "GIT_PREFIX",
            "GIT_SHALLOW_FILE",
            "GIT_COMMON_DIR",
        )
}
