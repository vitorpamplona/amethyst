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

import com.vitorpamplona.amethyst.cli.commands.PublishSource
import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PassThroughPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Streams of events when something goes wrong halfway: a relay that stops, a reader that is slow, a run that is killed. */
class EventFlowTest {
    private class Server(
        val engine: RelayEngine,
        val relay: KtorRelay,
    ) {
        val url get() = relay.url

        fun ids(): Set<String> = runBlocking { engine.store.query<Event>(Filter()).mapTo(HashSet()) { it.id } }
    }

    private val servers = mutableListOf<Server>()
    private val dir = Files.createTempDirectory("amy-flow").toFile()
    private val signer = NostrSignerSync(KeyPair())

    private fun notes(count: Int): List<Event> = (1..count).map { signer.sign(TextNoteEvent.build("note $it", createdAt = 1_700_000_000L + it)) }

    private fun server(
        policy: (() -> PassThroughPolicy)? = null,
        events: List<Event> = emptyList(),
    ): Server {
        val url = "ws://127.0.0.1:77${80 + servers.size}/".normalizeRelayUrl()
        val engine = if (policy == null) RelayEngine(url = url) else RelayEngine(url = url, policyBuilder = { policy() })
        runBlocking { events.forEach { engine.store.insert(it) } }
        return Server(engine, KtorRelay(engine, host = "127.0.0.1", port = 0).start()).also { servers += it }
    }

    @AfterTest
    fun teardown() {
        servers.forEach {
            it.relay.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
            it.engine.close()
        }
        assertTrue(dir.deleteRecursively())
    }

    private fun file(
        name: String,
        events: List<Event> = emptyList(),
    ) = File(dir, name).also { it.writeText(events.joinToString("") { event -> event.toJson() + "\n" }) }

    private fun String.normalized() = normalizeRelayUrl().url

    private fun CliResult.json() = JsonNode.parse(stdoutLines.single())

    /** The numbers of [url] in the summary of a publish to several relays. */
    private fun CliResult.of(url: String) = json()["relays"].single { it["relay"].asText() == url.normalized() }

    // --- fetch --only-missing ---

    @Test
    fun aSlowReaderLosesNothingOfADifference() {
        val notes = notes(6_000)
        val relay = server(events = notes)
        // Longer than the six silent rounds after which quartz gives a relay up.
        val slow =
            object : ByteArrayOutputStream() {
                private var paused = false

                override fun write(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ) {
                    if (!paused) Thread.sleep(10_000)
                    paused = true
                    super.write(b, off, len)
                }
            }
        val r = amyWith("".byteInputStream(), slow, ByteArrayOutputStream(), "fetch", "--kind", "1", "--only-missing", file("empty").path, "--timeout", "1", "--relay", relay.url)
        assertEquals(0, r.exit, r.stderr)
        assertEquals(notes.map { it.id }, r.stdoutLines.map { JsonNode.parse(it)["id"].asText() }.sortedBy(notes.withIndex().associate { it.value.id to it.index }::getValue))
    }

    private class CountingIds(
        private val asked: AtomicInteger,
        private val refuse: Boolean = false,
    ) : PassThroughPolicy() {
        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> {
            // The id of quartz's keep-alive subscription is no event's.
            val ids = cmd.filters.sumOf { filter -> filter.ids.orEmpty().count { it != "f".repeat(64) } }
            asked.addAndGet(ids)
            return if (refuse && ids > 0) PolicyResult.Rejected("blocked: no ids") else PolicyResult.Accepted(cmd)
        }
    }

    @Test
    fun anEventTwoRelaysHaveIsDownloadedFromOne() {
        val notes = notes(3_000)
        val asked = AtomicInteger()
        val relays = List(2) { server({ CountingIds(asked) }, notes) }
        val r = amy("--jsonl", "fetch", "--kind", "1", "--only-missing", file("known", notes.take(1_000)).path, "--relay", relays.joinToString(",") { it.url })
        assertEquals(0, r.exit, r.stderr)
        assertEquals(notes.drop(1_000).map { it.id }.toSet(), r.stdoutLines.map { JsonNode.parse(it)["id"].asText() }.toSet())
        assertEquals(2_000, r.stdoutLines.size)
        assertEquals(2_000, asked.get())
    }

    @Test
    fun whatARelayNamedAndDidNotSendComesFromTheOther() {
        val notes = notes(1_200)
        val relays = listOf(server({ CountingIds(AtomicInteger(), refuse = true) }, notes), server(events = notes))
        val r = amy("--jsonl", "fetch", "--kind", "1", "--only-missing", file("empty").path, "--timeout", "3", "--relay", relays.joinToString(",") { it.url })
        assertEquals(0, r.exit, r.stderr)
        assertEquals(notes.map { it.id }.toSet(), r.stdoutLines.map { JsonNode.parse(it)["id"].asText() }.toSet())
    }

