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

import com.vitorpamplona.amethyst.cli.Ansi
import com.vitorpamplona.amethyst.cli.withoutKeys
import com.vitorpamplona.amethyst.commons.qrcode.renderQrForTerminal
import java.util.concurrent.TimeUnit

/** Draws an address as a QR code on stderr, so `--json` on stdout is not touched (`--qrcode`). */
object TerminalQr {
    fun print(address: String) {
        val code =
            renderQrForTerminal(address, colors = Ansi.forStream(isStderr = true).enabled)
                ?: return System.err.println("[qrcode] the address is too long for a QR code; name fewer relays")
        val width = terminalWidth()
        // A code that wraps can't be scanned, and pushes the address itself off the screen.
        if (width != null && width < code.columns) {
            return System.err.println("[qrcode] the code needs ${code.columns} columns and this terminal has $width: widen it, or name fewer relays")
        }
        System.err.println(code.lines.joinToString("\n"))
    }

    /** The terminal's columns, or null when there is none or it doesn't say. */
    private fun terminalWidth(): Int? {
        System.getenv("COLUMNS")?.toIntOrNull()?.let { return it }
        return try {
            val process = ProcessBuilder("/bin/sh", "-c", "stty size </dev/tty 2>/dev/null").withoutKeys().start()
            process.outputStream.close()
            val answer = process.inputStream.bufferedReader().readText()
            if (!process.waitFor(1, TimeUnit.SECONDS)) process.destroyForcibly()
            answer
                .trim()
                .substringAfter(' ', "")
                .toIntOrNull()
                ?.takeIf { it > 0 }
        } catch (e: Exception) {
            null
        }
    }
}
