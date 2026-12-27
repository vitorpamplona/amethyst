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

import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** What `encode` and `decode` do without a network: none of these may open a relay. */
class EncodeDecodeTest {
    private val key = "46fcbe3065eaf1ae7811465924e48923363ff3f526bd6f73d7c184b16bd8ce4d"
    private val id = "a".repeat(64)
    private val npub = NPub.create(key)

    private fun ok(vararg argv: String): String {
        val r = amy(*argv)
        assertEquals(0, r.exit, r.stderr)
        return r.stdout.trim()
    }

    private fun refused(vararg argv: String): String {
        val r = amy(*argv)
        assertEquals(2, r.exit, "${argv.toList()}: ${r.stdout} ${r.stderr}")
        return r.stderr
    }

    private fun decoded(code: String) = JsonNode.parse(ok("--json", "decode", code))

    @Test
    fun aPersonIsTakenAsAnyCode() {
        assertEquals("""{"npub":"$npub"}""", ok("--json", "encode", "npub", key))
        assertEquals("""{"npub":"$npub"}""", ok("--json", "encode", "npub", "nostr:$npub"))
        refused("encode", "npub", key.dropLast(1))
        refused("encode", "npub", "see $npub")
    }

    @Test
    fun anEventCodeKeepsWhatItKnows() {
        val nevent = NEvent.create(idHex = id, author = key, kind = 1, relays = emptyList())
        val again = decoded(JsonNode.parse(ok("--json", "encode", "nevent", nevent, "--relay", "wss://r.example"))["nevent"].asText())

        assertEquals(key, again["author"].asText())
        assertEquals(1, again["kind"].asInt())
        assertEquals("wss://r.example/", again["relays"][0].asText())
        assertContains(refused("encode", "nevent", nevent, "--kind", "7"), "not the kind")
        assertContains(refused("encode", "nevent", nevent, "--author", id), "not the author")
        assertContains(refused("encode", "nevent", id, "--outbox"), "--author")
        assertContains(refused("encode", "note", NAddress.create(30023, key, "x", emptyList())), "naddr")
    }

    @Test
    fun anAddressNeedsAKindThatHasOne() {
        assertEquals("x", decoded(JsonNode.parse(ok("--json", "encode", "naddr", "x", "--kind", "30023", "--pubkey", npub))["naddr"].asText())["d"].asText().ifEmpty { "x" })
        refused("encode", "naddr", "--kind", "1", "--pubkey", key, "--identifier", "x")
        refused("encode", "naddr", "--kind", "30023", "--pubkey", key)
        refused("encode", "naddr", "--kind", "10002", "--pubkey", key, "--identifier", "x")
        ok("encode", "naddr", "--kind", "30023", "--pubkey", key, "--identifier", "")
        ok("encode", "naddr", "--kind", "10002", "--pubkey", key)
    }

    @Test
    fun aSecretKeyIsNeverRepeated() {
        val secret = "7".repeat(64)
        val nsec = JsonNode.parse(ok("--json", "encode", "nsec", secret))["nsec"].asText()

        listOf(arrayOf("encode", "npub", nsec), arrayOf("encode", "nprofile", nsec), arrayOf("encode", "nsec", nsec), arrayOf("encode", "nsec", secret.dropLast(1))).forEach { argv ->
            val said = refused(*argv)
            assertFalse(nsec in said || secret.dropLast(1) in said, "echoed a key")
        }
    }

    @Test
    fun decodePrintsOneFieldBare() {
        assertEquals(key, ok("decode", "--pubkey", npub))
        assertEquals("""{"pubkey":"$key"}""", ok("--json", "decode", npub, "--pubkey"))
        val nevent = NEvent.create(idHex = id, author = key, kind = 1, relays = emptyList())
        assertEquals(id, ok("decode", "--id", nevent))
        assertEquals(key, ok("decode", nevent, "--pubkey"))
        assertContains(refused("decode", "--id", npub), "no event id")
        refused("decode", "--id", "--pubkey", npub)
    }

    @Test
    fun badNipNumbersAreRefusedBeforeAnythingIsAsked() {
        listOf(arrayOf("nip", "opening"), arrayOf("nip", "123"), arrayOf("nip", "open", "zz"), arrayOf("nip", "open")).forEach { refused(*it) }
    }
}
