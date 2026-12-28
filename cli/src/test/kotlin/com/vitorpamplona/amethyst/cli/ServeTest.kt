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

import com.vitorpamplona.geode.RequestLogEntry
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.BindException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.GZIPOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `amy serve`: its relay started in-process, and amy's own verbs as the clients. */
class ServeTest {
    private val tmp = Files.createTempDirectory("amy-serve").toFile()
    private val relays = mutableListOf<ServedRelay>()
    private val author = NostrSignerSync(KeyPair())

    @AfterTest
    fun stop() {
        relays.forEach { it.close() }
        tmp.deleteRecursively()
    }

    private fun options(vararg argv: String) = ServeOptions.read(Args(arrayOf(*argv), booleanFlags = ServeOptions.SWITCHES))

    private fun serve(
        vararg argv: String,
        admins: Set<HexKey> = emptySet(),
        members: Set<HexKey> = emptySet(),
        log: ServeLog? = null,
    ): ServedRelay =
        runBlocking { ServedRelay.start(options(*(if ("--port" in argv) argv else arrayOf("--port", "0", *argv))), admins, members, log?.let { it::request }, log?.let { it::git }) }
            .also { relays += it }

    private fun note(text: String): Event = author.sign(TextNoteEvent.build(text))

    private fun file(
        name: String,
        vararg lines: String,
    ) = File(tmp, name).apply { writeText(lines.joinToString("\n")) }

    private fun nip11(relay: ServedRelay): JsonNode {
        val connection = URI(relay.server.url.replaceFirst("ws", "http")).toURL().openConnection()
        connection.setRequestProperty("Accept", "application/nostr+json")
        return JsonNode.parse(connection.getInputStream().readBytes().decodeToString())
    }

    private fun fetch(url: String) = amy("--json", "fetch", "--kind", "1", "--relay", url, "--timeout", "5")

    private fun initAlice() = assertEquals(0, amy("--secret-backend", "plaintext", "--account", "alice", "init").exit)

    @Test
    fun flagsThatContradictAreRefused() {
        for (argv in listOf(
            listOf("--auth", "--no-auth"),
            listOf("--eager-auth", "--no-auth"),
            listOf("--buzz", "--auth"),
            listOf("--buzz", "--no-auth"),
            listOf("--grasp", "--git-root", "x"),
            listOf("--any-repo"),
            listOf("--no-verify"),
            listOf("--port", "70000"),
            listOf("--path", "chat"),
            listOf("--url", "https//nope"),
        )) {
            assertFailsWith<BadArgs>("$argv") { options(*argv.toTypedArray()) }
        }
        assertEquals("127.0.0.1", options().host)
        assertEquals(ServeAuth.OPTIONAL, options().auth)
        assertEquals(ServeAuth.OPTIONAL, options("--eager-auth").auth)
        assertEquals(ServeAuth.OPTIONAL, options("--optional-auth").auth)
    }

    @Test
    fun whatAdminsChangeIsKeptBesideTheDatabase() {
        assertNull(options().stateFile)
        assertTrue(options("--db", "relay.db").stateFile.orEmpty().endsWith("relay.db.state.json"))
        assertTrue(options("--db", "relay.db", "--state-file", "other.json").stateFile.orEmpty().endsWith("other.json"))
    }

    /** Each refused before a port opens, so `amy serve` returns, and none of them leaves an account behind. */
    @Test
    fun aRefusedStartMakesNoAccount() =
        withSharedAmyHome { home ->
            val key = "nsec1" + "q".repeat(58)
            for (argv in listOf(
                arrayOf("--buzz"),
                arrayOf("--members", "a"),
                arrayOf("--admin", key),
                arrayOf("--events", File(tmp, "missing").path),
                arrayOf("--events", file("bad", note("a").toJson(), "{}").path),
                arrayOf("--bogus"),
            )) {
                val result = amy("--json", "serve", "--port", "0", *argv)
                assertEquals(2, result.exit, "${argv.toList()}: ${result.stderr}")
                assertContains(result.stderr, "bad_args")
                assertFalse(key in result.stderr)
            }
            assertContains(amy("--json", "serve", "--events", File(tmp, "bad").path).stderr, "line 2")
            assertEquals(emptyList(), home.listFiles().orEmpty().filter { File(it, "identity.json").exists() })
        }

    @Test
    fun theSystemPicksAPortAndATakenOneFails() {
        val relay = serve()
        assertNotEquals(0, relay.port)
        assertEquals("ws://127.0.0.1:${relay.port}/", relay.server.url)
        assertFailsWith<BindException> { serve("--port", "${relay.port}") }
        // A failed start gives up what it opened: the port is free again once the first stops.
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { taken -> assertFailsWith<BindException> { serve("--port", "${taken.localPort}") } }
    }

    @Test
    fun aSignInWorksAtEveryAddressOfTheRelay() =
        withSharedAmyHome {
            initAlice()
            val relay = serve("--auth")
            assertTrue(nip11(relay)["limitation"]["auth_required"].asBoolean())
            runBlocking { relay.engine.store.insert(note("members only")) }
            for (url in listOf("ws://127.0.0.1:${relay.port}/", "ws://localhost:${relay.port}/")) {
                val result = fetch(url)
                assertEquals(0, result.exit, "$url: ${result.stderr}")
                assertContains(result.stdout, "members only")
            }
        }

