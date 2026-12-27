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

import com.sun.net.httpserver.HttpServer
import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.geode.RequestLogPolicy
import com.vitorpamplona.geode.SignInPolicy
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.IRelayPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.VerifyPolicy
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `amy relay probe` and `amy relay info` on relays that were named: those, and no other. */
class RelayProbeAndInfoTest {
    private val closing = mutableListOf<() -> Unit>()

    @AfterTest
    fun stop() = closing.forEach { it() }

    private inner class Relay(
        policy: IRelayPolicy = VerifyPolicy,
    ) {
        val asked = CopyOnWriteArrayList<String>()
        private val engine = RelayEngine("ws://127.0.0.1:7799/".normalizeRelayUrl(), policyBuilder = { RequestLogPolicy { asked += it.verb } + policy })
        private val server = KtorRelay(engine, port = 0).start()
        val url: String = server.url

        init {
            closing += {
                server.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
                engine.close()
            }
        }
    }

    private fun page(
        body: String,
        status: Int = 200,
    ): String {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            val bytes = body.encodeToByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        closing += { server.stop(0) }
        return "ws://127.0.0.1:${server.address.port}/"
    }

    private val down = "ws://127.0.0.1:1/"

    private fun List<Array<String>>.named(name: String) = filter { it[0] == name }.map { it[1] }

    private fun tags(event: JsonNode): List<Array<String>> = event["tags"].map { tag -> tag.map { it.asText() }.toTypedArray() }

    @Test
    fun onlyTheRelaysNamedAreDialed() =
        withSharedAmyHome { home ->
            val known = Relay()
            val named = Relay()
            val list = NostrSignerSync(KeyPair()).sign(AdvertisedRelayListEvent.build(listOf(AdvertisedRelayInfo(known.url.normalizeRelayUrl(), AdvertisedRelayType.BOTH))))
            val store = File(home, "events").apply { writeText(list.toJson()) }
            assertEquals(0, amy("store", "import", store.path).exit)

            val candidates = File(home, "candidates").apply { writeText(named.url + "\nnot a relay\n") }
            for (argv in listOf(arrayOf(named.url), arrayOf("--only", "--file", candidates.path))) {
                val result = amy("--json", "relay", "probe", *argv, "--timeout", "5")
                assertEquals(0, result.exit, result.stderr)
                val relays = JsonNode.parse(result.stdout)["relays"]
                assertEquals(listOf(named.url), relays.map { it["relay"].asText() })
                assertTrue(relays[0]["reachable"].asBoolean())
            }
            assertEquals(emptyList(), known.asked)
            assertFalse(File(home, "operator").exists(), "naming a relay made an operator key")

            assertEquals(0, amy("--secret-backend", "plaintext", "relay", "probe", "--timeout", "5").exit)
            assertTrue(known.asked.isNotEmpty(), "the census still dials what the store knows")
        }

    @Test
    fun aRelayThatIsDownIsReportedInItsPlace() {
        val up = Relay()
        val result = amy("--json", "relay", "probe", down, up.url, "--timeout", "5")
        assertEquals(1, result.exit)
        val relays = JsonNode.parse(result.stdout)["relays"]
        assertEquals(listOf(false, true), relays.map { it["reachable"].asBoolean() })
        assertEquals(listOf(down, up.url), relays.map { it["relay"].asText() })
        assertTrue(relays[0]["error"].asText().isNotEmpty())
        assertEquals(2, amy("relay", "probe", "--only").exit)
        assertEquals(2, amy("relay", "probe", "nonsense words").exit)
    }

