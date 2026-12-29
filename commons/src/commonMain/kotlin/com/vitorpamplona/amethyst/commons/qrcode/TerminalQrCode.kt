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
package com.vitorpamplona.amethyst.commons.qrcode

/** A QR code as lines of text, two rows of modules to a line, for a terminal. */
class TerminalQrCode(
    val lines: List<String>,
    /** How many columns each line fills on screen. */
    val columns: Int,
)

/** The light border a scanner needs around the code (ISO/IEC 18004). */
private const val QUIET_MODULES = 4

private const val BLACK_ON_WHITE = "\u001b[38;5;16;48;5;231m"
private const val RESET = "\u001b[0m"

/**
 * [contents] as a QR code drawn with half blocks, or null when it does not fit one. Error correction
 * L, since a screen has no scratches and a smaller code fits more terminals.
 *
 * With [colors] it is black on white whatever the terminal's theme. Without, it is drawn for light
 * text on a dark background, as most terminals are.
 */
fun renderQrForTerminal(
    contents: String,
    colors: Boolean,
): TerminalQrCode? {
    if (contents.isEmpty()) return null
    val matrix = QrEncoder.encode(contents, QrEncoder.Level.L) ?: return null
    val columns = matrix.width + 2 * QUIET_MODULES
    val rows = matrix.height + 2 * QUIET_MODULES

    // What is painted in the text's color: the dark modules, or without colors the light ones.
    fun painted(
        x: Int,
        y: Int,
    ): Boolean {
        val dark = (x - QUIET_MODULES) in 0 until matrix.width && (y - QUIET_MODULES) in 0 until matrix.height && matrix[x - QUIET_MODULES, y - QUIET_MODULES]
        return dark == colors
    }

    val lines =
        (0 until rows step 2).map { y ->
            buildString {
                if (colors) append(BLACK_ON_WHITE)
                for (x in 0 until columns) {
                    val top = painted(x, y)
                    // The last line's lower half is below the border: left as the terminal has it.
                    val bottom = if (y + 1 < rows) painted(x, y + 1) else false
                    append(
                        when {
                            top && bottom -> '\u2588'
                            top -> '\u2580'
                            bottom -> '\u2584'
                            else -> ' '
                        },
                    )
                }
                if (colors) append(RESET)
            }
        }
    return TerminalQrCode(lines, columns)
}
