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

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a pipe or a script sees of amy as a whole: a closed stdout, `--jsonl`, and what a wrong `--account` leaves behind. */
class CliProcessTest {
    private val realStdout = System.out

    @AfterTest
    fun restore() = System.setOut(realStdout)

    private class Closed : OutputStream() {
        override fun write(b: Int) = throw IOException("Broken pipe")
    }

    @Test
    fun aClosedStdoutEndsTheRunWith141AndNoError() {
        System.setOut(PrintStream(Closed()))
        assertEquals(141, runCli(arrayOf("key", "generate")))
        assertEquals(141, runCli(arrayOf("decode", NOTE, NOTE)))
    }

    @Test
    fun jsonlPrintsTheBareEventAndIsRefusedWhereThereIsNone() =
        withSharedAmyHome {
            assertEquals(0, amy("--account", "a", "--secret-backend", "plaintext", "init").exit)
            val r = amy("--jsonl", "--secret-backend", "plaintext", "event", "--kind", "1", "--content", "hi")
            assertEquals(0, r.exit, r.stderr)
            assertEquals("hi", JsonNode.parse(r.stdoutLines.single())["content"].asText())
            assertEquals(2, amy("--jsonl", "whoami").exit)
        }

    @Test
    fun aMistypedAccountIsAnErrorAndLeavesNothingBehind() =
        withSharedAmyHome { home ->
            assertEquals(0, amy("--account", "alice", "--secret-backend", "plaintext", "init").exit)
            for (command in listOf(arrayOf("use", "alcie"), arrayOf("--account", "alcie", "store", "stat"), arrayOf("--account", "alcie", "notes", "post", "x"))) {
                val r = amy("--json", *command)
                assertEquals(1, r.exit, r.stderr)
                val error = JsonNode.parse(r.stderr.lines().first { it.startsWith("{") })
                assertEquals("no_account", error["error"].asText())
                assertEquals("alice", error["did_you_mean"].asText())
            }
            assertEquals("no_identity", JsonNode.parse(amy("--json", "--account", "alcie", "whoami").stderr.lines().first { it.startsWith("{") })["error"].asText())
            assertFalse(File(home, ".amy/alcie").exists())
            assertEquals(0, amy("whoami").exit, "the only account is still picked by itself")
        }

    @Test
    fun aDirectoryWithoutAnIdentityIsNoAccount() =
        withSharedAmyHome { home ->
            assertEquals(0, amy("--account", "alice", "--secret-backend", "plaintext", "init").exit)
            assertTrue(File(home, ".amy/leftover").mkdirs())
            assertEquals(0, amy("whoami").exit)
            File(home, ".amy/current").writeText("leftover")
            assertEquals(2, amy("whoami").exit)
            assertEquals(1, amy("use", "leftover").exit)
        }

    @Test
    fun whatAmyCreatesIsOwnerOnly() =
        withSharedAmyHome { home ->
            fun mode(path: String) = PosixFilePermissions.toString(Files.getPosixFilePermissions(File(home, path).toPath()))
            assertEquals(0, amy("store", "stat").exit)
            assertEquals("rwx------", mode(".amy"))
            assertEquals("rwx------", mode(".amy/shared"))
            assertEquals(0, amy("--account", "alice", "--secret-backend", "plaintext", "init").exit)
            assertEquals("rwx------", mode(".amy/alice"))
            assertEquals("rw-------", mode(".amy/alice/identity.json"))
            val marmot = amy("--secret-backend", "plaintext", "marmot", "group", "list")
            assertEquals(0, marmot.exit, marmot.stderr)
            val open = File(home, ".amy").walkTopDown().maxDepth(2).filter { it.isDirectory && Files.getPosixFilePermissions(it.toPath()).size != 3 }
            assertEquals(emptyList(), open.toList())
        }

    private companion object {
        const val NOTE = "npub180cvv07tjdrrgpa0j7j7tmnyl2yr6yr7l8j4s3evf6u64th6gkwsyjh6w6"
    }
}
