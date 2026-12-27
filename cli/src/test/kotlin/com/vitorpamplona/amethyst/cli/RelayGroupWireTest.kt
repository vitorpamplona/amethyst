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
}
