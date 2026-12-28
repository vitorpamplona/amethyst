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
package com.vitorpamplona.amethyst.cli.secrets

import com.vitorpamplona.amethyst.cli.withoutKeys
import com.vitorpamplona.quartz.utils.Log
import java.io.Console
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * Asks the person at the terminal, on stderr so that stdout stays the result, and also while stdin or
 * stdout is a pipe: then the answer is read from `/dev/tty`, with echo off for a secret.
 *
 * Every function answers null when there is nobody to ask: no controlling terminal (cron, CI, an
 * agent), or a system without `/dev/tty` and `stty` whose console is redirected (Windows).
 */
object TerminalPrompt {
    private const val TAG = "TerminalPrompt"
    private const val STTY_SECS = 5L
    private val TTY = File("/dev/tty")

    /** Answers prompts in place of the terminal. Only tests set it. */
    internal var answers: ((prompt: String, hidden: Boolean) -> String?)? = null

    /** A line that is not shown while it is typed. */
    fun secret(prompt: String): String? = ask(prompt, hidden = true)

    fun line(prompt: String): String? = ask(prompt, hidden = false)

    /** A yes/no question; null when there is nobody to ask. Anything but `y` or `yes` is no. */
    fun confirm(question: String): Boolean? = line("$question [y/N] ")?.trim()?.lowercase()?.let { it == "y" || it == "yes" }

    private fun ask(
        prompt: String,
        hidden: Boolean,
    ): String? {
        answers?.let { return it(prompt, hidden) }
        val console = System.console()?.takeIf(::isTerminal)
        if (console != null) {
            System.err.print(prompt)
            System.err.flush()
            return if (hidden) console.readPassword()?.concatToString() else console.readLine()
        }
        return try {
            FileInputStream(TTY).use { if (hidden) withoutEcho { askOn(it, prompt) } else askOn(it, prompt) }
        } catch (e: IOException) {
            // No such device: the process has no controlling terminal.
            Log.d(TAG) { "no terminal to ask on: ${e.message}" }
            null
        }
    }

    /**
     * Whether [console] has a terminal on both ends. Before JDK 22 `System.console()` is null otherwise;
     * since then it is not, and `isTerminal`, which 21 does not have, says so.
     */
    private fun isTerminal(console: Console): Boolean =
        try {
            Console::class.java.getMethod("isTerminal").invoke(console) as? Boolean ?: true
        } catch (e: NoSuchMethodException) {
            true
        }

    private fun askOn(
        tty: InputStream,
        prompt: String,
    ): String? {
        System.err.print(prompt)
        System.err.flush()
        val line = mutableListOf<Byte>()
        while (true) {
            val byte = tty.read()
            if (byte < 0 && line.isEmpty()) return null
            if (byte < 0 || byte == '\n'.code) break
            line.add(byte.toByte())
        }
        return line.toByteArray().decodeToString().removeSuffix("\r")
    }

    /**
     * Runs [read] with the terminal's echo off, and puts the terminal back as it was even when Ctrl-C ends
     * the process. Without a working `stty` it reads nothing: a secret must not appear as it is typed.
     */
    private fun withoutEcho(read: () -> String?): String? {
        val before = stty("-g") ?: return null
        val restore = Thread { stty(before) }
        Runtime.getRuntime().addShutdownHook(restore)
        try {
            if (stty("-echo") == null) return null
            return read()
        } finally {
            stty(before)
            System.err.println()
            try {
                Runtime.getRuntime().removeShutdownHook(restore)
            } catch (e: IllegalStateException) {
                Log.d(TAG) { "shutting down: the hook restores the terminal" }
            }
        }
    }

    /** `stty` on the controlling terminal: its output, or null when it failed. */
    private fun stty(argument: String): String? =
        try {
            val process =
                ProcessBuilder("stty", argument)
                    .withoutKeys()
                    .redirectInput(TTY)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
            val said =
                process.inputStream
                    .bufferedReader()
                    .readText()
                    .trim()
            said.takeIf { process.waitFor(STTY_SECS, TimeUnit.SECONDS) && process.exitValue() == 0 }
        } catch (e: IOException) {
            Log.w(TAG, "could not run stty", e)
            null
        }
}
