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
package com.vitorpamplona.amethyst.commons.nip34Git.local

import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class LocalCommandsTest {
    private val here = File(".").absoluteFile

    @Test
    fun aCommandThatAnswersWhileItReadsDoesNotHang() {
        assumeTrue(File("/bin/cat").canExecute())
        // Far past what the two pipes hold, so writing it all before reading any would wait forever.
        val input = "0123456789\n".repeat(200_000)
        val result = LocalCommands.run(here, listOf("cat"), timeoutSeconds = 20, input = input)
        assertEquals(0, result.code)
        assertEquals(input.length, result.output.length)
    }

    @Test
    fun aCommandThatNeverReadsStillTimesOut() {
        assumeTrue(File("/bin/sleep").canExecute())
        assertEquals(-1, LocalCommands.run(here, listOf("sleep", "30"), timeoutSeconds = 1, input = "x".repeat(1_000_000)).code)
    }
}
