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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Bad arguments of the raw-event, query, store, DVM and app verbs exit 2 before an account or a relay is touched. */
class QueryAndEventArgsTest {
    private val key = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"

    private fun refused(vararg cases: List<String>) {
        for (argv in cases) {
            val r = amy(*argv.toTypedArray())
            assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.stdout}${r.stderr}")
            assertTrue(r.stderr.contains("bad_args"), r.stderr)
        }
    }

    private fun words(line: String) = line.split(' ')

    @Test
    fun queriesNeverDropWhatTheyCannotRead() =
        refused(
            words("fetch --kind one"),
            words("fetch --author npub1junk --relay ws://127.0.0.1:9"),
            words("fetch --since sometime"),
            words("fetch --tag e=junk"),
            words("fetch --kind 1 extra words"),
            words("fetch garbage!code"),
            listOf("fetch", "--relay", "ws://127.0.0.1:9", "--filter", "{\"kindz\":[1]}"),
            listOf("fetch", "--relay", "ws://127.0.0.1:9", "--filter", "{\"kinds\":\"1\"}"),
            listOf("fetch", "--relay", "ws://127.0.0.1:9", "--filter", "{\"authors\":[\"ab\"]}"),
            listOf("fetch", "--relay", "ws://127.0.0.1:9", "--filter", "[]"),
            words("fetch $key --paginate"),
            words("fetch --kind 1 --seen-on --paginate"),
            words("subscribe --kind 1 --limit-events 0"),
            words("subscribe --new --limit 5 --relay ws://127.0.0.1:9"),
            words("count --kind 1 stray"),
            words("count --bogus x"),
            words("filter --id junk"),
            words("sync --kind 1"),
            words("sync --relay ws://127.0.0.1:1 --bogus"),
            words("outbox"),
            words("search note"),
            words("search note x --sort sideways"),
            words("search note x --local --relay ws://127.0.0.1:1"),
            words("search bogus x"),
        )

    @Test
    fun eventsAndCodes() =
        refused(
            words("event --content hi"),
            words("event --kind 1 --created-at sometime"),
            words("event --kind 70000"),
            words("event --kind 1 --content a --content-file b"),
            words("event --kind 1 --tag &t=x"),
            words("event --kind 1 --pow 0x"),
            words("event --kind 1 stray"),
            words("event --kind 1 --client-tag --no-client-tag"),
            listOf("event", "--template", "{\"content\":\"no kind\"}"),
            listOf("event", "--template", "{\"kind\":1}", "--kind", "1"),
            listOf("event", "--template", "{\"kind\":1,\"tags\":[1]}"),
            listOf("pow", "mine", "--target", "4", "--pubkey", key, "{\"content\":\"no kind\"}"),
            words("encode nevent $key --kind abc"),
            words("encode nevent $key --identifier x"),
            words("encode nprofile $key --relay wss://"),
            words("encode naddr --kind 30023 --pubkey $key"),
            words("encode bogus $key"),
            words("verify {}"),
            words("kind usage one"),
            words("kind 1 2"),
            words("nip list extra"),
            words("ots"),
            words("ots stamp"),
            words("ots verify junk"),
            words("ots list extra"),
        )

    @Test
    fun aMistypedPrivateKeyIsNotEchoed() {
        val r = amy("encode", "nsec", key.dropLast(1))
        assertEquals(2, r.exit)
        assertFalse((r.stdout + r.stderr).contains(key.take(20)))
    }

    @Test
    fun storeDvmAndAppVerbs() =
        refused(
            words("store delete --kind 1 stray"),
            words("store delete"),
            words("store query --count --ids"),
            words("store import"),
            words("dvm"),
            words("dvm request"),
            words("dvm request $key --pay lots"),
            words("dvm request $key --wallet w"),
            words("dvm request $key --timeout 5"),
            words("dvm result"),
            words("dvm result junk"),
            words("dvm list --limit 0"),
            words("dvm favorite"),
            words("dvm favorite add $key"),
            words("app show 1:$key:x"),
            words("app search a b"),
            words("app recommend 31990:$key:x --platform palm"),
            words("agent models https://a.example/v1 extra"),
            words("schedule param"),
            words("schedule param set model"),
            words("schedule param bogus model x"),
            words("schedule param remove model extra"),
            words("schedule runner"),
            words("schedule runner clear a b"),
            words("bunker lst"),
            words("signer lst"),
        )

    @Test
    fun aSecretInAQueryIsNotEchoed() {
        val nsec = amy("--json", "encode", "nsec", key)
        val secret = Regex("nsec1[a-z0-9]+").find(nsec.stdout)!!.value
        for (argv in listOf(arrayOf("fetch", secret), arrayOf("fetch", "--author", secret), arrayOf("filter", "--tag", "p=$secret"))) {
            val r = amy(*argv)
            assertEquals(2, r.exit)
            assertFalse((r.stdout + r.stderr).contains(secret), argv.joinToString(" "))
        }
    }

    @Test
    fun codesRoundTrip() {
        val npub = Regex("npub1[a-z0-9]+").find(amy("--json", "encode", "npub", key).stdout)!!.value
        val nevent = amy("--json", "encode", "nevent", key, "--author", npub, "--kind", "1").stdout
        val decoded = JsonNode.parse(amy("--json", "decode", Regex("nevent1[a-z0-9]+").find(nevent)!!.value).stdout)
        assertTrue(decoded.toString().contains(key))
        val hex = JsonNode.parse(amy("--json", "decode", key).stdout)
        assertEquals("hex", hex["type"].asText())
        assertEquals(npub, hex["encodings"]["npub"].asText())
        val kind = JsonNode.parse(amy("--json", "kind", "30023").stdout)
        assertEquals("addressable", kind["class"].asText())
    }

    @Test
    fun aFilterIsPrintedWholeWithItsAddresses() {
        val filter = amy("--json", "filter", "--kind", "1,7", "--tag", "t=a,b", "--tag", "&p=$key", "--limit", "3")
        assertEquals(0, filter.exit, filter.stderr)
        val json = JsonNode.parse(filter.stdout).toString()
        assertTrue(json.contains("\"#t\":[\"a,b\"]"), json)
        assertTrue(json.contains("\"&p\":[\"$key\"]"), json)
    }

    @Test
    fun severalFiltersMayComeAsAnArray() {
        val filters = amy("--json", "filter", "--filter", "[{\"kinds\":[1]},{\"kinds\":[7]}]", "--limit", "5")
        assertEquals(0, filters.exit, filters.stderr)
        assertEquals(2, filters.stdoutLines.size, filters.stdout)
        assertTrue(filters.stdoutLines.all { "\"limit\":5" in it }, filters.stdout)
    }

    // The last --relay used to win, so the event never reached the first one.
    @Test
    fun everyRelayFlagIsAsked() {
        val event = amy("--json", "event", "--kind", "1", "--content", "x", "--relay", "ws://127.0.0.1:1", "--relay", "wss://")
        assertEquals(2, event.exit, event.stderr)
        assertTrue(event.stderr.contains("invalid relay url"), event.stderr)
    }
}