    @Test
    fun aRelayThatRequiresSignInServesNobodyElse() {
        val relay = serve("--auth")
        runBlocking { relay.engine.store.insert(note("members only")) }
        val result = fetch(relay.server.url)
        assertNotEquals(0, result.exit)
        assertFalse("members only" in result.stdout)
        assertContains(result.stderr, "auth-required")
    }

    /** NIP-70: only its author may publish a protected event, so the relay must have asked who that is. */
    @Test
    fun aProtectedEventIsTakenFromItsAuthor() =
        withSharedAmyHome {
            initAlice()
            val argv = arrayOf("--json", "--account", "alice", "event", "--kind", "1", "--content", "mine", "--tags", "[[\"-\"]]", "--relay")
            val asked = amy(*argv, serve().server.url)
            assertEquals(0, asked.exit, asked.stderr)
            val never = amy(*argv, serve("--no-auth").server.url)
            assertNotEquals(0, never.exit, never.stdout)
        }

    @Test
    fun anonymousReadsStillWork() {
        val relay = serve()
        runBlocking { relay.engine.store.insert(note("for all")) }
        assertContains(fetch(relay.server.url).stdout, "for all")
        assertNull(nip11(relay)["limitation"]["auth_required"].element)
    }

    @Test
    fun onlyAnAdminManagesTheRelay() =
        withSharedAmyHome {
            initAlice()
            val alice = JsonNode.parse(amy("--json", "--account", "alice", "whoami").stdout)["hex"].asText()
            val open = serve(admins = setOf(alice))
            assertEquals(0, amy("--account", "alice", "admin", open.server.url, "supported-methods").exit)
            val nobody = serve()
            val refused = amy("--json", "--account", "alice", "admin", nobody.server.url, "supported-methods")
            assertEquals(1, refused.exit, refused.stdout)
        }

    @Test
    fun eventsAreLoadedBeforeTheRelayAnswers() {
        val good = note("loaded")
        val forged = good.toJson().replace("loaded", "forged")
        val plain = file("e.ndjson", good.toJson(), "", forged)
        val zipped = File(tmp, "e.gz").apply { GZIPOutputStream(outputStream()).use { it.write(plain.readBytes()) } }
        for (events in listOf(plain, zipped)) {
            val relay = serve("--events", events.path)
            assertEquals(mapOf<String, Any?>("read" to 2L, "imported" to 1L, "rejected" to 0L, "invalid" to 1L, "failed" to 0L), EventsFile.asResult(relay.imported!!).mapValues { (it.value as Number).toLong() })
            assertContains(fetch(relay.server.url).stdout, "loaded")
        }
    }

    @Test
    fun unsignedEventsComeFromTheFileAndNeverFromAClient() {
        val template = note("template").toJson().replace("template", "unsigned")
        val relay = serve("--events", file("e", template).path, "--no-verify")
        assertEquals(1, runBlocking { relay.engine.store.count(Filter(kinds = listOf(1))) })
        val sent = amy("--json", "publish", "--file", file("other", template.replace("unsigned", "sent")).path, "--relay", relay.server.url)
        assertNotEquals(0, sent.exit, sent.stdout)
        assertEquals(1, runBlocking { relay.engine.store.count(Filter(kinds = listOf(1))) })
    }

    @Test
    fun aGitServerSaysWhichRepositoriesItTakes() {
        val relay = serve("--grasp")
        val root = relay.gitRoot!!
        assertTrue(root.isDirectory)
        val document = nip11(relay)
        assertEquals(listOf("GRASP-01"), document["supported_grasps"].map { it.asText() })
        assertContains(document["supported_nips"].map { it.asText() }, "34")
        assertContains(document["repo_acceptance_criteria"].asText(), "list this server")
        relay.close()
        assertFalse(root.exists(), "the temporary directory outlived the server")

        assertContains(nip11(serve("--grasp", "--any-repo"))["repo_acceptance_criteria"].asText(), "any")
        assertFalse(nip11(serve()).has("supported_grasps"))
    }

    @Test
    fun theLogShowsRequestsAndNoSecrets() =
        withSharedAmyHome {
            initAlice()
            val lines = CopyOnWriteArrayList<String>()
            for (json in listOf(true, false)) {
                val log = ServeLog(json) { lines += it }
                val requests = CopyOnWriteArrayList<RequestLogEntry>()
                val relay = runBlocking { ServedRelay.start(options("--port", "0", "--auth"), emptySet(), onRequest = { requests += it }) }.also { relays += it }
                fetch(relay.server.url)
                lines += requests.map { log.render(mapOf("at" to 1L, "connection" to it.connection, "verb" to it.verb) + it.details) }
            }
            assertTrue(lines.any { "AUTH" in it }, "$lines")
            assertTrue(lines.any { "REQ" in it && "kinds" in it }, "$lines")
            assertTrue(lines.none { "sig" in it || "challenge" in it }, "$lines")
        }

    @Test
    fun aLogLineStaysOneShortLine() {
        val text = ServeLog(json = false) {}.render(mapOf("at" to 0L, "verb" to "REQ", "subscription" to "a\nb\u001b[31m", "filters" to "x".repeat(5000)))
        assertFalse('\n' in text || '\u001b' in text, text)
        assertTrue(text.length < 600, "${text.length}")
        assertContains(text, "(5000 characters)")
        assertTrue(text.startsWith("[serve] 1970-01-01T00:00:00Z REQ "), text)
    }
}
