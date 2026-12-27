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

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals

class LocalPatchesTest {
    private fun git(
        dir: File,
        vararg args: String,
        input: String? = null,
    ): String {
        val result = LocalCommands.run(dir, listOf("git", "-c", "user.name=José", "-c", "user.email=j@x.example") + args, input = input)
        check(result.code == 0) { result.output }
        return result.output.trim()
    }

    /** Git gives a commit's size in bytes, and text past ASCII is fewer characters than that. */
    @Test
    fun everySignatureIsReadPastNonAsciiText() =
        runBlocking<Unit> {
            assumeTrue(LocalCommands.run(File("."), listOf("git", "--version")).code == 0)
            val dir = createTempDirectory("patches").toFile()
            try {
                git(dir, "init", "-q")
                git(dir, "commit", "-q", "--allow-empty", "-m", "root")
                val base = git(dir, "rev-parse", "HEAD")
                var parent = base
                for (i in 1..3) {
                    File(dir, "f").writeText("$i")
                    git(dir, "add", "f")
                    val tree = git(dir, "write-tree")
                    val who = "José Ñandú <j@x.example> 170000000$i +0000"
                    val raw = "tree $tree\nparent $parent\nauthor $who\ncommitter $who\ngpgsig SIG$i\n line$i\n\ncambio número $i ✨\n"
                    parent = git(dir, "hash-object", "-t", "commit", "-w", "--stdin", input = raw)
                }
                git(dir, "reset", "-q", "--hard", parent)
                assertEquals(listOf("SIG1\nline1", "SIG2\nline2", "SIG3\nline3"), LocalPatches.read(dir, base, null)?.map { it.pgpSignature })
            } finally {
                dir.deleteRecursively()
            }
        }
}
