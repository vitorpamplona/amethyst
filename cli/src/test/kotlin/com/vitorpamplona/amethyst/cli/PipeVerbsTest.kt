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
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The verbs as stages of a pipe, none of them near a relay: many inputs in, one result each out, bare where the next stage wants it. */
class PipeVerbsTest {
    private val signer = NostrSignerSync(KeyPair())

    private fun note(
        text: String,
        at: Long = 1_700_000_000,
        vararg tags: Array<String>,
    ): Event = signer.sign(TextNoteEvent.build(text, createdAt = at) { tags.forEach { add(it) } })

    private fun any(
        kind: Int,
        vararg tags: Array<String>,
    ): Event = signer.sign(EventTemplate(1_700_000_000, kind, arrayOf(*tags), ""))

    private fun tampered(event: Event) = event.toJson().replace("\"content\":\"", "\"content\":\"X")

    private fun CliResult.json() = stdoutLines.map(JsonNode::parse)

    private fun CliResult.errors() = stderr.lines().filter { it.startsWith("{") }.map(JsonNode::parse)

    private fun CliResult.ok() = also { assertEquals(0, exit, stderr) }

    // --- verify ---

    @Test
    fun verifyReportsEveryEventInOrderAndTheIdItShouldHave() {
        val events = (1..150).map { note("n$it") }
        val lines = events.map { it.toJson() }.toMutableList().also { it[70] = tampered(events[70]) }
        val r = amyPiped(lines.joinToString("\n"), "--json", "verify").ok()
        assertEquals(events.map { it.id }, r.json().map { it["id"].asText() })
        val bad = r.json().single { !it["valid"].asBoolean() }
        assertFalse(bad["id_ok"].asBoolean())
        assertTrue(bad["expected_id"].asText() != events[70].id && bad["expected_id"].asText().length == 64)
        assertFalse(bad.has("serialized"))
        assertContains(amy("--json", "-v", "verify", lines[70]).json().single()["serialized"].asText(), "Xn71")
    }

    @Test
    fun strictIsAGateAndPassAStage() {
        val good = note("good")
        val input = "${good.toJson()}\n${tampered(note("bad"))}\n"
        val strict = amyPiped(input, "--json", "verify", "--strict")
        assertEquals(1, strict.exit)
        assertFalse(strict.json().single()["valid"].asBoolean())
        val quietlyGood = amy("--json", "verify", "--strict", good.toJson()).ok()
        assertEquals("", quietlyGood.stdout)

        val pass = amyPiped(input, "verify", "--pass").ok()
        assertEquals(listOf(good.toJson()), pass.stdoutLines)
        assertContains(pass.stderr, "warning:")
        assertEquals(listOf(good.toJson()), amyPiped(input, "--jsonl", "verify", "--pass", "--strict").also { assertEquals(1, it.exit) }.stdoutLines)
        assertEquals(2, amyPiped(input, "--jsonl", "verify").exit)
    }

    @Test
    fun anUnsignedEventIsStillAnErrorThatSaysWhatIsMissing() {
        val e = note("x")
        val noSig = """{"id":"${e.id}","pubkey":"${e.pubKey}","created_at":${e.createdAt},"kind":1,"tags":[],"content":"x"}"""
        val r = amy("--json", "verify", noSig)
        assertEquals(2, r.exit)
        assertContains(r.errors().single()["detail"].asText(), "no sig")
        assertEquals(e.id, r.errors().single()["expected_id"].asText())
        assertEquals(2, amy("--json", "verify", "{}").exit)
    }

    // --- encode ---

