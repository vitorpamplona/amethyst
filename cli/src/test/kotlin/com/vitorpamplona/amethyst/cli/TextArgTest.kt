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

import com.vitorpamplona.amethyst.cli.commands.TextArg
import java.io.File
import java.io.InputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A verb's text: where it comes from, that it arrives as it was given, and that nobody waits for a pipe that isn't meant for them. */
class TextArgTest {
    private val realStdin = System.`in`

    @AfterTest
    fun restore() = System.setIn(realStdin)

    private fun pipe(text: String) = System.setIn(text.byteInputStream())

    private fun at(vararg argv: String) = TextArg.at(Args(arrayOf(*argv)), 0)

    /** A pipe someone holds open: reading it is the hang this test stands for. */
    private object NeverRead : InputStream() {
        override fun read(): Int = throw AssertionError("stdin was read")
    }

    @Test
    fun anArgumentIsTakenAsItIsWithoutLookingAtStdin() {
        System.setIn(NeverRead)
        assertEquals("  hi \n", at("  hi \n").orStdin("text"))
        assertEquals("", at("").orStdin("text"))
        assertNull(at().orNull(), "an optional text never waits for stdin")
    }

    @Test
    fun aDashOrNoTextReadsStdinLessOneLineBreak() {
        for (typed in listOf(arrayOf("-"), arrayOf("--file", "-"), arrayOf())) {
            pipe("  two\nlines \n\n")
            assertEquals("  two\nlines \n", at(*typed).orStdin("text"))
        }
        pipe("windows\r\n")
        assertEquals("windows", at("-").orNull())
    }

    @Test
    fun aFileIsTakenAsItIsAndGivenAlone() {
        val file = File.createTempFile("amy-text", ".md")
        try {
            file.writeText("-\n")
            assertEquals("-\n", at("--file", file.path).orNull())
            assertFailsWith<BadArgs> { at("text", "--file", file.path) }
            assertFailsWith<BadArgs> { at("--file", file.path + ".missing").orNull() }
        } finally {
            assertTrue(file.delete())
        }
    }

    @Test
    fun anIssueWithoutABodyIsRefusedUnlessAskedFor() =
        withSharedAmyHome {
            assertEquals(0, amy("--account", "a", "--secret-backend", "plaintext", "init").exit)
            val r = amyPiped("\n", "--secret-backend", "plaintext", "git", "issue", "30617:$KEY:repo", "--subject", "s")
            assertEquals(2, r.exit)
            assertTrue("body is empty" in r.stderr, r.stderr)
            assertEquals(2, amyPiped("", "--secret-backend", "plaintext", "notes", "post").exit)
            assertEquals(2, amyPiped(" ", "--secret-backend", "plaintext", "notes", "reply", KEY).exit)
        }

    @Test
    fun encryptKeepsEverySpace() =
        withSharedAmyHome {
            val plain = arrayOf("--json", "--account", "a", "--secret-backend", "plaintext")
            val me = JsonNode.parse(amy(*plain, "init").stdoutLines.single())["npub"].asText()

            fun roundTrip(r: CliResult): String {
                assertEquals(0, r.exit, r.stderr)
                val ciphertext = JsonNode.parse(r.stdoutLines.single())["ciphertext"].asText()
                return JsonNode.parse(amyPiped("$ciphertext\n", *plain, "decrypt", "--from", me).stdoutLines.single())["plaintext"].asText()
            }
            assertEquals("  padded \n", roundTrip(amy(*plain, "encrypt", "--to", me, "  padded \n")))
            assertEquals(" two\n ", roundTrip(amyPiped(" two\n \n", *plain, "encrypt", "--to", me)))
            assertEquals(2, amyPiped("", *plain, "encrypt", "--to", me).exit)
        }

    private companion object {
        const val KEY = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"
    }
}
