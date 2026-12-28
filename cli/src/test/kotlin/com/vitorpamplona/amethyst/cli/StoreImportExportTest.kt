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

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `amy store import` and `store export`: events in and out of the shared store as NDJSON. */
class StoreImportExportTest {
    private val signer = NostrSignerSync(KeyPair())
    private val events = List(3) { signer.sign(TextNoteEvent.build("note $it", createdAt = 1_700_000_000L + it)) }

    @Test
    fun whatGoesInComesOut() {
        val exported =
            withSharedAmyHome { home ->
                val source = File(home, "in.ndjson").apply { writeText(events.joinToString("\n") { it.toJson() }) }
                val imported = JsonNode.parse(amy("--json", "store", "import", source.path).stdout)
                assertEquals(3, imported["imported"].asInt())
                assertEquals(0, imported["invalid"].asInt())

                val target = File(home, "out.ndjson").apply { writeText("old") }
                assertEquals(3, JsonNode.parse(amy("--json", "store", "export", target.path).stdout)["exported"].asInt())
                val piped = amy("store", "export", "-")
                assertEquals(target.readLines(), piped.stdoutLines, "stdout holds the events and nothing else")
                assertContains(piped.stderr, "3 events")
                assertFalse(home.listFiles().orEmpty().any { it.name.endsWith(".tmp") })
                target
                    .readLines()
                    .map { JsonNode.parse(it)["id"].asText() }
                    .toSet()
            }
        assertEquals(events.map { it.id }.toSet(), exported)
    }

    @Test
    fun aForgedEventIsLeftOutAndABrokenFileIsRefusedWhole() =
        withSharedAmyHome { home ->
            val forged = events[0].toJson().replace("note 0", "note x")
            val mixed = File(home, "mixed").apply { writeText(forged + "\n" + events[1].toJson()) }
            val result = JsonNode.parse(amy("--json", "store", "import", mixed.path).stdout)
            assertEquals(1, result["imported"].asInt())
            assertEquals(1, result["invalid"].asInt())

            val broken = File(home, "broken").apply { writeText(events[2].toJson() + "\nnot json") }
            val refused = amy("--json", "store", "import", broken.path)
            assertEquals(2, refused.exit)
            assertContains(refused.stderr, "line 2")
            assertEquals(1, amy("store", "export", "-").stdoutLines.size, "the good line of a broken file was stored")
            assertEquals(2, amy("store", "export", File(home, "none/out").path).exit)
        }

    /** Replacing the target is for files: a fifo or a device has to be written to, and a link kept. */
    @Test
    fun anExportKeepsWhatItsTargetIs() =
        withSharedAmyHome { home ->
            val source = File(home, "in.ndjson").apply { writeText(events.joinToString("\n") { it.toJson() }) }
            assertEquals(0, amy("store", "import", source.path).exit)

            val real = File(home, "real").apply { writeText("old") }
            Files.setPosixFilePermissions(real.toPath(), PosixFilePermissions.fromString("rw-r--r--"))
            val link = Files.createSymbolicLink(File(home, "link").toPath(), real.toPath())
            assertEquals(0, amy("store", "export", link.toString()).exit)
            assertTrue(Files.isSymbolicLink(link))
            assertEquals(3, real.readLines().size)
            assertEquals("rw-r--r--", PosixFilePermissions.toString(Files.getPosixFilePermissions(real.toPath())))

            val fifo = File(home, "fifo")
            assertEquals(0, ProcessBuilder("mkfifo", fifo.path).start().waitFor())
            val read = CompletableFuture.supplyAsync { fifo.readLines() }
            assertEquals(0, amy("store", "export", fifo.path).exit)
            assertEquals(3, read.get(10, TimeUnit.SECONDS).size)
            assertFalse(fifo.isFile, "the fifo is still one")
        }

    @Test
    fun aVerbThatTakesNothingRefusesWhatItIsGiven() =
        withSharedAmyHome {
            for (verb in listOf("stat", "sweep-expired", "scrub", "compact", "reindex-fts")) {
                assertEquals(2, amy("store", verb, "--dry-run").exit, verb)
                assertEquals(2, amy("store", verb, "extra").exit, verb)
            }
        }
}