    @Test
    fun encodeTakesManyValuesAndLines() {
        val other = NostrSignerSync(KeyPair()).pubKey
        val npubs = amy("--json", "encode", "npub", signer.pubKey, other).ok().json().map { it["npub"].asText() }
        assertEquals(npubs, amyPiped("${signer.pubKey}\n$other\n", "--json", "encode", "npub").ok().json().map { it["npub"].asText() })
        assertEquals(listOf(signer.pubKey, other), amyPiped(npubs.joinToString("\n"), "--json", "decode").ok().json().map { it["pubkey"].asText() })
        val mixed = amy("--json", "encode", "nprofile", signer.pubKey, "zz", "--relay", "wss://r.example")
        assertEquals(1, mixed.exit)
        assertEquals(1, mixed.json().size)
        assertEquals(1, mixed.errors().single()["input_index"].asLong())
        val naddrs = amy("--json", "encode", "naddr", "a", "b", "--kind", "30023", "--pubkey", signer.pubKey).ok().json()
        assertEquals(listOf("a", "b"), naddrs.map { amy("--json", "decode", it["naddr"].asText()).json().single()["identifier"].asText() })
    }

    @Test
    fun aBadSecretKeyIsNotRepeated() {
        val secret = "7".repeat(63)
        val r = amyPiped(secret, "--json", "encode", "nsec")
        assertEquals(2, r.exit)
        assertFalse(secret in r.stdout + r.stderr)
    }

    @Test
    fun anEventBecomesTheCodeItsKindAsksFor() {
        fun decoded(
            event: Event,
            vararg more: String,
        ): JsonNode {
            val code = amyPiped(event.toJson(), "encode", "--field", if (event.kind == 31_999 && more.isEmpty()) "naddr" else "nevent", *more).ok().stdoutLines.single()
            return amy("--json", "decode", code).json().single()
        }
        val note = decoded(note("x", 1_700_000_000, arrayOf("r", "wss://hint.example"), arrayOf("r", "https://not.a.relay")))
        assertEquals("nevent", note["type"].asText())
        assertEquals(listOf("wss://hint.example/"), note["relays"].map { it.asText() })
        // A kind quartz has no class for is addressable all the same.
        assertEquals("thing", decoded(any(31_999, arrayOf("d", "thing")))["identifier"].asText())
        assertEquals("nevent", decoded(any(30_023, arrayOf("d", "")))["type"].asText())
        assertEquals("nevent", decoded(any(30_023, arrayOf("d", "x".repeat(300))))["type"].asText())
    }

    @Test
    fun decodeThenEncodeGivesTheCodesBack() {
        val id = note("x").id
        val codes =
            listOf(
                arrayOf("npub", signer.pubKey),
                arrayOf("note", id),
                arrayOf("nevent", id, "--author", signer.pubKey, "--kind", "1", "--relay", "wss://a.example"),
                arrayOf("nprofile", signer.pubKey, "--relay", "wss://a.example,wss://b.example"),
                arrayOf("naddr", "slug", "--kind", "30023", "--pubkey", signer.pubKey, "--relay", "wss://a.example"),
            ).map { amy("encode", *it, "--field", it[0]).ok().stdoutLines.single() }
        val decoded = amyPiped(codes.joinToString("\n"), "--json", "decode").ok().stdout
        val again = amyPiped(decoded, "--json", "encode").ok().json()
        assertEquals(codes, again.map { it.first().asText() })
    }

    @Test
    fun aPointerIsToldApartByWhatItHas() {
        fun type(json: String) =
            amy("--json", "encode", json)
                .ok()
                .json()
                .single()
                .fieldNames()
                .next()
        assertEquals("nevent", type("""{"id":"${"a".repeat(64)}"}"""))
        assertEquals("nprofile", type("""{"pubkey":"${signer.pubKey}"}"""))
        assertEquals("naddr", type("""{"pubkey":"${signer.pubKey}","kind":30023,"identifier":"x"}"""))
        assertEquals(2, amy("encode", """{"name":"x"}""").exit)
        assertEquals(2, amy("encode", "npub", """{"id":"${"a".repeat(64)}"}""").exit)
    }

    // --- filter ---

