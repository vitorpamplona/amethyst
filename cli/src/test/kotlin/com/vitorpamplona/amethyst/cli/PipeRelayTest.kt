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

import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.FullAuthPolicy
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The verbs that talk to relays, fed from a pipe and feeding one: against geode on localhost sockets. */
class PipeRelayTest {
    private class Server(
        val engine: RelayEngine,
        val relay: KtorRelay,
    ) {
        val url get() = relay.url

        fun add(events: List<Event>) = runBlocking { events.forEach { engine.store.insert(it) } }

        fun ids(): Set<String> = runBlocking { engine.store.query<Event>(Filter()).mapTo(HashSet()) { it.id } }
    }

    private val servers = mutableListOf<Server>()
    private val signer = NostrSignerSync(KeyPair())
    private val notes = (1..6).map { signer.sign(TextNoteEvent.build("note $it", createdAt = 1_700_000_000L + it)) }
    private lateinit var a: Server
    private lateinit var b: Server

    private fun started(engine: RelayEngine) = Server(engine, KtorRelay(engine, host = "127.0.0.1", port = 0).start()).also { servers += it }

    private fun server(name: String) = started(RelayEngine(url = "ws://127.0.0.1:77$name/".normalizeRelayUrl()))

    @BeforeTest
    fun setup() {
        a = server("91")
        b = server("92")
    }

    @AfterTest
    fun teardown() =
        servers.forEach {
            it.relay.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
            it.engine.close()
        }

    private fun CliResult.ok() = also { assertEquals(0, exit, stdout + stderr) }

    private fun CliResult.json() = stdoutLines.map(JsonNode::parse)

    private fun List<JsonNode>.ids() = map { it["id"].asText() }

    private fun lines(events: List<Event>) = events.joinToString("\n") { it.toJson() }

    private fun <T> file(
        text: String,
        gz: Boolean = false,
        body: (File) -> T,
    ): T {
        val file = File.createTempFile("amy-pipe", if (gz) ".jsonl.gz" else ".jsonl")
        return try {
            if (gz) GZIPOutputStream(file.outputStream()).use { it.write(text.toByteArray()) } else file.writeText(text)
            body(file)
        } finally {
            assertTrue(file.delete())
        }
    }

    // --- filters ---

    @Test
    fun aPipedFilterIsTheQueryEvenWithARelayAndALimitGiven() {
        a.add(notes)
        val filter = """{"ids":["${notes[1].id}"]}"""
        assertEquals(listOf(notes[1].id), amyPiped(filter, "--jsonl", "fetch", "--limit", "5", "--relay", a.url).ok().json().ids())
        assertEquals(
            1,
            amyPiped(filter, "--json", "count", "--relay", a.url)
                .ok()
                .json()
                .single()["total"]
                .asInt(),
        )
        assertEquals(listOf(1, 6), amyPiped("$filter\n{\"kinds\":[1]}", "--json", "count", "--relay", a.url).ok().json().map { it["total"].asInt() })
    }

    @Test
    fun aBrokenPipedFilterNeverBecomesAnEmptyQuery() {
        a.add(notes)
        val r = amyPiped("""{"kind":[7]}""", "--jsonl", "fetch", "--relay", a.url)
        assertEquals("", r.stdout)
        assertEquals(2, r.exit)
    }

    @Test
    fun subscribeSendsEveryFilterAtOnce() {
        a.add(notes)
        val r = amyPiped(notes.take(2).joinToString("\n") { """{"ids":["${it.id}"]}""" }, "--jsonl", "subscribe", "--timeout", "2", "--relay", a.url)
        assertEquals(notes.take(2).map { it.id }.toSet(), r.json().ids().toSet(), r.stderr)
    }

    // --- fetch ---

