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

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread

/** No usable `git` on this computer. */
class GitMissingException(
    message: String,
) : IOException(message)

/** A git command that had to work did not. */
class GitCommandException(
    val command: String,
    val output: GitOutput,
) : IOException("git $command: ${output.reason()}")

/** This output, or a [GitCommandException] naming [command] when git failed. */
fun GitOutput.orThrow(command: String): GitOutput = if (ok) this else throw GitCommandException(command, this)

/**
 * The user's `git` on this computer, run on the folder it is given whatever repository the caller
 * was started in. It never asks for a password and never writes to this program's stdout: what git
 * says about a transfer goes to [progress].
 *
 * A command with a [GitNetwork] reaches a server an event names, so it gets no saved credential, no
 * login window and no transport but http(s). [mayReach] refuses a URL before git starts, for a
 * caller limited to local hosts; with [direct] git also uses no proxy and follows no redirect, which
 * would leave those hosts.
 */
class LocalGit(
    private val program: String = "git",
    private val progress: OutputStream? = null,
    private val direct: Boolean = false,
    /** Environment variables git, its hooks and its filters must not see: the ones this program keeps a key in. */
    private val hidden: Set<String> = emptySet(),
    private val mayReach: (String) -> Boolean = { true },
) : GitRunner {
    private val running: MutableSet<Process> = ConcurrentHashMap.newKeySet()

    @Volatile private var stopped = false

    /** Ends every git that runs here and starts no other: for a program that is exiting, so that nothing it started writes on. */
    fun stop() {
        stopped = true
        end(running)
    }

    /** `git --version`, checked once: config from the environment needs git 2.31, a three-way apply on an index alone 2.32. */
    val version: String by lazy {
        val found = execute(File("."), listOf("--version"), null).stdout.trim()
        val numbers = VERSION.find(found)?.groupValues ?: throw GitMissingException("$program does not look like git: $found")
        val (major, minor) = numbers[1].toInt() to numbers[2].toInt()
        if (major < MIN_MAJOR || (major == MIN_MAJOR && minor < MIN_MINOR)) {
            throw GitMissingException("git $MIN_MAJOR.$MIN_MINOR or newer is needed, this is $major.$minor")
        }
        "$major.$minor"
    }

    override fun run(
        dir: File,
        args: List<String>,
        network: GitNetwork?,
        input: String?,
    ): GitOutput {
        if (network != null) {
            if (!GitSafety.isHttpUrl(network.url)) return GitOutput(REFUSED, "", "refusing ${network.url}: not a plain http(s) URL")
            if (!mayReach(network.url)) return GitOutput(REFUSED, "", "refusing ${network.url}: only local hosts may be reached")
        }
        version
        return execute(dir, args, network, input = input)
    }

    /** [run] on [index] instead of the repository's own, so a trial changes neither the index nor a file. */
    fun runOnIndex(
        dir: File,
        index: File,
        vararg args: String,
    ): GitOutput {
        version
        return execute(dir, args.toList(), null, index)
    }

    private fun execute(
        dir: File,
        args: List<String>,
        network: GitNetwork?,
        index: File? = null,
        input: String? = null,
    ): GitOutput {
        if (stopped) throw IOException("git was stopped: this program is exiting")
        val command = listOf(program) + (if (network == null) emptyList() else networkConfig(network)) + args
        val process =
            try {
                ProcessBuilder(command)
                    .directory(dir)
                    .apply {
                        environment().prepare(network)
                        index?.let { environment()["GIT_INDEX_FILE"] = it.absolutePath }
                    }.start()
            } catch (e: IOException) {
                if (!dir.isDirectory) throw IOException("$dir is not a directory", e)
                throw GitMissingException("could not run $program: is git installed? (${e.message})")
            }
        running += process
        try {
            // [stop] may have looked before this one was there to see.
            if (stopped) end(listOf(process))
            return finish(process, network, input)
        } finally {
            running -= process
        }
    }

    /** Feeds [process] its [input], and waits for it to end. */
    private fun finish(
        process: Process,
        network: GitNetwork?,
        input: String?,
    ): GitOutput {
        network?.activity?.started()
        // From another thread: git may answer before it has read everything, and both pipes have limits.
        thread(isDaemon = true, name = "git-input") {
            try {
                process.outputStream.use { stdin -> input?.let { stdin.write(it.toByteArray()) } }
            } catch (_: IOException) {
                // Git ended without reading it all: its exit code says what happened.
            }
        }
        val stdout = Capture(process.inputStream, null, keepAll = true, network?.activity)
        val stderr = Capture(process.errorStream, progress.takeIf { network?.showProgress == true }, keepAll = false, network?.activity)
        val finished =
            try {
                val timeout = network?.timeoutSeconds
                if (timeout == null) {
                    process.waitFor()
                    true
                } else {
                    process.waitFor(timeout, TimeUnit.SECONDS)
                }
            } catch (e: InterruptedException) {
                // The caller gave up: git goes too, with what it started.
                end(listOf(process))
                throw e
            }
        if (!finished) {
            end(listOf(process))
            return GitOutput(REFUSED, stdout.text(), "git timed out after ${network?.timeoutSeconds}s")
        }
        return GitOutput(process.exitValue(), stdout.text(), stderr.text())
    }

    private fun networkConfig(network: GitNetwork): List<String> {
        val settings =
            buildList {
                add("credential.helper=")
                add("submodule.recurse=false")
                add("http.lowSpeedLimit=$STALLED_BYTES_PER_SECOND")
                add("http.lowSpeedTime=$STALLED_SECONDS")
                // A redirect would carry the header, or the request, to another host.
                if (network.authorization != null || direct) add("http.followRedirects=false")
                if (direct) add("http.proxy=")
            }
        return settings.flatMap { listOf("-c", it) }
    }

    private fun MutableMap<String, String>.prepare(network: GitNetwork?) {
        forgetInheritedGitRepository()
        hidden.forEach { remove(it) }
        this["GIT_TERMINAL_PROMPT"] = "0"
        // Never an editor: nobody is there to close it.
        this["GIT_EDITOR"] = "true"
        this["GIT_SEQUENCE_EDITOR"] = "true"
        // Stable messages: some are parsed.
        this["LC_ALL"] = "C"
        if (direct) this["GIT_LFS_SKIP_SMUDGE"] = "1"
        if (network == null) return
        this["GCM_INTERACTIVE"] = "never"
        this["GIT_ASKPASS"] = ""
        this["SSH_ASKPASS"] = ""
        this["GIT_ALLOW_PROTOCOL"] = "http:https"
        // Never argv, which every user of this computer can read.
        network.authorization?.let { addConfig("http.${network.url}.extraHeader", "Authorization: $it") }
    }

    /** Adds to the config the environment already passes: an agent session's push guard is in there. */
    private fun MutableMap<String, String>.addConfig(
        key: String,
        value: String,
    ) {
        val next = this["GIT_CONFIG_COUNT"]?.toIntOrNull() ?: 0
        this["GIT_CONFIG_KEY_$next"] = key
        this["GIT_CONFIG_VALUE_$next"] = value
        this["GIT_CONFIG_COUNT"] = (next + 1).toString()
    }

    /**
     * Kills [processes] and what they started, and waits until they are gone: Windows deletes no folder
     * one of them still runs in. The parent goes first: one that sees its child die moves on to its next step.
     */
    private fun end(processes: Iterable<Process>) {
        val killed =
            processes.flatMap { process ->
                val children = process.descendants().toList()
                process.destroyForcibly()
                children.forEach { it.destroyForcibly() }
                children + process.toHandle()
            }
        try {
            CompletableFuture.allOf(*killed.map { it.onExit() }.toTypedArray()).get(STOP_MILLIS, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            // Killed already; the system is slow to say so.
        }
    }

    /** Reads a stream on a thread of its own, keeping all of it or its end, and passing it on to [tee]. */
    private class Capture(
        private val from: InputStream,
        private val tee: OutputStream?,
        private val keepAll: Boolean,
        private val activity: GitActivity?,
    ) {
        private val kept = ByteArrayOutputStream()

        private val reader =
            thread(isDaemon = true, name = "git-output") {
                try {
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        val n = from.read(buffer)
                        if (n < 0) break
                        activity?.heard()
                        tee?.run {
                            write(buffer, 0, n)
                            flush()
                        }
                        synchronized(kept) {
                            kept.write(buffer, 0, n)
                            if (!keepAll && kept.size() > KEPT_BYTES * 2) {
                                val tail = kept.toByteArray().let { it.copyOfRange(it.size - KEPT_BYTES, it.size) }
                                kept.reset()
                                kept.write(tail)
                            }
                        }
                    }
                } catch (_: IOException) {
                    // The process was stopped: what it said so far is kept.
                }
            }

        fun text(): String {
            // A child git left behind (a credential daemon) may hold the pipe open.
            reader.join(DRAIN_MILLIS)
            return synchronized(kept) { kept.toString(Charsets.UTF_8) }
        }
    }

    private companion object {
        const val REFUSED = -1
        const val MIN_MAJOR = 2
        const val MIN_MINOR = 32
        const val STALLED_BYTES_PER_SECOND = 1_000
        const val STALLED_SECONDS = 30
        const val BUFFER = 8_192
        const val KEPT_BYTES = 16_384
        const val DRAIN_MILLIS = 5_000L
        const val STOP_MILLIS = 2_000L
        val VERSION = Regex("git version (\\d+)\\.(\\d+)")
    }
}
