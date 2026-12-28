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
package com.vitorpamplona.amethyst.cli

import java.io.File
import java.io.InputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * amy as its own process, for what [amy] can't show in-process: a verb that serves until it is
 * interrupted, two of them on one `~/.amy`, and an interrupt. It runs this test's own classpath,
 * under [home], and with `AMY_LOCAL_ONLY` set, so nothing here can reach a public relay.
 */
class AmyProcess(
    home: File,
    vararg argv: String,
    env: Map<String, String> = emptyMap(),
) : AutoCloseable {
    val stdout = CopyOnWriteArrayList<String>()
    val stderr = CopyOnWriteArrayList<String>()

    private val process =
        ProcessBuilder(
            File(System.getProperty("java.home"), "bin/java").path,
            "-Damy.home=${home.absolutePath}",
            "-Djava.awt.headless=true",
            "-cp",
            System.getProperty("java.class.path"),
            "com.vitorpamplona.amethyst.cli.MainKt",
            *argv,
        ).apply {
            environment()["HOME"] = home.absolutePath
            environment()["AMY_LOCAL_ONLY"] = "1"
            environment().remove("XDG_RUNTIME_DIR")
            environment() += env
        }.start()

    private val readers = listOf(collect(process.inputStream, stdout), collect(process.errorStream, stderr))

    init {
        process.outputStream.close()
    }

    private fun collect(
        stream: InputStream,
        into: MutableList<String>,
    ) = thread(isDaemon = true) { stream.bufferedReader().forEachLine { into += it } }

    val isAlive: Boolean get() = process.isAlive

    /** Everything it printed so far, for a failed assertion. */
    fun log() = "stdout:\n${stdout.joinToString("\n")}\nstderr:\n${stderr.joinToString("\n")}"

    /** The [index]-th JSON line of stdout, once it is there. */
    fun json(
        index: Int = 0,
        timeoutMs: Long = 60_000,
    ): JsonNode {
        awaitThat("JSON line $index", timeoutMs) { stdout.size > index || !process.isAlive }
        readers.first().join(if (process.isAlive) 1 else 5_000)
        return JsonNode.parse(stdout.getOrNull(index) ?: error("amy printed no JSON line $index\n${log()}"))
    }

    fun awaitThat(
        what: String,
        timeoutMs: Long = 30_000,
        check: () -> Boolean,
    ) {
        val end = System.nanoTime() + timeoutMs * 1_000_000
        while (!check()) {
            if (System.nanoTime() > end) error("no $what in ${timeoutMs}ms\n${log()}")
            Thread.sleep(20)
        }
    }

    /** Waits for it to end by itself. */
    fun exit(timeoutMs: Long = 60_000): Int {
        if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) error("amy is still running after ${timeoutMs}ms\n${log()}")
        readers.forEach { it.join(5_000) }
        return process.exitValue()
    }

    /** Interrupts it (SIGTERM) and waits until it is gone. */
    fun interrupt() {
        process.destroy()
        exit()
    }

    /** SIGKILL: it gets to save nothing more. */
    fun kill() {
        process.destroyForcibly()
        exit()
    }

    override fun close() {
        if (!process.isAlive) return
        process.destroy()
        if (!process.waitFor(20, TimeUnit.SECONDS)) process.destroyForcibly()
        process.waitFor(5, TimeUnit.SECONDS)
    }
}
