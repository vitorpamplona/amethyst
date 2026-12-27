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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** `fetch CODE`, `search`, `outbox` and `profile show` on relays that lie, hang or are gone. */
class LookupVerbsTest {
    private val alice = NostrSignerSync(KeyPair())
    private val mallory = NostrSignerSync(KeyPair())
    private val note = alice.sign(TextNoteEvent.build("mine"))
    private val profile = alice.sign(MetadataEvent.createNew(name = "alice"))

    /** Nothing listens on port 9 of a loopback address. */
    private val dead = "ws://127.0.0.1:9/"

    /** Sends [events] whatever it is asked for. */
    private fun sends(vararg events: Event) = ScriptedRelay { subId -> events.map { """["EVENT","$subId",${it.toJson()}]""" } + """["EOSE","$subId"]""" }

    private fun error(r: CliResult) = JsonNode.parse(r.stderr.lines().single { it.startsWith("{") })

    private fun result(r: CliResult) = JsonNode.parse(r.stdoutLines.single())

    private fun ids(r: CliResult) = result(r)["events"].map { it["id"].asText() }

    private fun codeOn(relay: String) = NEvent.create(note.id, alice.pubKey, 1, relay.normalizeRelayUrl())

    @Test
    fun aRelayCantPutAnotherEventInPlaceOfTheOneNamed() {
        // Later than the real one by far, which used to win.
        val fake = mallory.sign(TextNoteEvent.build("not hers", createdAt = 4_000_000_000L))
        sends(fake).use { lying ->
            sends(note).use { honest ->
                withBootstrap(honest.url) {
                    val r = amy("--json", "fetch", codeOn(lying.url), "--timeout", "3")
                    assertEquals(listOf(note.id), ids(r), r.stderr)
                }
            }
            val byAuthor = amy("--json", "fetch", "--author", alice.pubKey, "--relay", lying.url, "--timeout", "3")
            assertEquals(0, result(byAuthor)["count"].asInt(), byAuthor.stdout)
            val live = amy("--json", "subscribe", "--author", alice.pubKey, "--relay", lying.url, "--timeout", "2")
            assertEquals("", live.stdout.trim())
        }
    }

    @Test
    fun aCodeWhoseRelayIsGoneIsLookedForElsewhere() =
        sends(note).use { honest ->
            withBootstrap(honest.url) {
                val r = amy("--json", "fetch", codeOn(dead), "--timeout", "3")
                assertEquals(0, r.exit, r.stderr)
                assertEquals(listOf(note.id), ids(r))
                assertEquals("unreachable", result(r)["relay_errors"][dead]["reason"].asText())
            }
        }

    @Test
    fun aRelayThatNeverStopsIsDoneAtTheLimit() =
        endlessRelay(alice).use { endless ->
            val started = TimeSource.Monotonic.markNow()
            val r = amy("--json", "fetch", "--kind", "1", "--limit", "5", "--relay", endless.url, "--timeout", "8")
            assertEquals(5, result(r)["count"].asInt(), r.stderr)
            assertTrue(started.elapsedNow() < 8.seconds, "${started.elapsedNow()}")
        }

    @Test
    fun aFetchWithoutALimitEndsAtTenTimesTheTimeout() =
        endlessRelay(alice).use { endless ->
            val started = TimeSource.Monotonic.markNow()
            val r = amy("--json", "fetch", "--kind", "1", "--limit", "0", "--relay", endless.url, "--timeout", "1")
            assertTrue(result(r)["count"].asInt() > 0, r.stderr)
            assertEquals("timeout", result(r)["relay_errors"][endless.url]["reason"].asText(), r.stdout)
            assertTrue(started.elapsedNow() < 20.seconds, "${started.elapsedNow()}")
        }

    @Test
    fun nobodyAnsweringIsNotNobodyFound() =
        withBootstrap(dead) {
            listOf(
                arrayOf("search", "user", "alice", "--relay", dead),
                arrayOf("search", "note", "hello", "--relay", dead),
                arrayOf("outbox", alice.pubKey),
                arrayOf("profile", "show", alice.pubKey),
                arrayOf("profile", "show", "--full", alice.pubKey),
            ).forEach { verb ->
                val r = amy("--json", *verb, "--timeout", "3")
                assertEquals(1, r.exit, "${verb.toList()}: ${r.stdout}")
                assertEquals("no_relay_served", error(r)["error"].asText())
                assertEquals("unreachable", error(r)["relay_errors"][dead]["reason"].asText())
                assertEquals("", r.stdout.trim())
            }
        }

    @Test
    fun oneRelayAnsweringIsAnAnswerThatNamesTheOthers() =
        sends(profile).use { honest ->
            withBootstrap(honest.url) {
                val search = amy("--json", "search", "user", "alice", "--relay", "${honest.url},$dead", "--timeout", "3")
                assertEquals(0, search.exit, search.stderr)
                assertEquals(1, result(search)["match_count"].asInt())
                assertEquals("unreachable", result(search)["relay_errors"][dead]["reason"].asText())
                assertEquals(1, search.stderr.lines().count { "warning:" in it }, "said once: ${search.stderr}")

                val outbox = amy("--json", "outbox", alice.pubKey, "--timeout", "3")
                assertEquals(0, outbox.exit, outbox.stderr)
                assertFalse(result(outbox)["found"].asBoolean(), "asked, and there is none")
            }
        }

    @Test
    fun aSearchForAPrivateKeyIsNotSent() =
        sends().use { relay ->
            val nsec = KeyPair().privKey!!.toNsec()
            listOf(
                arrayOf("search", "note", "who has $nsec", "--relay", relay.url),
                arrayOf("search", "user", nsec, "--relay", relay.url),
                arrayOf("fetch", "--search", nsec, "--relay", relay.url),
            ).forEach { verb ->
                val r = amy("--json", *verb, "--timeout", "2")
                assertEquals(2, r.exit, r.stdout + r.stderr)
                assertContains(r.stderr, "private key")
                assertFalse(nsec in r.stdout || nsec in r.stderr, "the key was echoed")
            }
            assertEquals(emptyList(), relay.received.toList())
        }
}