    @Test
    fun aStreamedFetchStopsAtItsLimits() {
        a.add(notes.take(4))
        b.add(notes.drop(2))
        val both = arrayOf("fetch", "--kind", "1", "--relay", a.url, "--relay", b.url)
        assertEquals(
            notes.map { it.id }.toSet(),
            amy("--jsonl", *both)
                .ok()
                .json()
                .ids()
                .also { assertEquals(6, it.size) }
                .toSet(),
        )
        assertEquals(3, amy("--jsonl", *both, "--limit", "3").ok().stdoutLines.size)
        val perRelay = amy("--jsonl", *both, "--limit-per-relay", "1").ok().json().ids()
        assertEquals(setOf(notes[3].id, notes[5].id), perRelay.toSet())
        file("") { out ->
            val r = amy("--json", *both, "--out", out.path).ok()
            assertEquals(6, out.readLines().size)
            assertEquals(6, r.json().single()["count"].asInt())
        }
        assertEquals(
            6,
            amy("--json", *both, "--out", "-")
                .ok()
                .json()
                .ids()
                .toSet()
                .size,
        )
    }

    @Test
    fun eventsNameTheRelaysTheyCameFrom() {
        a.add(notes.take(2))
        b.add(notes.take(1))
        val query = arrayOf("fetch", "--kind", "1", "--relay", a.url, "--relay", b.url)
        val relays = amy("--json", *query).ok().json().single()["event_relays"]
        assertEquals(setOf(a.url.normalized(), b.url.normalized()), relays[notes[0].id].map { it.asText() }.toSet())
        assertEquals(listOf(a.url.normalized()), relays[notes[1].id].map { it.asText() })

        val codes = amy(*query, "--references").ok().stdoutLines
        val decoded = codes.map { amy("--json", "decode", it).json().single() }
        assertEquals(notes.take(2).map { it.id }.toSet(), decoded.map { it["id"].asText() }.toSet())
        assertTrue(decoded.all { it["relays"].map { r -> r.asText() }.isNotEmpty() })
    }

    @Test
    fun onlyWhatAFileLacksIsFetched() {
        a.add(notes)
        for (gz in listOf(false, true)) {
            file(lines(notes.take(4)), gz) { known ->
                val missing = arrayOf("--jsonl", "fetch", "--kind", "1", "--only-missing", known.path, "--relay", a.url)
                assertEquals(
                    notes.drop(4).map { it.id }.toSet(),
                    amy(*missing)
                        .ok()
                        .json()
                        .ids()
                        .toSet(),
                )
                val ids = amy("fetch", "--kind", "1", "--only-missing", known.path, "--ids-only", "--relay", a.url).ok().stdoutLines
                assertEquals(notes.drop(4).map { it.id }.toSet(), ids.toSet())
            }
        }
        assertEquals(notes.map { it.id }.toSet(), amy("fetch", "--kind", "1", "--ids-only", "--relay", a.url).ok().stdoutLines.toSet())
    }

    @Test
    fun aRelayWithoutNip77IsNotOneWithNothingMissing() {
        val old = started(RelayEngine(url = "ws://127.0.0.1:7793/".normalizeRelayUrl(), negentropySettings = NegentropySettings(maxSessionsPerConnection = 0)))
        old.add(notes)
        val r = amy("--json", "fetch", "--kind", "1", "--ids-only", "--relay", old.url, "--timeout", "3")
        assertEquals(1, r.exit, r.stdout + r.stderr)
        assertContains(r.stderr, "unsupported")
    }

    // --- publish ---

    @Test
    fun oneStreamGoesToEveryRelay() {
        val input = lines(notes) + "\nnot json\n"
        val r = amyPiped(input, "--json", "publish", "--file", "-", "--relay", a.url, "--relay", b.url)
        assertEquals(1, r.exit, "a line was dropped: ${r.stdout}${r.stderr}")
        val summary = r.json().single()
        assertEquals(12, summary["accepted"].asInt())
        assertEquals(1, summary["unparseable"].asInt())
        assertEquals(listOf(6, 6), summary["relays"].map { it["accepted"].asInt() })
        assertEquals(notes.map { it.id }.toSet(), a.ids())
        assertEquals(a.ids(), b.ids())
        val again = amyPiped(lines(notes), "--json", "publish", "--file", "-", "--relay", a.url, "--skip", "1", "--take", "3").ok().json().single()
        assertEquals(3, again["duplicate"].asInt())
        assertEquals(a.url.normalized(), again["relay"].asText())
    }

