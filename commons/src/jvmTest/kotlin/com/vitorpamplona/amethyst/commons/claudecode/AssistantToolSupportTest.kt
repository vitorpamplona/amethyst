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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class AssistantToolSupportTest {
    private val id = "f3e1d0c6a1b8a4e1b7c5d1e2f3a4b5c6d7e8f9a0b1c2d3e4f5a6b7c8d9e0f1a2"
    private val key = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"

    private fun args(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    @Test
    fun eventIdsReadAsHexIds() {
        val expected = NoteRef.Id(id)
        assertEquals(expected, noteRefOf(id))
        assertEquals(expected, noteRefOf(id.uppercase()))
        assertEquals(expected, noteRefOf(NNote.create(id)))
        assertEquals(expected, noteRefOf("nostr:" + NNote.create(id)))
        assertEquals(expected, noteRefOf("  " + NEvent.create(id, key, 1, null) + "\n"))
        assertEquals(id, noteRefOf(NNote.create(id))?.key)
    }

    @Test
    fun naddrsReadAsAddressesNotIds() {
        val naddr = NAddress.create(LongFormContentEvent.KIND, key, "my-article", null)
        val ref = noteRefOf("nostr:$naddr")
        assertIs<NoteRef.Addr>(ref)
        assertEquals(LongFormContentEvent.KIND, ref.address.kind)
        assertEquals(key, ref.address.pubKeyHex)
        assertEquals("my-article", ref.address.dTag)
        assertEquals("${LongFormContentEvent.KIND}:$key:my-article", ref.key)
        // The cache's own key form is taken too.
        assertEquals(ref, noteRefOf("${LongFormContentEvent.KIND}:$key:my-article"))
        assertEquals(Address(LongFormContentEvent.KIND, key, "my-article").toValue(), ref.key)
    }

    @Test
    fun peopleAndJunkAreNotNotes() {
        assertNull(noteRefOf(NPub.create(key)))
        assertNull(noteRefOf(null))
        assertNull(noteRefOf(""))
        assertNull(noteRefOf("   "))
        assertNull(noteRefOf("hello"))
        assertNull(noteRefOf(id.drop(2)))
    }

    @Test
    fun pubkeysRead() {
        assertEquals(key, pubkeyOf(key))
        assertEquals(key, pubkeyOf(NPub.create(key)))
        assertEquals(key, pubkeyOf(" nostr:" + NPub.create(key) + " "))
        assertNull(pubkeyOf(null))
        assertNull(pubkeyOf(""))
        assertNull(pubkeyOf(NNote.create(id)))
        assertNull(pubkeyOf("bob"))
    }

    @Test
    fun pluralsAgree() {
        assertEquals("0 notes", plural(0, "note"))
        assertEquals("1 note", plural(1, "note"))
        assertEquals("2 notes", plural(2L, "note"))
        assertEquals("1 reply", plural(1, "reply", "replies"))
        assertEquals("3 replies", plural(3, "reply", "replies"))
    }

    @Test
    fun agesRead() {
        assertEquals("5 min ago", agoOf(1_000, now = 1_300))
        assertEquals("2 h ago", agoOf(0, now = 7_200))
        assertEquals("3 d ago", agoOf(0, now = 3 * 86_400))
        assertEquals("0 min", ageOf(2_000, now = 1_000))
    }

    @Test
    fun argumentsRead() {
        val a = args("""{"s":"x","n":5,"ns":"7","f":2.9,"b":true,"bs":"false","limit":500}""")
        assertEquals("x", a.string("s"))
        assertNull(a.string("n"))
        assertEquals(5L, a.long("n"))
        assertEquals(7L, a.long("ns"))
        assertEquals(2L, a.long("f"))
        assertEquals(true, a.bool("b"))
        assertEquals(false, a.bool("bs"))
        assertNull(a.bool("s"))
        assertEquals(50, limitOf(a, 30, 50))
        assertEquals(30, limitOf(args("{}"), 30, 50))
        assertEquals(1, limitOf(args("""{"limit":-4}"""), 30, 50))
    }

    @Test
    fun textShortens() {
        assertEquals("a b c", oneLine("  a\n\tb   c "))
        assertEquals("abc…", shorten("abcdef", 3))
        assertEquals("abc", shorten("abc", 3))
    }
}
