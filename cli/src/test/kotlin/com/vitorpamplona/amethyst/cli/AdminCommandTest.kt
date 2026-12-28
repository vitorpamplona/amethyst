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
import com.vitorpamplona.amethyst.cli.commands.AdminMethods
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `amy admin` against relays that record what they are sent and answer what the test says. */
class AdminCommandTest {
    private class Mock(
        status: Int = 200,
        answer: String,
    ) : AutoCloseable {
        val bodies = CopyOnWriteArrayList<String>()
        val tokens = CopyOnWriteArrayList<String>()
        private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        val url = "ws://127.0.0.1:${server.address.port}/"

        init {
            server.createContext("/") { exchange ->
                bodies += exchange.requestBody.readBytes().decodeToString()
                tokens += exchange.requestHeaders.getFirst("Authorization").orEmpty()
                val bytes = answer.encodeToByteArray()
                exchange.sendResponseHeaders(status, bytes.size.toLong().takeIf { it > 0 } ?: -1)
                exchange.responseBody.use { it.write(bytes) }
            }
            server.start()
        }

        override fun close() = server.stop(0)
    }

    private val mocks = mutableListOf<Mock>()

    private fun mock(
        status: Int = 200,
        answer: String = """{"result":true}""",
    ) = Mock(status, answer).also { mocks += it }

    @AfterTest
    fun stop() = mocks.forEach { it.close() }

    private val keys = KeyPair()
    private val hex = keys.pubKey.toHexKey()
    private val npub = NPub.create(hex)
    private val id = "ab".repeat(32)

    /** What a dry run says would be sent. It needs no account, so none is made. */
    private fun sent(vararg argv: String): String {
        val result = amy("--json", "admin", "ws://127.0.0.1:1", *argv, "--dry-run")
        assertEquals(0, result.exit, "${argv.toList()}: ${result.stderr}")
        val request = JsonNode.parse(result.stdout)["request"]
        return "${request["method"].asText()} ${request["params"]}"
    }

    private fun <T> asAlice(body: () -> T): T =
        withSharedAmyHome {
            assertEquals(0, amy("--secret-backend", "plaintext", "--account", "alice", "init").exit)
            body()
        }

    @Test
    fun aPersonIsSentAsHexHoweverTheyAreNamed() {
        for (name in listOf(hex, npub, "nostr:$npub", hex.uppercase())) assertEquals("banpubkey [\"$hex\"]", sent("ban-pubkey", name))
        assertEquals("banpubkey [\"$hex\",\"spam\"]", sent("banpubkey", npub, "--reason", "spam"))
        assertEquals("assignrole [\"$hex\",\"vip\"]", sent("assign-role", npub, "vip"))
    }

    @Test
    fun aNewClaimMakesItsOwnCodeAndTellsIt() {
        val made = JsonNode.parse(amy("--json", "admin", "ws://127.0.0.1:1", "create-claim", "--dry-run").stdout)
        assertEquals("""["${made["claim"].asText()}"]""", made["request"]["params"].toString())
        assertTrue(made["claim"].asText().length >= 12)
        assertEquals("createclaim [\"mine\"]", sent("create-claim", "mine"))
        assertEquals(2, amy("--json", "admin", "ws://127.0.0.1:1", "delete-claim", "--dry-run").exit)
    }

    @Test
    fun whatIsNotWhatItShouldBeIsNeverSent() =
        asAlice {
            val relay = mock()
            val nsec = keys.privKey!!.toNsec()
            for (argv in listOf(
                listOf("ban-pubkey", nsec),
                listOf("ban-pubkey", "abcdef"),
                listOf("ban-pubkey"),
                listOf("ban-event", "abcdef"),
                listOf("ban-event", npub),
                listOf("allow-kind", "70000"),
                listOf("allow-kind", "-1"),
                listOf("allow-kind", "one"),
                listOf("block-ip", "example.com"),
                listOf("block-ip", "1.2.3.400"),
                listOf("block-ip", "1.2.3"),
                listOf("block-ip", "1.2.3.4."),
                listOf("block-ip", "::1::"),
                listOf("list-banned-pubkeys", "extra"),
                listOf("list-banned-pubkeys", "--reason", "x"),
                listOf("delete-role", "vip", "--order", "1"),
                listOf("grant-admin", hex),
                listOf("create-role", "vip", "--color", "400"),
                listOf("call", "x", "--params", "{}"),
                listOf("bann-pubkey", hex),
            )) {
                val result = amy("--json", "admin", relay.url, *argv.toTypedArray())
                assertEquals(2, result.exit, "$argv: ${result.stdout}${result.stderr}")
                assertFalse(nsec in result.stderr, "the key was repeated")
            }
            assertEquals(emptyList(), relay.bodies)
        }

