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

import com.vitorpamplona.amethyst.cli.secrets.TerminalPrompt
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip13Pow.pow
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `amy event` and `amy publish`: the event is exactly what was asked for, and goes out only when it should. */
class RawEventTest {
    private val relay = OpenRelay()

    @AfterTest
    fun teardown() {
        TerminalPrompt.answers = null
        relay.close()
    }

    private fun event(json: JsonNode) = Event.fromJson(json["event"].toString())

    private fun held() = runBlocking { relay.engine.store.count(Filter()) }

    private fun Event.tagNames() = tags.map { it[0] }

    @Test
    fun aClientTagIsAddedOnlyOnRequest() =
        withSharedAmyHome {
            initAccount()
            assertEquals(emptyList(), event(amyJson("event", "--kind", "1", "--content", "x")).tagNames())
            val tagged = event(amyJson("event", "--kind", "1", "--content", "x", "--client-tag"))
            assertEquals(listOf("client"), tagged.tagNames())
            assertTrue(tagged.verify())
        }

    @Test
    fun theLocalClientTagSettingNeedsNoRelay() =
        withSharedAmyHome {
            initAccount()
            assertEquals("off", amyJson("settings", "set", "client-tag", "off", "--local")["value"].asText())
            assertFalse(amyJson("settings", "set", "client-tag", "off", "--local")["changed"].asBoolean())
            assertTrue(amyJson("settings", "set", "client-tag", "synced", "--local")["changed"].asBoolean())
            assertEquals(2, amy("settings", "set", "relay-auth-policy", "never", "--local").exit)
        }

    @Test
    fun aMinedEventKeepsItsWork() =
        withSharedAmyHome {
            initAccount()
            val out = amyJson("event", "--kind", "7", "--content", "+", "--pow", "8", "--created-at", "1700000000", "--client-tag")
            val mined = event(out)
            assertTrue(mined.verify())
            assertTrue(mined.pow() >= 8, "$out")
            assertEquals(1700000000L, mined.createdAt, "the given time stays")
            assertEquals(setOf("client", "nonce"), mined.tagNames().toSet())
            assertEquals(8, out["pow_target"].asInt())
            assertEquals(mined.pow(), out["pow"].asInt())
            assertTrue(out.has("pow_millis"))
        }

    @Test
    fun miningThatRunsOutOfTimeSignsNothing() =
        withSharedAmyHome {
            initAccount()
            val r = amy("--json", "event", "--kind", "1", "--content", "x", "--pow", "60", "--pow-timeout", "1")
            assertEquals(124, r.exit, r.stderr)
            assertEquals("", r.stdout)
            assertEquals(2, amy("event", "--kind", "1", "--pow", "4", "--tag", "nonce=1").exit, "two nonce tags")
        }

    @Test
    fun aDryRunSendsNothingAndItsResultCanBePublished() =
        withSharedAmyHome {
            initAccount()
            val r = amy("--json", "event", "--kind", "1", "--content", "x", "--relay", relay.url, "--dry-run")
            assertEquals(0, r.exit, r.stderr)
            val out = JsonNode.parse(r.stdoutLines.single())
            assertEquals(listOf(relay.url.normalized()), out["targets"].map { it.asText() })
            assertFalse(out["published"].asBoolean())
            assertEquals(0, held())

            assertTrue(amyJson("publish", r.stdoutLines.single(), "--relay", relay.url, "--dry-run")["dry_run"].asBoolean())
            assertEquals(0, held())
            assertEquals(event(out).id, amyJson("publish", r.stdoutLines.single(), "--relay", relay.url)["event_id"].asText())
            assertEquals(1, held())
        }

    @Test
    fun confirmAsksFirst() =
        withSharedAmyHome {
            initAccount()

            fun run() = amy("--json", "event", "--kind", "1", "--content", "x", "--relay", relay.url, "--confirm")
            TerminalPrompt.answers = { _, _ -> null }
            assertEquals("not_confirmed", run().error()["error"].asText(), "nobody to ask")
            TerminalPrompt.answers = { _, _ -> "" }
            assertEquals(1, run().exit)
            assertEquals(0, held())
            TerminalPrompt.answers = { question, _ ->
                assertTrue(relay.url in question, question)
                "y"
            }
            assertEquals(0, run().exit)
            assertEquals(1, held())
        }

    @Test
    fun aPublishThatNobodyAnswersEndsAtItsTimeout() =
        withSharedAmyHome {
            initAccount()
            ServerSocket(0).use { silent ->
                val startedAt = System.nanoTime()
                val r = amy("--json", "event", "--kind", "1", "--content", "x", "--relay", "ws://127.0.0.1:${silent.localPort}", "--timeout", "2")
                assertEquals(124, r.exit, r.stdout)
                assertTrue((System.nanoTime() - startedAt) / 1_000_000_000 < 10, "gave up on time")
            }
        }

