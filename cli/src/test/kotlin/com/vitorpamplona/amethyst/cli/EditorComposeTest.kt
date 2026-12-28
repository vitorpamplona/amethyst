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
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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

    private fun compose(
        editor: List<String>,
        content: String = "start\n",
        keep: Boolean = false,
        work: suspend (String) -> Int,
    ) = runBlocking { EditorCompose.compose(content, { it }, keep, command = editor, work = work) }

    /** An editor that adds a line, and a note of the file it was given. */
    private fun adding(
        seen: File,
        exit: Int = 0,
    ) = listOf(script("echo \"\$1\" > '$seen'; ls -l \"\$1\" | cut -c1-10 >> '$seen'; echo added >> \"\$1\"; exit $exit"))

    @Test
    fun theDraftIsPrivateAndGoneOnceItIsPosted() {
        val seen = File(dir, "seen")
        var got: String? = null
        val exit =
            compose(adding(seen)) {
                got = it
                0
            }
        assertEquals(0, exit)
        assertEquals("start\nadded\n", got)
        val (path, mode) = seen.readLines()
        assertFalse(File(path).exists(), "the draft was deleted")
        assertEquals("rw-------", mode.drop(1))
    }

    /** An hour's text must outlive a relay that is down, a mistyped name or an editor that fails. */
    @Test
    fun whatWasWrittenOutlivesAnyFailure() {
        val seen = File(dir, "seen")

        fun kept(): String {
            val file = File(seen.readLines().first())
            assertTrue(file.isFile, "the draft is kept")
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())))
            return file.readText().also { file.delete() }
        }

        assertEquals(124, compose(adding(seen)) { 124 })
        assertEquals("start\nadded\n", kept())
        assertFailsWith<BadArgs> { compose(adding(seen)) { throw BadArgs("unknown user") } }
        assertEquals("start\nadded\n", kept())
        assertEquals(1, compose(adding(seen, exit = 3)) { 0 })
        assertEquals("start\nadded\n", kept())
        // A dry run posts nothing either.
        assertEquals(0, compose(adding(seen), keep = true) { 0 })
        assertEquals("start\nadded\n", kept())
    }

    @Test
    fun aDraftLeftAloneOrAFailedEditorPostsNothing() {
        assertEquals(1, compose(listOf("true")) { error("must not run") })
        assertEquals(1, compose(listOf(script("exit 3"))) { error("must not run") })
        assertFailsWith<BadArgs> { compose(listOf(File(dir, "missing").path)) { error("must not run") } }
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