    // --- plain fetch ---

    private fun halfAnswer(notes: List<Event>) = ScriptedRelay { sub -> notes.map { """["EVENT","$sub",${it.toJson()}]""" } + """["CLOSED","$sub","error: shutting down"]""" }

    @Test
    fun aPlainFetchCutOffPartwayIsIncomplete() {
        val notes = notes(3)
        halfAnswer(notes).use { relay ->
            val out = File(dir, "out.jsonl")
            for (extra in listOf(emptyArray(), arrayOf("--out", out.path))) {
                val r = amy("--json", "fetch", "--kind", "1", "--limit", "10", "--relay", relay.url, "--timeout", "3", *extra)
                assertEquals(1, r.exit, r.stdout + r.stderr)
                assertEquals(3, r.json()["count"].asInt())
                val error = JsonNode.parse(r.stderr.lines().single { it.startsWith("{") })
                assertEquals("incomplete", error["error"].asText())
                assertEquals(3, error["incomplete_relays"][relay.url.normalized()].asInt())
            }
            assertEquals(3, out.readLines().size)
            assertEquals(0, amy("--json", "fetch", "--kind", "1", "--limit", "3", "--relay", relay.url, "--timeout", "3").exit, "it sent all that was asked for")
        }
    }

    @Test
    fun aStrangersEventIsDropped() =
        withSharedAmyHome {
            val asked = notes(1).single()
            val stranger = NostrSignerSync(KeyPair()).sign(TextNoteEvent.build("nobody asked", createdAt = 1_700_000_000L))
            ScriptedRelay { sub -> listOf(stranger, asked).map { """["EVENT","$sub",${it.toJson()}]""" } + """["EOSE","$sub"]""" }.use { relay ->
                val query = arrayOf("--author", signer.pubKey, "--relay", relay.url, "--timeout", "2")
                for (verb in listOf(arrayOf("fetch", "--paginate", "--limit", "10"), arrayOf("fetch", "--paginate", "--limit", "0"), arrayOf("subscribe"))) {
                    val r = amy("--jsonl", *verb, *query)
                    assertEquals(listOf(asked.id), r.stdoutLines.map { JsonNode.parse(it)["id"].asText() }, r.stderr)
                    // A paged walk drops it inside quartz, which does not say so.
                    if ("subscribe" in verb) assertEquals(1, r.stderr.lines().count { "match the filter" in it }, r.stderr)
                }
                assertTrue(stranger.id !in amy("store", "export", "-").stdout)
            }
        }

    @Test
    fun anUnboundedWalkIsNotStored() =
        withSharedAmyHome {
            val relay = server(events = notes(20))
            assertEquals(20, amy("--json", "fetch", "--kind", "1", "--paginate", "--limit", "0", "--relay", relay.url).json()["count"].asInt())
            assertEquals("", amy("store", "export", "-").stdout.trim())
        }

    @Test
    fun aKilledExportIsStillAGzipFile() {
        val note = notes(1).single()
        val asked = CountDownLatch(1)
        ScriptedRelay { sub -> listOf("""["EVENT","$sub",${note.toJson()}]""").also { asked.countDown() } }.use { relay ->
            val out = File(dir, "out.jsonl.gz")
            val java = File(System.getProperty("java.home"), "bin/java").path
            val process =
                ProcessBuilder(
                    listOf(java, "-Damy.home=$dir", "-cp", System.getProperty("java.class.path"), "com.vitorpamplona.amethyst.cli.MainKt") +
                        listOf("fetch", "--kind", "1", "--paginate", "--limit", "0", "--timeout", "60", "--out", out.path, "--relay", relay.url),
                ).redirectErrorStream(true)
                    .redirectOutput(File(dir, "log"))
                    .start()
            process.outputStream.close()
            try {
                assertTrue(asked.await(60, TimeUnit.SECONDS), File(dir, "log").readText())
                Thread.sleep(2_000)
                process.destroy()
                assertTrue(process.waitFor(30, TimeUnit.SECONDS))
            } finally {
                process.destroyForcibly()
            }
            val lines = GZIPInputStream(out.inputStream()).bufferedReader().readLines()
            assertEquals(listOf(note.id), lines.map { JsonNode.parse(it)["id"].asText() })
        }
    }

    // --- publish --file ---

    @Test
    fun aRelayCutOffHalfwayAccountsForEveryEvent() {
        val notes = notes(2_000)
        val good = server()
        val taken = AtomicInteger()
        TakingRelay { taken.incrementAndGet() <= 100 }.use { stops ->
            val r = amy("--json", "publish", "--file", file("in", notes).path, "--in-flight", "20", "--timeout", "2", "--relay", "${good.url},${stops.url}")
            assertEquals(1, r.exit)
            assertEquals(2_000, r.of(good.url)["accepted"].asInt())
            val cut = r.of(stops.url)
            assertTrue(cut["stalled"].asBoolean())
            assertEquals(100, cut["accepted"].asInt())
            assertEquals(2_000, cut["sent"].asInt() + cut["unsent"].asInt(), "$cut")
            assertContains(r.stderr, "${stops.url.normalized()} was cut off")
        }
    }

