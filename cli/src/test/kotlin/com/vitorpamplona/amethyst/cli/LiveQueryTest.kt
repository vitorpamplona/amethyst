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
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PassThroughPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `subscribe`, `count` and `fetch`'s per-relay options against in-process relays that serve, refuse or say nothing. */
class LiveQueryTest {
    private class Refuses : PassThroughPolicy() {
        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> = PolicyResult.Rejected("no reading here")
    }

    private val author = NostrSignerSync(KeyPair())
    private val notes = (1..4).map { author.sign(TextNoteEvent.build("note $it", createdAt = 1_700_000_000L + it)) }
    private lateinit var engines: List<RelayEngine>
    private lateinit var relays: List<KtorRelay>
    private val first get() = relays[0].url
    private val second get() = relays[1].url
    private val refusing get() = relays[2].url

    /** Nothing listens on port 9 of a loopback address. */
    private val dead = "ws://127.0.0.1:9/"

    @BeforeTest
    fun setup() {
        engines =
            listOf(
                RelayEngine(url = "ws://127.0.0.1:7781/".normalizeRelayUrl()),
                RelayEngine(url = "ws://127.0.0.1:7782/".normalizeRelayUrl()),
                RelayEngine(url = "ws://127.0.0.1:7783/".normalizeRelayUrl(), policyBuilder = { Refuses() }),
            )
        relays = engines.map { KtorRelay(it, host = "127.0.0.1", port = 0).start() }
        runBlocking {
            // The two hold two notes each, and share the newest.
            listOf(notes[0], notes[1], notes[3]).forEach { engines[0].store.insert(it) }
            listOf(notes[2], notes[3]).forEach { engines[1].store.insert(it) }
        }
    }

    @AfterTest
    fun teardown() {
        relays.forEach { it.stop(gracePeriodMillis = 0, timeoutMillis = 1_000) }
        engines.forEach { it.close() }
    }

    private fun error(r: CliResult) = JsonNode.parse(r.stderr.lines().single { it.startsWith("{") })

    private fun ids(r: CliResult) = JsonNode.parse(r.stdoutLines.single())["events"].map { it["id"].asText() }

    @Test
    fun aSubscriptionPrintsEachEventOnce() {
        val r = amy("--json", "subscribe", "--kind", "1", "--relay", "$first,$second", "--timeout", "2")

        assertEquals(0, r.exit, r.stderr)
        assertEquals(notes.map { it.id }.toSet(), r.stdoutLines.map { JsonNode.parse(it)["id"].asText() }.toSet())
        assertEquals(4, r.stdoutLines.size, "the note both hold is printed once")
    }

    @Test
    fun aSubscriptionNobodyServesFails() {
        val refused = amy("--json", "subscribe", "--kind", "1", "--relay", refusing, "--timeout", "20")
        assertEquals(1, refused.exit, refused.stderr)
        assertEquals("no_relay_served", error(refused)["error"].asText())
        assertContains(refused.stderr, "no reading here")

        val unreachable = amy("--json", "subscribe", "--kind", "1", "--relay", dead, "--timeout", "2")
        assertEquals(1, unreachable.exit, unreachable.stderr)
        assertEquals("unreachable", error(unreachable)["relay_errors"][dead]["reason"].asText())
    }

    @Test
    fun aSubscriptionOneRelayServesWarnsAboutTheOther() {
        val r = amy("--json", "subscribe", "--kind", "1", "--relay", "$first,$refusing", "--timeout", "2")

        assertEquals(0, r.exit, r.stderr)
        assertEquals(3, r.stdoutLines.size)
        assertContains(r.stderr, "no reading here")
    }

    @Test
    fun aCountNoRelayAnswersFails() {
        val r = amy("--json", "count", "--kind", "1", "--relay", dead, "--timeout", "2")

        assertEquals(1, r.exit, "an unreachable relay has not counted 0: ${r.stdout}")
        assertTrue(r.stdout.isBlank(), r.stdout)
        assertEquals("no_relay_served", error(r)["error"].asText())
        assertEquals("no_count", error(r)["relay_errors"][dead]["reason"].asText())
    }

    @Test
    fun aCountKeepsTheAnswersAndNamesTheRelayThatGaveNone() {
        val r = amy("--json", "count", "--kind", "1", "--relay", "$first,$dead", "--timeout", "3")

        assertEquals(0, r.exit, r.stderr)
        val result = JsonNode.parse(r.stdoutLines.single())
        assertEquals(3, result["total"].asInt(), "$result")
        assertTrue(result["relay_errors"].has(dead), "$result")
    }

    @Test
    fun aLimitPerRelayIsNotCutAcrossThem() {
        val each = amy("--json", "fetch", "--kind", "1", "--limit-per-relay", "2", "--relay", "$first,$second")
        assertEquals(0, each.exit, each.stderr)
        assertEquals(listOf(notes[3], notes[2], notes[1]).map { it.id }, ids(each))

        val all = amy("--json", "fetch", "--kind", "1", "--limit", "2", "--relay", "$first,$second")
        assertEquals(listOf(notes[3], notes[2]).map { it.id }, ids(all))

        val both = amy("--json", "fetch", "--kind", "1", "--limit", "1", "--limit-per-relay", "2", "--relay", "$first,$second")
        assertEquals(listOf(notes[3].id), ids(both), "--limit still caps what they send together")
    }

    @Test
    fun namesInFlagsAreMergedIntoEachPipedFilter() {
        val code = NPub.create(notes[0].pubKey)
        val r = amyPiped("""{"ids":["${notes[0].id}"]}""" + "\n" + """{"ids":["${notes[1].id}"]}""", "--json", "fetch", "--filter", "-", "--author", code, "--relay", first)
        assertEquals(0, r.exit, r.stderr)
        assertEquals(listOf(listOf(notes[0].id), listOf(notes[1].id)), r.stdoutLines.map { line -> JsonNode.parse(line)["events"].map { it["id"].asText() } })
    }

    @Test
    fun aForgedEventIsOnlyShownUnverifiedAndNamed() {
        val forged = Event(notes[0].id, notes[0].pubKey, notes[0].createdAt, notes[0].kind, notes[0].tags, "changed", notes[0].sig)
        val relay = ScriptedRelay { listOf("""["EVENT","$it",${forged.toJson()}]""", """["EOSE","$it"]""") }
        relay.use {
            withSharedAmyHome {
                val checked = amy("--json", "fetch", "--kind", "1", "--relay", relay.url, "--timeout", "3")
                assertEquals(0, JsonNode.parse(checked.stdoutLines.single())["count"].asInt(), checked.stdout)

                val raw = amy("--json", "fetch", "--kind", "1", "--relay", relay.url, "--timeout", "3", "--no-verify")
                assertEquals(0, raw.exit, raw.stderr)
                assertEquals(listOf(forged.id), ids(raw))
                assertEquals(forged.id, JsonNode.parse(raw.stdoutLines.single())["invalid_ids"][0].asText())

                // It was not stored: a verb that reads the store does not find it.
                assertFalse(amy("--json", "store", "stat").stdout.contains(forged.id))
                val streamed = amy("--json", "subscribe", "--kind", "1", "--relay", relay.url, "--timeout", "2", "--no-verify")
                assertEquals(1, streamed.stdoutLines.size, streamed.stderr)
                assertContains(streamed.stderr, "wrong id or signature")
            }
        }
    }
}
