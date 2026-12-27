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
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `amy mcp` as a client drives it: lines in, lines out, and a relay of our own behind it. */
class McpCommandTest {
    private val keys = KeyPair()
    private val author = NostrSignerSync(keys)
    private val notes = (1..3).map { author.sign(TextNoteEvent.build("note $it", createdAt = 1_700_000_000L + it)) }
    private lateinit var engine: RelayEngine
    private lateinit var relay: KtorRelay

    @BeforeTest
    fun setup() {
        engine = RelayEngine(url = "ws://127.0.0.1:7784/".normalizeRelayUrl())
        relay = KtorRelay(engine, host = "127.0.0.1", port = 0).start()
        runBlocking { notes.forEach { engine.store.insert(it) } }
    }

    @AfterTest
    fun teardown() {
        relay.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
        engine.close()
    }

    private fun serve(
        vararg messages: String,
        flags: List<String> = emptyList(),
    ): CliResult {
        val stdin = System.`in`
        System.setIn(messages.joinToString("\n").byteInputStream())
        return try {
            amy("mcp", *flags.toTypedArray())
        } finally {
            System.setIn(stdin)
        }
    }

    private fun call(
        tool: String,
        arguments: String,
    ) = """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$tool","arguments":$arguments}}"""

    private fun CliResult.result() = JsonNode.parse(stdoutLines.single())["result"]

    private fun CliResult.text() = result()["content"][0]["text"].asText()

    private fun tools(r: CliResult) = r.result()["tools"].map { it["name"].asText() }

    @Test
    fun onlyReadingToolsAreThereUnlessPublishingWasAllowed() {
        val list = """{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""
        val reading = serve(list)
        assertEquals(0, reading.exit, reading.stderr)
        assertEquals(5, tools(reading).size)
        assertFalse("publish_note" in tools(reading))
        assertTrue(reading.result()["tools"].all { it["annotations"]["readOnlyHint"].asBoolean() })

        val refused = serve(call("publish_note", """{"content":"hi","relay":"${relay.url}"}"""))
        assertTrue(refused.result()["isError"].asBoolean(), "not listed, and not answered either: ${refused.stdout}")

        withSharedAmyHome {
            assertEquals(2, serve(list, flags = listOf("--allow-publish")).exit, "publishing needs an account")
            assertEquals(0, amy("--account", "me", "--secret-backend", "plaintext", "init").exit)
            val publishing = serve(list, flags = listOf("--allow-publish"))
            assertEquals(0, publishing.exit, publishing.stderr)
            assertEquals(listOf(true), publishing.result()["tools"].filter { it["name"].asText() == "publish_note" }.map { it["annotations"]["destructiveHint"].asBoolean() })
        }
    }

    @Test
    fun readsARelayByAnyFormOfAPerson() {
        val r = serve(call("read_events_from_relay", """{"relay":"${relay.url}","kind":"1","limit":2,"pubkey":"${NPub.create(author.pubKey)}"}"""))

        assertEquals(0, r.exit, r.stderr)
        val events = JsonNode.parse(r.text())["events"]
        assertEquals(listOf(notes[2].id, notes[1].id), events.map { it["id"].asText() })
        assertEquals(notes[2].createdAt, events[0]["created_at"].asLong())
    }

    @Test
    fun aRelayThatIsDownIsAnErrorTheAgentCanRead() {
        val r = serve(call("read_events_from_relay", """{"relay":"ws://127.0.0.1:9","kind":1,"limit":2}"""))

        assertTrue(r.result()["isError"].asBoolean(), r.stdout)
        assertContains(r.text(), "127.0.0.1:9")
    }

    @Test
    fun wrongArgumentsAreExplained() {
        assertContains(serve(call("read_events_from_relay", """{"relay":"${relay.url}","limit":2}""")).text(), "`kind`")
        assertContains(serve(call("read_events_from_relay", """{"relay":"${relay.url}","kind":99999,"limit":2}""")).text(), "65535")
    }

    @Test
    fun aPrivateKeyIsNeitherShownNorPublished() {
        val nsec = keys.privKey!!.toNsec()
        listOf(
            serve(call("resolve_nostr_uri", """{"uri":"nostr:$nsec"}""")),
            serve(call("search_profile", """{"name":"$nsec"}""")),
        ).forEach { r ->
            assertTrue(r.result()["isError"].asBoolean())
            assertFalse(nsec in r.stdout || nsec in r.stderr, "the key was echoed")
            assertFalse(keys.pubKey.toHexKey() in r.stdout, "the key was decoded")
        }

        withSharedAmyHome {
            assertEquals(0, amy("--account", "me", "--secret-backend", "plaintext", "init").exit)
            val r = serve(call("publish_note", """{"content":"my key is $nsec","relay":"${relay.url}"}"""), flags = listOf("--allow-publish"))
            assertTrue(r.result()["isError"].asBoolean())
            assertFalse(nsec in r.stdout || nsec in r.stderr, "the key was echoed")
        }
        assertEquals(3, runBlocking { engine.store.query<Event>(Filter(kinds = listOf(1))) }.size)
    }
}