    @Test
    fun aLiveSourceSaysAtOnceThatARelayIsGoneAndTriesItAgain() {
        val notes = notes(40)
        val good = server()
        val away = AtomicLong(Long.MAX_VALUE)
        val answered = Collections.synchronizedList(mutableListOf<String>())
        // Takes ten events, then none for a while.
        TakingRelay { id ->
            val takes = answered.size < 10 || System.nanoTime() > away.get()
            if (answered.size == 10) away.compareAndSet(Long.MAX_VALUE, System.nanoTime() + 3_000_000_000)
            takes.also { if (it) answered.add(id) }
        }.use { flaky ->
            val source = PipedOutputStream()
            val sink = PipedInputStream(source, 1 shl 20)
            val err = ByteArrayOutputStream()
            var warnedWhileOpen = false
            val writer =
                thread {
                    source.write(notes.take(30).joinToString("") { it.toJson() + "\n" }.toByteArray())
                    source.flush()
                    val until = System.nanoTime() + 15_000_000_000
                    while (!warnedWhileOpen && System.nanoTime() < until) {
                        warnedWhileOpen = "was cut off" in err.toString(Charsets.UTF_8)
                        Thread.sleep(50)
                    }
                    Thread.sleep(4_000)
                    source.write(notes.drop(30).joinToString("") { it.toJson() + "\n" }.toByteArray())
                    source.close()
                }
            val r = amyWith(sink, ByteArrayOutputStream(), err, "--json", "publish", "--file", "-", "--timeout", "1", "--relay", "${good.url},${flaky.url}")
            writer.join()
            assertTrue(warnedWhileOpen, r.stderr)
            assertEquals(0, r.exit, r.stdout + r.stderr)
            assertEquals(notes.map { it.id }.toSet(), answered.toSet())
            assertTrue(answered.drop(10).none { it in answered.take(10) }, "an event it accepted was sent again")
            val lane = r.of(flaky.url)
            assertEquals(listOf(40, 40, 0), listOf("sent", "accepted", "unsent").map { lane[it].asInt() }, "$lane")
            assertTrue(lane["retries"].asInt() > 0)
        }
    }

    @Test
    fun whatIsReadAheadIsBoundInBytes() {
        val line = (signer.sign(TextNoteEvent.build("x".repeat(200_000))).toJson() + "\n").toByteArray()
        val read = AtomicLong()
        val endless =
            object : InputStream() {
                private var at = 0

                override fun read(): Int = line[at].toInt().also { at = (at + 1) % line.size }

                override fun read(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ): Int {
                    // Enough for the old limit of 8,000 lines to show, and an end for the thread that reads.
                    if (read.get() > 300_000_000) return -1
                    val n = minOf(len, line.size - at)
                    line.copyInto(b, off, at, at + n)
                    at = (at + n) % line.size
                    read.addAndGet(n.toLong())
                    return n
                }
            }
        val stdin = System.`in`
        try {
            System.setIn(endless)
            runBlocking {
                PublishSource("-", skip = 0, take = Long.MAX_VALUE, verify = false)
                    .events()
                    .first {
                        delay(3_000)
                        true
                    }
            }
        } finally {
            System.setIn(stdin)
        }
        assertTrue(read.get() < 64_000_000, "read ${read.get()} bytes ahead")
    }

    // --- sync --up ---

    private class Picky : PassThroughPolicy() {
        override fun accept(cmd: EventCmd): PolicyResult<EventCmd> = if (cmd.event.content.endsWith("7")) PolicyResult.Rejected("blocked: no sevens") else PolicyResult.Accepted(cmd)
    }

    @Test
    fun anUploadSaysWhatTheRelayRefused() =
        withSharedAmyHome {
            val notes = notes(100)
            val source = server(events = notes)
            assertEquals(100, amy("--json", "fetch", "--kind", "1", "--limit", "500", "--relay", source.url).json()["count"].asInt())
            val target = server({ Picky() })
            val r = amy("--json", "sync", "--kind", "1", "--up", "--no-sync-deletions", "--relay", target.url)
            assertEquals(0, r.exit, r.stderr)
            val result = r.json()
            assertEquals(listOf(100, 90, 10, 0, 0), listOf("have", "uploaded", "upload_refused", "upload_unanswered", "upload_unsent").map { result[it].asInt() }, "$result")
            assertEquals(10, result["upload_refused_reasons"]["blocked: no sevens"].asInt())
            assertEquals(90, target.ids().size)
        }
}