    @Test
    fun aRelayThatNeverAnswersDoesNotHoldTheOthersBack() {
        val many = (1..1_500).map { signer.sign(TextNoteEvent.build("m $it", createdAt = 1_600_000_000L + it)) }
        ServerSocket(0).use { mute ->
            val r = amyPiped(lines(many), "--json", "publish", "--file", "-", "--timeout", "3", "--relay", a.url, "--relay", "ws://127.0.0.1:${mute.localPort}")
            assertEquals(1, r.exit)
            val relays = r.json().single()["relays"].associateBy { it["relay"].asText() }
            assertEquals(1_500, relays.getValue(a.url.normalized())["accepted"].asInt())
            val stuck = relays.getValue("ws://127.0.0.1:${mute.localPort}/")
            assertTrue(stuck["stalled"].asBoolean())
            assertEquals(1_500, stuck["sent"].asInt() + stuck["unsent"].asInt())
        }
    }

    @Test
    fun anEventIsSentWhenItArrivesNotWhenTheStreamEnds() {
        val source = PipedOutputStream()
        val sink = PipedInputStream(source)
        val arrived = AtomicBoolean()
        val writer =
            thread {
                source.write((notes[0].toJson() + "\n").toByteArray())
                source.flush()
                val deadline = System.nanoTime() + 20_000_000_000
                while (!arrived.get() && System.nanoTime() < deadline) {
                    arrived.set(notes[0].id in a.ids())
                    Thread.sleep(20)
                }
                source.close()
            }
        val r = amyFrom(sink, "--json", "publish", "--file", "-", "--relay", a.url)
        writer.join()
        assertTrue(arrived.get(), r.stderr)
        r.ok()
    }

    @Test
    fun aRelayThatAsksForAuthTakesTheWholeStream() =
        withSharedAmyHome {
            val url = "ws://127.0.0.1:${freePort()}/".normalizeRelayUrl()
            val engine = RelayEngine(url = url, policyBuilder = { FullAuthPolicy(url) })
            val auth =
                Server(
                    engine,
                    KtorRelay(
                        engine,
                        host = "127.0.0.1",
                        port =
                            url.url
                                .trimEnd('/')
                                .substringAfterLast(':')
                                .toInt(),
                    ).start(),
                ).also { servers += it }
            val run = arrayOf("--json", "--account", "a", "--secret-backend", "plaintext")
            amy(*run, "init").ok()
            val r = amyPiped(lines(notes), *run, "publish", "--file", "-", "--relay", auth.url).ok().json().single()
            assertEquals(6, r["accepted"].asInt(), "$r")
            assertEquals(0, r["refused"].asInt(), "$r")
        }

    @Test
    fun severalEventsWithoutAFileGiveOneResultEach() {
        val r = amyPiped(lines(notes.take(2)) + "\n{}", "--json", "publish", "--relay", a.url)
        assertEquals(1, r.exit)
        assertEquals(notes.take(2).map { it.id }, r.json().map { it["event_id"].asText() })
        val code = r.json().first()["nevent"].asText()
        assertEquals(listOf(a.url.normalized()), amy("--json", "decode", code).json().single()["relays"].map { it.asText() })
    }

    @Test
    fun aFifoIsAFileToo() {
        val dir = File.createTempFile("amy-fifo", "").also { assertTrue(it.delete() && it.mkdir()) }
        val fifo = File(dir, "pipe")
        try {
            assertEquals(0, ProcessBuilder("mkfifo", fifo.path).start().waitFor())
            val writer = thread { fifo.writeText(lines(notes)) }
            assertEquals(
                6,
                amy("--json", "publish", "--file", fifo.path, "--relay", a.url)
                    .ok()
                    .json()
                    .single()["accepted"]
                    .asInt(),
            )
            writer.join()
        } finally {
            assertTrue(dir.deleteRecursively())
        }
    }

    private fun freePort() = ServerSocket(0).use { it.localPort }

    private fun String.normalized() = normalizeRelayUrl().url
}