    @Test
    fun outboxAddsTheAuthorsAndTheTaggedPersonsRelays() =
        withSharedAmyHome {
            initAccount()
            val author = NostrSignerInternal(KeyPair())
            val tagged = NostrSignerInternal(KeyPair())

            fun relayList(
                who: NostrSignerInternal,
                url: String,
                marker: String,
            ) = runBlocking { relay.engine.store.insert(who.sign<Event>(1000, 10002, arrayOf(arrayOf("r", url, marker)), "")) }
            relayList(author, "wss://out.example.com/", "write")
            relayList(tagged, "wss://in.example.com/", "read")
            assertEquals(2, amyJson("fetch", "--kind", "10002", "--relay", relay.url)["count"].asInt())

            val event = runBlocking { author.sign<Event>(2000, 1, arrayOf(arrayOf("p", tagged.pubKey)), "hi") }.toJson()
            val shown = amyJson("publish", event, "--relay", relay.url, "--outbox", "--dry-run")
            assertEquals(setOf(relay.url, "wss://out.example.com/", "wss://in.example.com/"), shown["targets"].map { it.asText() }.toSet())
            assertEquals(listOf(relay.url), amyJson("publish", event, "--relay", relay.url, "--dry-run")["targets"].map { it.asText() })

            val wrap = runBlocking { author.sign<Event>(2000, 1059, arrayOf(arrayOf("p", tagged.pubKey)), "hi") }.toJson()
            assertEquals("bad_args", amy("--json", "publish", wrap, "--outbox", "--dry-run").error()["error"].asText())
        }

    /** Four go out at once, and the rest must not wait for the same dead relay again. */
    @Test
    fun severalEventsWaitForADeadRelayOnceAndAreReportedInOrder() =
        withSharedAmyHome {
            initAccount()
            val author = NostrSignerInternal(KeyPair())
            val events = (1..12).map { n -> runBlocking { author.sign<Event>(2000L + n, 1, emptyArray(), "n$n") } }
            ServerSocket(0).use { silent ->
                val startedAt = System.nanoTime()
                val dead = "ws://127.0.0.1:${silent.localPort}"
                val r = amy("--json", "publish", *events.map { it.toJson() }.toTypedArray(), "--relay", relay.url, "--relay", dead, "--timeout", "2")
                val seconds = (System.nanoTime() - startedAt) / 1_000_000_000
                assertEquals(0, r.exit, r.stderr)
                val results = r.stdoutLines.map(JsonNode::parse)
                assertEquals(events.map { it.id }, results.map { it["event_id"].asText() })
                results.forEach { result ->
                    assertEquals(listOf(relay.url.normalized()), result["published_to"].map { it.asText() })
                    assertEquals(listOf(dead.normalized()), result["rejected_by"].map { it["relay"].asText() }, "a relay that was not tried is still reported")
                }
                assertTrue("not tried" in results.last()["rejected_by"][0]["reason"].asText(), "${results.last()}")
                assertTrue(seconds < 15, "took $seconds s")
            }
        }

    @Test
    fun anErrorAmongSeveralKeepsItsPlaceAndItsIndex() =
        withSharedAmyHome {
            initAccount()
            val good = runBlocking { NostrSignerInternal(KeyPair()).sign<Event>(2000, 1, emptyArray(), "x") }.toJson()
            val r = amy("--json", "publish", good, good.replace("\"x\"", "\"y\""), good, "--relay", relay.url)
            assertEquals(1, r.exit)
            assertEquals(2, r.stdoutLines.size)
            assertEquals("invalid_event", r.error()["error"].asText())
            assertEquals(1, r.error()["input_index"].asInt())
        }

    @Test
    fun aGivenEventIsMinedOrTaggedOnlyWhenAsked() =
        withSharedAmyHome {
            initAccount()
            val who = Identity.create()
            val given = runBlocking { NostrSignerInternal(KeyPair()).sign<Event>(2000, 7, arrayOf(arrayOf("p", who.pubKeyHex)), "+") }
            assertEquals(given.id, event(amyJson("event", given.toJson(), "-p", who.npub)).id, "it names them already: nothing changed")

            val mined = event(amyJson("event", given.toJson(), "--pow", "8"))
            assertTrue(mined.verify() && mined.pow() >= 8)
            assertEquals(2000L, mined.createdAt, "its own time stays")
            assertFalse(given.pubKey == mined.pubKey)
            assertEquals(listOf("p", "client"), event(amyJson("event", given.toJson(), "--client-tag")).tagNames())
            assertEquals(2, amy("event", mined.toJson(), "--pow", "8").exit, "it has a nonce tag")
            assertEquals(2, amy("event", given.toJson(), "--no-sign", "--pow", "8").exit)
        }

    @Test
    fun publishTakesRelaysAsArguments() =
        withSharedAmyHome {
            initAccount()
            val given = runBlocking { NostrSignerInternal(KeyPair()).sign<Event>(2000, 1, emptyArray(), "x") }
            assertEquals(listOf(relay.url.normalized()), amyJson("publish", given.toJson(), relay.url)["published_to"].map { it.asText() })
            assertEquals(1, held())
        }

    @Test
    fun aShortcutAddsNothingTheEventNamesAlready() =
        withSharedAmyHome {
            initAccount()
            val who = Identity.create()
            val tags = """[["p","${who.pubKeyHex}","wss://hint.example.com"]]"""
            val event = event(amyJson("event", "--kind", "1", "--tags", tags, "-p", who.npub, "-d", "x", "-d", "x", "--tag", "t=a", "--tag", "t=a"))
            assertEquals(listOf(listOf("p", who.pubKeyHex, "wss://hint.example.com"), listOf("d", "x"), listOf("t", "a"), listOf("t", "a")), event.tags.map { it.toList() })
        }

    @Test
    fun aCodeInJsonTagsIsSignedAsItIsWithAWarning() =
        withSharedAmyHome {
            initAccount()
            val npub = Identity.create().npub
            val r = amy("--json", "event", "--kind", "1", "--tags", """[["p","$npub"]]""")
            assertEquals(npub, event(JsonNode.parse(r.stdoutLines.single())).tags[0][1])
            assertTrue("relays can't find a p tag" in r.stderr, r.stderr)
            assertEquals(2, amy("event", "--kind", "1", "-p", "nonsense").exit)
        }
}
