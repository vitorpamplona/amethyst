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

import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Output
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/**
 * Starts a media player on the user's machine: always an argument list, never a shell, because the
 * url it plays was written by a stranger.
 */
internal object ExternalPlayer {
    class Player(
        val command: List<String>,
        /** It hands the url to another program and ends, so waiting for it says nothing. */
        val opensOnly: Boolean = false,
    ) {
        val name: String get() = File(command.first()).name
    }

    private val KNOWN =
        listOf(
            Player(listOf("mpv", "--no-video")),
            Player(listOf("vlc", "--intf", "dummy", "--play-and-exit")),
            Player(listOf("ffplay", "-nodisp", "-autoexit")),
            Player(listOf("open"), opensOnly = true),
            Player(listOf("xdg-open"), opensOnly = true),
        )

    /** `--player CMD` (a program and its arguments, split as a shell would), else the first of [KNOWN] on the PATH. */
    fun find(
        asked: String?,
        path: String = System.getenv("PATH").orEmpty(),
    ): Player? {
        if (asked == null) return KNOWN.firstOrNull { onPath(it.command.first(), path) }
        val words = CommandLine.split(asked, "--player")
        if (!onPath(words.first(), path)) throw BadArgs("--player: no program named ${words.first()} here")
        return Player(words)
    }

    private fun onPath(
        program: String,
        path: String,
    ): Boolean {
        if (File.separatorChar in program) return File(program).canExecute()
        return path.split(File.pathSeparatorChar).any { it.isNotEmpty() && File(it, program).let { file -> file.isFile && file.canExecute() } }
    }

    /** Plays [url] to its end and returns the player's exit code. It dies with amy, and never writes to amy's stdout under `--json`. */
    fun play(
        player: Player,
        url: String,
    ): Int {
        val builder = ProcessBuilder(player.command + url).inheritIO()
        if (Output.mode != Output.Mode.TEXT) builder.redirectOutput(ProcessBuilder.Redirect.PIPE)
        val process =
            try {
                builder.start()
            } catch (e: IOException) {
                System.err.println("[cli] could not start ${player.name}: ${e.message}")
                return 127
            }
        val killer = Thread { stop(process) }
        Runtime.getRuntime().addShutdownHook(killer)
        val pump = if (Output.mode != Output.Mode.TEXT) thread(isDaemon = true) { process.inputStream.copyTo(System.err) } else null
        try {
            val code = process.waitFor()
            pump?.join(1_000)
            return code
        } catch (e: InterruptedException) {
            stop(process)
            throw e
        } finally {
            val _ = runCatching { Runtime.getRuntime().removeShutdownHook(killer) }
        }
    }

    private fun stop(process: Process) {
        process.descendants().forEach { it.destroy() }
        process.destroy()
    }
}
