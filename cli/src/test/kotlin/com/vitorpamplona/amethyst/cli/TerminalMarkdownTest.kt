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

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TerminalMarkdownTest {
    private val escapes = Regex("\\u001b\\[[0-9;]*m")

    private fun plain(
        markdown: String,
        width: Int = 40,
    ) = TerminalMarkdown(Ansi(false), width).render(markdown)

    @Test
    fun wrapsParagraphsAndHangsLists() {
        val text = plain("Relays MAY reject events for any reason they like, or none.\n\n- a list item long enough to need a second line\n- two\n  1. three")

        assertEquals(
            """
            Relays MAY reject events for any reason
            they like, or none.

            • a list item long enough to need a
              second line
            • two
              1. three
            """.trimIndent(),
            text,
        )
    }

    @Test
    fun joinsWrappedSourceLinesAndLeavesCodeAndTablesAlone() {
        val code = """{"kind": 1, "content": "a line much longer than the terminal is wide"}"""
        val text = plain("one\ntwo\n\n```json\n$code\n```\n\n| a | b |\n|---|---|")

        assertEquals("one two\n\n    $code\n\n| a | b |\n|---|---|", text)
    }

    @Test
    fun titlesLinksAndCodeSpans() {
        val text = plain("NIP-01\n======\n\n## Events\n\nSee [BIP](https://example.com/b) and [NIP-19](19.md), kind `1` and **MUST**.", 100)

        assertEquals("NIP-01\n\nEvents\n\nSee BIP <https://example.com/b> and NIP-19, kind 1 and MUST.", text)
    }

    @Test
    fun coloursDoNotCountAsWidthNorLeakAcrossLines() {
        val markdown = "a **bold phrase that is long** and `some code` in one paragraph of many words"
        val coloured = TerminalMarkdown(Ansi(true), 30).render(markdown)

        assertEquals(plain(markdown, 30), escapes.replace(coloured, ""))
        assertTrue(coloured.lines().all { line -> escapes.findAll(line).count() % 2 == 0 }, coloured)
        assertContains(coloured, "\u001b[1m")
    }

    @Test
    fun aPageCannotDriveTheTerminal() {
        assertFalse(plain("evil \u001b]0;title\u0007 text\n\n```\n\u001b[2J\n```").any { it.isISOControl() && it != '\n' })
    }
}
