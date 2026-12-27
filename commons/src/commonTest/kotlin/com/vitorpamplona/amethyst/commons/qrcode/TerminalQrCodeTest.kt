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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TerminalQrCodeTest {
    private val address = "bunker://83f3b2ae6aa368e8275397b9c26cf550101d63ebaab900d19dd4a4429f5ad8f5?relay=wss%3A%2F%2Frelay.example%2F&secret=0s8j2djs"

    /** The modules a scanner sees: true is dark. */
    private fun read(
        code: TerminalQrCode,
        colors: Boolean,
    ): List<List<Boolean>> =
        code.lines.flatMap { line ->
            val cells = line.replace(Regex("\u001b\\[[0-9;]*m"), "")
            assertEquals(code.columns, cells.length)
            listOf("\u2588\u2580", "\u2588\u2584").map { inked -> cells.map { (it in inked) == colors } }
        }

    @Test
    fun theCodeIsWholeAndHasItsQuietZone() {
        val expected = assertNotNull(QrEncoder.encode(address, QrEncoder.Level.L))
        for (colors in listOf(true, false)) {
            val code = assertNotNull(renderQrForTerminal(address, colors))
            assertEquals(expected.width + 8, code.columns)
            val seen = read(code, colors)
            for (y in 0 until expected.height + 8) {
                for (x in 0 until code.columns) {
                    val inside = x - 4 in 0 until expected.width && y - 4 in 0 until expected.height
                    assertEquals(inside && expected[x - 4, y - 4], seen[y][x], "($x, $y) colors=$colors")
                }
            }
        }
    }

    @Test
    fun colorsAreSetAndResetOnEveryLine() {
        val code = assertNotNull(renderQrForTerminal(address, colors = true))
        assertTrue(code.lines.all { it.startsWith("\u001b[") && it.endsWith("\u001b[0m") })
        assertTrue(assertNotNull(renderQrForTerminal(address, colors = false)).lines.none { '\u001b' in it })
    }

    @Test
    fun whatFitsNoCodeIsNull() {
        assertNull(renderQrForTerminal("", colors = true))
        assertNull(renderQrForTerminal("a".repeat(5_000), colors = true))
    }
}
