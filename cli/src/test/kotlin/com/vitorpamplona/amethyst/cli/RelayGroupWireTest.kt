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
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PassThroughPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * `relaygroup` against geode on loopback: it stores groups but signs none and names no key in its
 * NIP-11, so nothing here is proven to be the relay's. Only verbs that talk to the group's relay and
 * nothing else are run.
 */
class RelayGroupWireTest {
    @Volatile private var refusal: String? = null

    private val engine =
        RelayEngine(url = "ws://127.0.0.1:7783/".normalizeRelayUrl(), policyBuilder = {
            object : PassThroughPolicy() {
                override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> = refusal?.let { PolicyResult.Rejected(it) } ?: PolicyResult.Accepted(cmd)
            }
        })
    private val relay = KtorRelay(engine, host = "127.0.0.1", port = 0).start()
    private val host = NostrSignerInternal(KeyPair())

    @AfterTest
    fun stop() {
        relay.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
        engine.close()
    }

    private fun store(
        kind: Int,
        content: String,
        vararg tags: Array<String>,
    ): Event = runBlocking { host.sign<Event>(1_700_000_000, kind, arrayOf(*tags), content).also { engine.store.insert(it) } }

    private fun group() =
        store(
            39000,
            "",
            arrayOf("d", "gid"),
            arrayOf("name", "Pizza"),
            arrayOf("picture", "https://example.com/p.png"),
            arrayOf("private"),
            arrayOf("supported_kinds", "9", "11"),
            arrayOf("made-up", "kept"),
        )

    private fun edits(): List<Event> = runBlocking { engine.store.query(Filter(kinds = listOf(9002))) }

    private fun edit(vararg flags: String) = amy("--secret-backend", "plaintext", "--account", "a", "--json", "relaygroup", "edit", relay.url, "gid", "--timeout", "4", *flags)

    private fun withAccount(body: () -> Unit) =
        withSharedAmyHome {
            assertEquals(0, amy("--secret-backend", "plaintext", "--account", "a", "init").exit)
            body()
        }

    private fun errorOf(r: CliResult) = JsonNode.parse(r.stderr.lines().single { it.startsWith("{") })

    @Test
    fun anEditOfAGroupItCouldNotReadPublishesNothing() =
        withAccount {
            group()
            refusal = "restricted: members only"
            val refused = edit("--about", "new")
            assertEquals(1, refused.exit, refused.stderr)
            assertEquals("fetch_failed", errorOf(refused)["error"].asText())
            assertEquals("closed", errorOf(refused)["reason"].asText())
            refusal = null

            // Not proven to be the relay's own: refused until told otherwise.
            assertEquals("unverified", errorOf(edit("--about", "new"))["error"].asText())
            assertTrue(edits().isEmpty())
        }

    @Test
    fun anEditCarriesOverEveryFieldItWasNotAskedToChange() =
        withAccount {
            group()
            val r = edit("--about", "new", "--open", "--accept-unverified")
            assertEquals(0, r.exit, r.stderr)
            val tags = edits().single().tags.map { it.toList() }
            listOf(
                listOf("about", "new"),
                listOf("name", "Pizza"),
                listOf("picture", "https://example.com/p.png"),
                listOf("private"),
                listOf("supported_kinds", "9", "11"),
                listOf("made-up", "kept"),
            ).forEach { assertTrue(it in tags, "$it in $tags") }
        }

    @Test
    fun aMissingGroupIsNotEditedUnlessForced() =
        withAccount {
            assertEquals("not_found", errorOf(edit("--name", "X"))["error"].asText())
            assertTrue(edits().isEmpty())
        }

    @Test
    fun readsNeedNoAccountAndSayWhyTheyFailed() {
        group()
        store(11, "Which one?", arrayOf("h", "gid"), arrayOf("title", "Ovens"))
        store(11, "elsewhere", arrayOf("h", "other"), arrayOf("title", "Not here"))

        val info = JsonNode.parse(amy("--json", "relaygroup", "info", relay.url, "gid", "--no-profiles", "--timeout", "4").stdout)
        assertEquals("Pizza", info["name"].asText())
        assertEquals(false, info["verified"].asBoolean())
        assertTrue(info["private"].asBoolean())

        val topics = JsonNode.parse(amy("--json", "relaygroup", "topics", relay.url, "gid", "--no-profiles", "--timeout", "4").stdout)
        assertEquals(1, topics["count"].asInt())
        assertEquals("Ovens", topics["topics"][0]["title"].asText())

        refusal = "auth-required: log in"
        for (verb in listOf("info", "members", "topics", "messages", "pins")) {
            val r = amy("--json", "relaygroup", verb, relay.url, "gid", "--timeout", "4")
            assertTrue(r.exit != 0, "$verb: ${r.stdout}")
            assertTrue(errorOf(r)["error"].asText() in setOf("fetch_failed", "incomplete"), "$verb: ${r.stderr}")
        }
    }

    /** The kind-10009 lists the relay holds, newest first, as the group ids they name. */
    private fun lists(): List<List<String>> =
        runBlocking {
            engine.store
                .query<Event>(Filter(kinds = listOf(10009)))
                .sortedByDescending { it.createdAt }
                .map { list -> list.tags.filter { it[0] == "group" }.map { it[1] } }
        }

    private fun account(vararg argv: String) = amy("--secret-backend", "plaintext", "--account", "a", "--json", *argv)

    /** An outbox of the test's relay and, with [dead], one nobody listens on. */
    private fun outbox(dead: Boolean) {
        assertEquals(0, account("relay", "nip65", "clear").exit)
        assertEquals(0, account("relay", "outbox", "add", relay.url).exit)
        if (dead) assertEquals(0, account("relay", "outbox", "add", DEAD).exit)
    }

