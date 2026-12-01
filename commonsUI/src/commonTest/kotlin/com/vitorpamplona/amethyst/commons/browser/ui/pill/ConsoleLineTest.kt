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
package com.vitorpamplona.amethyst.commons.browser.ui.pill

import kotlin.test.Test
import kotlin.test.assertEquals

class ConsoleLineTest {
    @Test
    fun aLineCopiesWithItsSource() {
        assertEquals("ERROR: boom (https://a.example/app.js:12)", ConsoleLine(ConsoleLine.Level.ERROR, "boom", "https://a.example/app.js", 12).formatted())
        assertEquals("LOG: hi", ConsoleLine(ConsoleLine.Level.LOG, "hi").formatted())
    }

    @Test
    fun theOldestLinesGoPastTheCap() {
        var lines = emptyList<ConsoleLine>()
        repeat(ConsoleLine.MAX_LINES + 3) { lines = ConsoleLine.append(lines, ConsoleLine(ConsoleLine.Level.LOG, "$it")) }
        assertEquals(ConsoleLine.MAX_LINES, lines.size)
        assertEquals("3", lines.first().message)
        assertEquals("${ConsoleLine.MAX_LINES + 2}", lines.last().message)
    }
}
