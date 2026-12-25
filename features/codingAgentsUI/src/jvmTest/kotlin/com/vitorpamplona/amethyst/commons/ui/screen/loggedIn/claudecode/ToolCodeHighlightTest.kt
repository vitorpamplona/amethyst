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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import com.vitorpamplona.amethyst.commons.ui.markdown.CodeColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ToolCodeHighlightTest {
    private val colors = CodeColors.Dark
    private val gutter = Color(0xFF777777)

    /** The text of [text] drawn in [color], each run on its own. */
    private fun runs(
        text: AnnotatedString,
        color: Color,
    ) = text.spanStyles.filter { it.item.color == color }.map { text.text.substring(it.start, it.end) }

    @Test
    fun languageComesFromTheFileName() {
        assertEquals("kt", languageOfPath("amethyst/src/Main.kt"))
        assertEquals("py", languageOfPath("/tmp/run.py"))
        assertEquals("json", languageOfPath("package.json"))
        assertEquals("dockerfile", languageOfPath("docker/Dockerfile"))
        assertNull(languageOfPath("README.md"))
        assertNull(languageOfPath("LICENSE"))
    }

    @Test
    fun lineNumbersStayGrayAndTheCodeIsColored() {
        val read = "1\tval x = \"hi\"\n2\tfun go() = 42\n"
        val out = highlightToolOutput(read, "kotlin", colors, gutter, numbered = true)

        assertEquals(read, out.text)
        assertEquals(listOf("1\t", "2\t"), runs(out, gutter))
        assertEquals(listOf("\"hi\""), runs(out, colors.string))
        assertEquals(listOf("42"), runs(out, colors.number))
        assertTrue("val" in runs(out, colors.keyword) && "fun" in runs(out, colors.keyword))
    }

    @Test
    fun aCommentAcrossLinesSkipsTheNumbersBetween() {
        val read = "    1→/* one\n    2→   two */ val y = 1"
        val out = highlightToolOutput(read, "kotlin", colors, gutter, numbered = true)

        assertEquals(listOf("    1→", "    2→"), runs(out, gutter))
        assertEquals(listOf("/* one", "   two */"), runs(out, colors.comment))
        assertEquals(listOf("1"), runs(out, colors.number))
    }

    @Test
    fun linesWithoutANumberStayPlain() {
        val read = "1\tval z = 3\n\nNote: \"file was truncated\""
        val out = highlightToolOutput(read, "kotlin", colors, gutter, numbered = true)

        assertEquals(listOf("1\t"), runs(out, gutter))
        assertEquals(emptyList(), runs(out, colors.string))
    }

    @Test
    fun unnumberedTextIsHighlightedWhole() {
        val out = highlightToolOutput("\$ git log --oneline # recent", "bash", colors, gutter, numbered = false)
        assertEquals(listOf("# recent"), runs(out, colors.comment))
    }

    @Test
    fun aBlockSeenBeforeIsReadyAtOnce() {
        val request = HighlightRequest("1\tval cached = 7", "kt", numbered = true, colors = colors, gutterColor = gutter)
        assertNull(ToolHighlights.peek(request))
        val made = ToolHighlights.get(request)
        assertSame(made, ToolHighlights.peek(request.copy()))
        assertNull(ToolHighlights.peek(request.copy(colors = CodeColors.Light)))
    }
}
