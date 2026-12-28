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

import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Text written by strangers must not drive the terminal of whoever reads it. */
class OutputTerminalTest {
    private val realOut = System.out
    private val realErr = System.err
    private val realMode = Output.mode
    private val hostile = "hi\u001B]0;owned\u0007\u001B[2J\u009B1A\rbye"

    @AfterTest
    fun restore() {
        System.setOut(realOut)
        System.setErr(realErr)
        Output.mode = realMode
    }

    private fun captured(
        mode: Output.Mode,
        work: () -> Unit,
    ): String {
        val bytes = ByteArrayOutputStream()
        val stream = PrintStream(bytes, true, Charsets.UTF_8)
        System.setOut(stream)
        System.setErr(stream)
        Output.mode = mode
        work()
        return bytes.toString(Charsets.UTF_8)
    }

    private fun assertHarmless(text: String) {
        assertFalse(text.any { it != '\n' && it != '\t' && it.isISOControl() }, text.map { it.code }.toString())
        assertContains(text, "bye")
    }

    @Test
    fun textShowsControlCharactersInsteadOfSendingThem() {
        assertHarmless(captured(Output.Mode.TEXT) { Output.emit(mapOf("content" to hostile, "list" to listOf(hostile, mapOf(hostile to hostile, "b" to hostile)))) })
        assertHarmless(captured(Output.Mode.TEXT) { Output.emit(mapOf("x" to 1)) { hostile } })
        assertHarmless(captured(Output.Mode.TEXT) { Output.warn(hostile) })
        assertHarmless(captured(Output.Mode.TEXT) { val _ = Output.error("runtime", hostile, mapOf("relay" to hostile, "relay_errors" to mapOf("a" to hostile))) })
    }

    @Test
    fun jsonKeepsTheTextAsItWas() {
        val json = CliJson.parse(captured(Output.Mode.JSON) { Output.emit(mapOf("content" to hostile)) }.trim())
        assertEquals(mapOf("content" to hostile), CliJson.toPlain(json))
    }

    @Test
    fun ordinaryTextAndOurColoursStay() {
        assertEquals("a\tb\nc \u00E9 \uD83D\uDE00", "a\tb\r\nc \u00E9 \uD83D\uDE00".forTerminal())
        assertEquals("\u001B[1mbold\u001B[0m", "\u001B[1mbold\u001B[0m".forTerminal(keepColor = true))
        assertFalse('\u001B' in "\u001B[1mbold".forTerminal())
    }
}