    /** The relay that is down may hold the list: a new one with one group would replace it. */
    @Test
    fun aListIsOnlyStartedWhenEveryRelaySaysThereIsNone() =
        withAccount {
            group()
            outbox(dead = true)
            val partial = account("relaygroup", "join", relay.url, "gid")
            assertEquals(0, partial.exit, partial.stderr)
            val told = JsonNode.parse(partial.stdout)
            assertEquals(false, told["listed"].asBoolean())
            assertTrue(DEAD in told["list_note"].asText(), partial.stdout)
            assertTrue(DEAD in partial.stderr, partial.stderr)
            assertEquals(emptyList(), lists())

            // The same for the other lists that a missing copy would replace.
            val friend = NostrSignerInternal(KeyPair()).pubKey
            assertEquals("fetch_failed", errorOf(account("follow", friend, "--timeout", "4"))["error"].asText())
            assertEquals("fetch_failed", errorOf(account("profile", "edit", "--name", "me", "--timeout", "4"))["error"].asText())
            assertEquals("fetch_failed", errorOf(account("payment-targets", "add", "bitcoin", "bc1qxyz", "--timeout", "4"))["error"].asText())
            assertEquals("fetch_failed", errorOf(account("relaygroup", "list", "--timeout", "4"))["error"].asText())
            runBlocking { assertEquals(emptyList(), engine.store.query<Event>(Filter(kinds = listOf(0, 3, 10133)))) }

            outbox(dead = false)
            assertEquals(true, JsonNode.parse(account("relaygroup", "join", relay.url, "gid").stdout)["listed"].asBoolean())
            assertEquals(listOf("gid"), lists().first())
        }

    /** A relay that is gone must not keep its groups in the list forever. */
    @Test
    fun leavingAGroupOfADeadRelayStillDropsIt() =
        withAccount {
            outbox(dead = false)
            // Joined while its relay was up; that relay is gone now.
            val gone = account("event", "--kind", "10009", "--tags", "[[\"group\",\"gid\",\"${relay.url}\"],[\"group\",\"old\",\"$DEAD\"]]", "--relay", relay.url, "--created-at", "${System.currentTimeMillis() / 1000 - 60}")
            assertEquals(0, gone.exit, gone.stderr)

            val left = account("relaygroup", "leave", DEAD, "old")
            assertEquals(124, left.exit, left.stderr)
            assertEquals("timeout", errorOf(left)["error"].asText())
            val said = JsonNode.parse(left.stdout)
            assertEquals("unreachable", said["answer"].asText())
            assertEquals(false, said["published"].asBoolean())
            assertTrue(said["removed_from_list"].asBoolean())
            assertEquals(listOf("gid"), lists().first())
        }

    /** One silent relay costs its timeout once, not once for every step of the walk. */
    @Test
    fun aSilentRelayIsPaidForOnce() {
        ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { silent ->
            val maker = host
            val shows = List(4) { NostrSignerInternal(KeyPair()) }
            store(10064, "", *shows.map { arrayOf("p", it.pubKey) }.toTypedArray())
            runBlocking { shows.forEach { show -> engine.store.insert(show.sign<Event>(1_700_000_000, 10154, arrayOf(arrayOf("title", "S"), arrayOf("p", maker.pubKey, "host")), "")) } }
            val started = System.nanoTime()
            val r = amy("--json", "podcast", "info", maker.pubKey, "--relay", "${relay.url},ws://127.0.0.1:${silent.localPort}/", "--timeout", "2")
            val seconds = (System.nanoTime() - started) / 1_000_000_000.0
            assertEquals(0, r.exit, r.stderr)
            assertEquals(4, JsonNode.parse(r.stdout)["podcasts"].size())
            // Its own show, the list, four shows and their author's list: seven timeouts one after another.
            assertTrue(seconds < 8, "took $seconds s")
        }
    }

    /** Names are looked up on the account's relays too: a silent one must not hold up every new author's line. */
    @Test
    fun aSilentRelayDelaysAFollowOnce() =
        withAccount {
            ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { silent ->
                assertEquals(0, account("relay", "nip65", "clear").exit)
                for (url in listOf(relay.url, "ws://127.0.0.1:${silent.localPort}/")) assertEquals(0, account("relay", "outbox", "add", url).exit)
                val talk =
                    thread {
                        Thread.sleep(3_000)
                        val socket =
                            HttpClient
                                .newHttpClient()
                                .newWebSocketBuilder()
                                .buildAsync(URI(relay.url), object : WebSocket.Listener {})
                                .join()
                        repeat(4) { i ->
                            val message = runBlocking { NostrSignerInternal(KeyPair()).sign<Event>(System.currentTimeMillis() / 1000, 9, arrayOf(arrayOf("h", "gid")), "m$i") }
                            socket.sendText("[\"EVENT\",${message.toJson()}]", true).join()
                        }
                    }
                val r = account("relaygroup", "messages", relay.url, "gid", "--follow", "--timeout", "15")
                talk.join()
                assertEquals(setOf("m0", "m1", "m2", "m3"), r.stdoutLines.map { JsonNode.parse(it)["content"].asText() }.toSet(), r.stderr)
            }
        }

    /** With no NIP-11 document nothing tells the relay's groups from made-up ones: that is no empty directory. */
    @Test
    fun aDirectoryNobodyVouchesForIsNotVerified() {
        group()
        val r = amy("--json", "relaygroup", "browse", relay.url, "--timeout", "4")
        val verified = if (r.exit == 0) JsonNode.parse(r.stdout)["verified"].asBoolean() else false
        assertEquals(false, verified, r.stdout)
    }

    private companion object {
        /** Nothing listens on the discard port. */
        const val DEAD = "ws://127.0.0.1:9/"
    }
}
