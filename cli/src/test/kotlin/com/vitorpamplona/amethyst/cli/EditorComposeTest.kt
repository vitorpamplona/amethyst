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

import com.vitorpamplona.amethyst.cli.commands.CommandLine
import com.vitorpamplona.amethyst.cli.commands.EditorCompose
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `--edit`: the user's own editor, started without a shell. */
class EditorComposeTest {
    private val dir = Files.createTempDirectory("amy-editor-test").toFile()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun script(body: String): String =
        File(dir, "tool.sh").run {
            writeText("#!/bin/sh\n$body\n")
            assertTrue(setExecutable(true))
            path
        }

    @Test
    fun aCommandIsSplitButNeverRunByAShell() {
        assertEquals(listOf("code", "--wait"), CommandLine.split("  code  --wait ", "x"))
        assertEquals(listOf("/a b/vim", "-c", "set tw=72", ""), CommandLine.split("'/a b/vim' -c \"set tw=72\" ''", "x"))
        assertEquals(listOf("vi", "$(rm", "-rf", "x);", "a b", "\\"), CommandLine.split("vi $(rm -rf x); a\\ b '\\'", "x"))
        assertFailsWith<BadArgs> { CommandLine.split("vi 'x", "x") }
        assertFailsWith<BadArgs> { CommandLine.split(" ", "x") }
    }

    @Test
    fun theDraftIsPrivateAndGoneAfterwards() {
        val seen = File(dir, "seen")
        val editor = script("echo \"\$2\" > '$seen'; ls -l \"\$2\" | cut -c1-10 >> '$seen'; echo added >> \"\$2\"")
        assertEquals("start\nadded\n", EditorCompose.edit("start\n", listOf(editor, "arg one")))
        val (path, mode) = seen.readLines()
        assertFalse(File(path).exists(), "the draft was deleted")
        assertEquals(PosixFilePermissions.toString(PosixFilePermissions.fromString("rw-------")), mode.drop(1))
    }

    @Test
    fun aDraftLeftAloneOrAFailedEditorGivesNothing() {
        assertNull(EditorCompose.edit("start", listOf("true")))
        assertNull(EditorCompose.edit("start", listOf(script("echo x >> \"\$1\"; exit 3"))))
        assertFailsWith<BadArgs> { EditorCompose.edit("start", listOf(File(dir, "missing").path)) }
    }

    @Test
    fun editNeedsAPersonAtATerminal() {
        listOf(arrayOf("notes", "post", "--edit"), arrayOf("--json", "notes", "post", "--edit"), arrayOf("notes", "post", "text", "--edit")).forEach { argv ->
            val r = amyPiped("", *argv)
            assertEquals(2, r.exit, r.stderr)
            assertTrue(r.stderr.contains("--edit"), r.stderr)
        }
    }
}