    @Test
    fun filterMatchesEventsAndPrintsThemAsTheyCame() {
        val a = note("a", 100, arrayOf("t", "x"))
        val b = note("b", 200)
        val partial = """{"kind":1,"tags":[["t","x"]]}"""
        val input = listOf(a.toJson(), b.toJson(), partial).joinToString("\n")
        assertEquals(listOf(a.toJson(), partial), amyPiped(input, "filter", "-", "--tag", "t=x").ok().stdoutLines)
        assertEquals(listOf(b.toJson()), amyPiped(input, "--jsonl", "filter", "-", "--since", "150").ok().stdoutLines)
        assertEquals(listOf(a.toJson()), amyPiped(input, "filter", "-", "--kind", "1", "--limit", "1").ok().stdoutLines)
        assertEquals("", amyPiped(input, "filter", "-", "--kind", "9").ok().stdout)
        assertEquals(2, amyPiped(input, "filter", "-", "--search", "a").exit)
    }

    @Test
    fun pipedDataAloneLeavesFilterPrintingTheFilter() {
        val r = amyPiped(note("a").toJson(), "--json", "filter", "--kind", "1").ok()
        assertEquals("""{"kinds":[1]}""", r.stdoutLines.single())
    }

    @Test
    fun aFilterAsTheWebsocketMessage() {
        val req = amy("filter", "--kind", "1", "--filter", """{"authors":["${signer.pubKey}"]}""", "--as", "req", "--sub-id", "s1").ok()
        assertEquals("""["REQ","s1",{"authors":["${signer.pubKey}"],"kinds":[1]}]""".length, req.stdoutLines.single().length)
        assertTrue(req.stdout.startsWith("""["REQ","s1",{"""), req.stdout)
        assertTrue(amy("--json", "filter", "--kind", "1", "--as", "count").ok().stdout.startsWith("""["COUNT",""""))
        assertEquals(2, amy("filter", "--kind", "1", "--as", "x").exit)
    }

    @Test
    fun filtersFromJsonAreMergedWithTheFlags() {
        val r = amyPiped("""{"kinds":[1],"limit":5}""", "--json", "filter", "--filter", "-", "--kind", "7", "--limit", "3").ok().json().single()
        assertEquals(listOf(1L, 7L), r["kinds"].map { it.asLong() })
        assertEquals(3, r["limit"].asInt())
        // A filter that did not parse, or asks something no relay knows, must never run as an empty one.
        assertEquals(2, amy("filter", "--filter", """{"kind":[1]}""").exit)
        assertEquals(2, amy("filter", "--filter", "nope").exit)
    }

    // --- event ---

    @Test
    fun anEventIsCompletedChangedOrPassedOn() =
        withSharedAmyHome {
            val run = arrayOf("--account", "a", "--secret-backend", "plaintext")
            val me = amy(*run, "init", "--field", "hex").ok().stdoutLines.single()

            fun event(
                stdin: String,
                vararg argv: String,
            ) = amyPiped(stdin, "--jsonl", *run, "event", *argv).ok().stdoutLines.map { Event.fromJson(it) }

            val made = event("""{"tags":[["t","spam"]]}""" + "\n" + """{"content":"own","kind":7,"created_at":5}""", "-", "--tag", "x=y")
            assertEquals(listOf(listOf("t", "spam"), listOf("x", "y")), made[0].tags.map { it.toList() })
            assertEquals(listOf(1, 7), made.map { it.kind })
            assertEquals(5, made[1].createdAt)
            assertTrue(made.all { it.verify() && it.pubKey == me })

            val signed = note("theirs")
            // Without a flag about the event the pipe is read as it is.
            assertEquals(listOf(signed.toJson()), amyPiped(signed.toJson(), "--jsonl", *run, "event").ok().stdoutLines)
            assertEquals(me, event(signed.toJson(), "-", "--force-sign").single().pubKey)
            assertEquals(me, event(tampered(signed), "-").single().pubKey)
            assertEquals("new", event(signed.toJson(), "-", "--content", "new").single().content)

            assertEquals(1, amyPiped("""{"kind":1}""" + "\nbroken\n", "--jsonl", *run, "event").exit)
            assertEquals(2, amyPiped("", *run, "event").exit)
            assertEquals(2, amy(*run, "event", "--content", "x").exit)
            assertEquals("  body \n", event("  body \n\n", "--kind", "1", "--content-file", "-").single().content)
        }

    @Test
    fun anUnsignedEventNeedsNoAccount() {
        val e = note("x")
        val r = amy("--json", "event", """{"content":"x","created_at":${e.createdAt}}""", "--no-sign", "--author", e.pubKey).ok().json().single()
        assertEquals(e.id, r["event"]["id"].asText())
        assertFalse(r["event"].has("sig"))
        assertEquals(2, amy("event", "{}", "--no-sign").exit)
        assertEquals(2, amy("event", "{}", "--no-sign", "--publish").exit)
    }

    @Test
    fun anEnvelopeIsTheMessageAlone() =
        withSharedAmyHome {
            val e = note("x")
            val run = arrayOf("--account", "a", "--secret-backend", "plaintext")
            amy(*run, "init").ok()
            for (mode in listOf(emptyArray(), arrayOf("--json"), arrayOf("--jsonl"))) {
                assertEquals("""["EVENT",${e.toJson()}]""", amy(*mode, *run, "event", e.toJson(), "--envelope").ok().stdoutLines.single())
            }
        }

    // --- pow and gift: bare events ---

    @Test
    fun minedAndWrappedEventsComeBareUnderJsonl() =
        withSharedAmyHome {
            val run = arrayOf("--jsonl", "--account", "a", "--secret-backend", "plaintext")
            val me = amy(*run.drop(1).toTypedArray(), "init", "--field", "npub").ok().stdoutLines.single()
            val mined = amyPiped("""{"kind":1,"content":"a"}""" + "\n" + """{"kind":1,"content":"b"}""", *run, "pow", "mine", "--target", "4").ok().json()
            assertEquals(listOf("a", "b"), mined.map { it["content"].asText() })
            assertTrue(mined.all { it["id"].asText().startsWith("0") })
            val signed = amyPiped(mined.joinToString("\n"), *run, "event").ok().stdout
            val wrap = amyPiped(signed.lines().first(), *run, "gift", "wrap", "--to", me).ok()
            assertEquals(1059, wrap.json().single()["kind"].asInt())
            assertEquals(
                "a",
                amyPiped(wrap.stdout, *run, "gift", "unwrap")
                    .ok()
                    .json()
                    .single()["content"]
                    .asText(),
            )
        }

    // --- output ---

    @Test
    fun oneFieldComesBare() {
        val event = note("two\nlines", 1_700_000_000, arrayOf("t", "a"))
        assertEquals(signer.pubKey + "\n", amy("--field", "pubkey", "decode", amy("encode", "npub", signer.pubKey, "--field", "npub").stdout.trim()).ok().stdout)
        assertEquals("true\n", amy("verify", event.toJson(), "--field", "valid").ok().stdout)
        val missing = amy("verify", event.toJson(), "--field", "nope")
        assertEquals(1, missing.exit)
        assertEquals("", missing.stdout)
        assertContains(missing.stderr, "no_such_field")
        assertContains(missing.stderr, "signature_ok")
        assertEquals("wss://a.example/\nwss://b.example/\n", amyPiped(amy("encode", "nprofile", signer.pubKey, "--relay", "wss://a.example,wss://b.example", "--field", "nprofile").stdout, "decode", "--field", "relays").ok().stdout)
        assertEquals(2, amy("--jsonl", "--field", "id", "verify", "--pass", event.toJson()).exit)
    }

    @Test
    fun quietDropsWarningsAndTwiceEverything() {
        val bad = tampered(note("x"))
        assertContains(amy("verify", "--pass", bad).ok().stderr, "warning:")
        assertEquals("", amy("-q", "verify", "--pass", bad).ok().stderr)
        val error = amy("-q", "verify", "nope")
        assertEquals(2, error.exit)
        assertContains(error.stderr, "error:")
        val silent = amy("-qq", "verify", "nope")
        assertEquals(CliResult(2, "", ""), silent)
        assertEquals("", amy("--quiet", "--quiet", "verify", bad).ok().stdout)
    }
}