    @Test
    fun aCheckedRelayComesWithItsEvent() {
        val relay = Relay()
        val result = JsonNode.parse(amy("--json", "relay", "probe", relay.url, "--checks", "all").stdout)
        val event = result["event"]
        assertEquals(30166, event["kind"].asInt())
        assertFalse(event.has("sig"))
        val tags = tags(event)
        assertEquals(listOf(relay.url), tags.named("d"))
        assertEquals(1, tags.named("rtt-open").size)
        assertEquals(1, tags.named("rtt-read").size)
        assertEquals(1, tags.named("rtt-write").size)
        assertContains(tags.named("N"), "11")
        assertTrue(result["write_accepted"].asBoolean())
        assertContains(event["content"].asText(), "supported_nips")
        assertContains(relay.asked, "EVENT")
    }

    @Test
    fun aCheckNobodyAskedForIsNotRun() {
        val relay = Relay()
        val result = JsonNode.parse(amy("--json", "relay", "info", relay.url, "--nip66", "open,read").stdout)
        assertFalse("EVENT" in relay.asked, "it published")
        assertFalse(result.has("rtt_write_ms"))
        assertTrue(result.has("rtt_read_ms"))

        val written = JsonNode.parse(amy("--json", "relay", "probe", Relay().url, "--checks", "write").stdout)
        assertFalse(written.has("rtt_read_ms"))
        assertEquals(emptyList(), tags(written["event"]).named("rtt-read"))
        assertEquals(2, amy("relay", "probe", relay.url, "--checks", "open,smell").exit)
    }

    /** Signed in or not: the account's key must not hide that the relay asks. */
    @Test
    fun aSignInWallIsWrittenDown() =
        withSharedAmyHome {
            assertEquals(0, amy("--secret-backend", "plaintext", "--account", "alice", "init").exit)
            val relay = Relay(VerifyPolicy + SignInPolicy("ws://127.0.0.1:7799/".normalizeRelayUrl()))
            val result = JsonNode.parse(amy("--json", "relay", "probe", relay.url, "--checks", "read,write").stdout)
            assertEquals(listOf("auth"), tags(result["event"]).named("R"))
            assertFalse("AUTH" in relay.asked)
            assertContains(result["error"].asText(), "auth-required")
        }

    @Test
    fun aRelayThatIsDownHasNoEvent() {
        val result = amy("--json", "relay", "probe", down, "--checks", "all")
        assertEquals(1, result.exit)
        assertEquals("", result.stdout)
        assertContains(result.stderr, "unreachable")
    }

    @Test
    fun theDocumentIsPrintedAsServed() {
        val odd = page("""{"name":"x","mine":{"a":[1]},"limitation":{"max_limit":9999999999},"supported_nips":[1,"FE"]}""")
        val result = JsonNode.parse(amy("--json", "relay", "info", odd).stdout)
        assertEquals("9999999999", result["info"]["limitation"]["max_limit"].asText())
        assertEquals(1, result["info"]["mine"]["a"][0].asInt())
        assertFalse(result.has("status"))

        val plain = JsonNode.parse(amy("--json", "relay", "info", page("""{"name":"x"}""")).stdout)
        assertEquals(listOf("relay", "url", "info"), plain.fieldNames().asSequence().toList())
    }

    @Test
    fun anAnswerThatIsNoDocumentIsAnError() {
        for (url in listOf(page("<html>"), page("[]"), page("nope", 500), down)) {
            val result = amy("--json", "relay", "info", url)
            assertEquals(1, result.exit)
            assertContains(result.stderr, "http_error")
        }
        val walled = JsonNode.parse(amy("--json", "relay", "info", page("""{"name":"pay first"}""", 402)).stdout)
        assertEquals(402, walled["status"].asInt())
        assertEquals("pay first", walled["info"]["name"].asText())
    }

    @Test
    fun manyRelaysEachGetALine() {
        val result = amy("--json", "relay", "info", page("""{"name":"a"}"""), page("<html>"), page("""{"name":"c"}"""))
        assertEquals(1, result.exit)
        assertEquals(listOf("a", "c"), result.stdoutLines.map { JsonNode.parse(it)["info"]["name"].asText() })
        assertEquals(1, JsonNode.parse(result.stderr.lines().single { it.startsWith("{") })["input_index"].asInt())
    }
}