    @Test
    fun addressesAreReadWithoutDns() {
        for (ip in listOf("1.2.3.4", "255.255.255.255", "::1", "2001:db8::1", "::ffff:1.2.3.4")) assertEquals(ip, AdminMethods.ipOrNull(ip))
        for (ip in listOf("localhost", "", "1.2.3.4.5", "1.2.3.4.evil", "1.2.3.4/24", "fe80::1%eth0", "12345::", ":")) assertNull(AdminMethods.ipOrNull(ip), ip)
        assertEquals("unblockip [\"::1\"]", sent("unblock-ip", "::1"))
        assertEquals("unblockip [\"1.2.3.4\",\"mistake\"]", sent("unblock-ip", "1.2.3.4", "--reason", "mistake"))
    }

    @Test
    fun aRoleWithoutAnOrderIsZeroOnlyWhenItIsNew() {
        assertContains(sent("create-role", "vip"), ",0]")
        assertFalse(sent("edit-role", "vip", "--label", "V").endsWith(",0]"))
        asAlice {
            val edited = JsonNode.parse(amy("--json", "admin", mock().url, "edit-role", "vip", "--label", "V").stdout)
            assertContains(edited["warning"].asText(), "order")
            assertFalse(JsonNode.parse(amy("--json", "admin", mock().url, "edit-role", "vip", "--label", "V", "--description", "d", "--color", "1", "--order", "2").stdout).has("warning"))
        }
    }

    @Test
    fun khatrusMethodsAndAnyOther() {
        assertEquals("stats []", sent("stats"))
        assertEquals("grantadmin [\"$hex\",[\"banpubkey\",\"stats\"]]", sent("grant-admin", npub, "--methods", "banpubkey,stats"))
        assertEquals("revokeadmin [\"$hex\",[\"stats\"]]", sent("revokeadmin", npub, "--methods", "stats"))
        assertEquals("assignmethod [\"$hex\",\"stats\"]", sent("assign-method", npub, "stats"))
        assertEquals("unassignmethod [\"$hex\",\"stats\"]", sent("unassign-method", npub, "stats"))
        assertEquals("mine [1,{\"a\":null}]", sent("call", "mine", "--params", """[1,{"a":null}]"""))
        assertEquals("mine []", sent("call", "mine"))
    }

    @Test
    fun oneRelayKeepsItsShape() =
        asAlice {
            val result = JsonNode.parse(amy("--json", "admin", mock(answer = """{"result":["a"],"error":""}""").url, "supported-methods").stdout)
            assertEquals(listOf("relay", "method", "result"), result.fieldNames().asSequence().toList(), "a blank error is no error")
        }

    @Test
    fun severalRelaysAreAskedAndEachIsReported() =
        asAlice {
            val good = mock()
            val bad = mock(answer = """{"error":"not an admin","result":{"hint":1}}""")
            val result = amy("--json", "admin", "${bad.url},${good.url},${bad.url}", "ban-pubkey", npub)
            assertEquals(1, result.exit)
            assertEquals(good.url, JsonNode.parse(result.stdoutLines.single())["relay"].asText())
            val error = JsonNode.parse(result.stderr.lines().single { it.startsWith("{") })
            assertEquals(0, error["input_index"].asInt())
            assertEquals(bad.url, error["relay"].asText())
            assertEquals("not an admin", error["detail"].asText())
            assertEquals(1, error["result"]["hint"].asInt())
            // The token names the relay, so one signed for another would be refused, or worse, replayed.
            assertTrue(good.tokens.single() != bad.tokens.single())
        }

    @Test
    fun aRefusalKeepsTheRelaysReason() =
        asAlice {
            assertContains(amy("--json", "admin", mock(401, "url mismatch: expected X").url, "stats").stderr, "url mismatch: expected X")
            assertContains(amy("--json", "admin", mock(401, "").url, "stats").stderr, "Unauthorized")
        }

    @Test
    fun aDryRunConnectsToNobody() {
        val relay = mock()
        assertEquals(2, amy("--json", "admin", "${relay.url},ws://127.0.0.1:1", "stats", "--dry-run").stdoutLines.size)
        assertEquals(emptyList(), relay.bodies)
    }

    @Test
    fun aSecondRelayInTheMethodsPlaceSaysHow() {
        val result = amy("--json", "admin", "wss://a.example", "wss://b.example", "stats", "--dry-run")
        assertEquals(2, result.exit)
        assertContains(result.stderr, "comma-separated")
    }

    @Test
    fun everyMethodIsInTheHelp() {
        val help = assertNotNull(amy("admin", "--help").stdout)
        for (method in AdminMethods.all) assertContains(help, " ${method.name}", message = method.name)
    }
}
