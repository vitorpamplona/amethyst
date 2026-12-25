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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.utils.Hex
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RawNostrToolsTest {
    private fun args(json: String) = Json.parseToJsonElement(json).jsonObject

    private val signer = NostrSignerInternal(KeyPair())

    private fun signed(): Event = runBlocking { signer.sign(EventTemplate<Event>(1_700_000_000, 1, arrayOf(arrayOf("t", "nostr")), "gm")) }

    // ---- filters ----

    @Test
    fun filtersAreReadAsRelaysReadThem() {
        val parsed = filtersOf(args("""{"filters":[{"kinds":[1,7],"#t":["nostr"],"limit":5}]}"""))
        val filters = assertIs<Parsed.Ok<List<Filter>>>(parsed).value
        assertEquals(listOf(1, 7), filters.single().kinds)
        assertEquals(listOf("nostr"), filters.single().tags?.get("t"))
        assertEquals(5, filters.single().limit)
    }

    @Test
    fun aSingleFilterOrOneGivenAsTextIsTakenToo() {
        assertIs<Parsed.Ok<*>>(filtersOf(args("""{"filter":{"kinds":[0]}}""")))
        assertIs<Parsed.Ok<*>>(filtersOf(args("""{"filters":"[{\"kinds\":[0]}]"}""")))
    }

    @Test
    fun anEmptyFilterIsRefusedSinceItAsksForEverything() {
        assertIs<Parsed.Problem>(filtersOf(args("""{"filters":[{}]}""")))
        assertIs<Parsed.Problem>(filtersOf(args("""{"filters":[]}""")))
        assertIs<Parsed.Problem>(filtersOf(args("""{}""")))
    }

    @Test
    fun npubsInAuthorsAndPTagsBecomeHex() {
        val hex = signer.pubKey
        val npub = Hex.decode(hex).toNpub()
        val filter = assertIs<Parsed.Ok<List<Filter>>>(filtersOf(args("""{"filters":[{"authors":["$npub"],"#p":["$npub"]}]}"""))).value.single()
        assertEquals(listOf(hex), filter.authors)
        assertEquals(listOf(hex), filter.tags?.get("p"))
    }

    @Test
    fun relayAddressesAreNormalizedAndBadOnesNamed() {
        val ok = assertIs<Parsed.Ok<List<NormalizedRelayUrl>>>(relaysOf(args("""{"relays":["relay.damus.io","wss://nos.lol/"]}""")))
        assertEquals(2, ok.value.size)
        assertTrue(ok.value.all { it.url.startsWith("wss://") })
        assertNull(relaysOf(args("""{}""")))
    }

    // ---- events ----

    @Test
    fun aTemplateIsLeftForTheUserToSign() {
        val input = assertIs<Parsed.Ok<EventInput>>(eventInputOf(args("""{"event":{"kind":30023,"content":"hi","tags":[["d","post"]]}}""")["event"])).value
        val template = assertIs<EventInput.Template>(input)
        assertEquals(30023, template.kind)
        assertEquals("post", dTagOf(template.tags))
        assertEquals(KindClass.ADDRESSABLE, kindClassOf(template.kind))
    }

    @Test
    fun aSignedEventMustVerify() {
        val event = signed()
        val good = eventInputOf(Json.parseToJsonElement(event.toJson()))
        assertIs<EventInput.Signed>(assertIs<Parsed.Ok<EventInput>>(good).value)

        val tampered = Json.parseToJsonElement(event.toJson()).jsonObject.let { JsonObject(it + ("content" to JsonPrimitive("changed"))) }
        assertIs<Parsed.Problem>(eventInputOf(tampered))
    }

    @Test
    fun badTemplatesSayWhatIsWrong() {
        assertIs<Parsed.Problem>(eventInputOf(args("""{"content":"no kind"}""")))
        assertIs<Parsed.Problem>(eventInputOf(args("""{"kind":1,"tags":[["t",1]]}""")))
        assertIs<Parsed.Problem>(eventInputOf(args("""{"kind":70000}""")))
    }

    @Test
    fun kindsAreSortedAsNip01SortsThem() {
        assertEquals(KindClass.REPLACEABLE, kindClassOf(0))
        assertEquals(KindClass.REPLACEABLE, kindClassOf(3))
        assertEquals(KindClass.REPLACEABLE, kindClassOf(10002))
        assertEquals(KindClass.EPHEMERAL, kindClassOf(22242))
        assertEquals(KindClass.REGULAR, kindClassOf(1))
    }

    // ---- frames and hashes ----

    @Test
    fun aFrameIsAJsonArrayWithAVerb() {
        assertEquals("""["REQ","s",{"kinds":[1]}]""", assertIs<Parsed.Ok<String>>(RelayToolServer.frameOf(args("""{"frame":["REQ","s",{"kinds":[1]}]}"""))).value)
        assertIs<Parsed.Ok<String>>(RelayToolServer.frameOf(args("""{"frame":"[\"CLOSE\",\"s\"]"}""")))
        assertIs<Parsed.Problem>(RelayToolServer.frameOf(args("""{"frame":"REQ"}""")))
        assertIs<Parsed.Problem>(RelayToolServer.frameOf(args("""{"frame":[1,2]}""")))
    }

    @Test
    fun aBlobHashIsFoundInALink() {
        val hash = "b1674191a88ec5cdd733e4240a81803105dc412d6c6708d53ab94fc248f4f553"
        assertEquals(hash, BlossomToolServer.hashOf("https://cdn.example.com/$hash.png"))
        assertEquals(hash, BlossomToolServer.hashOf(hash.uppercase()))
        assertNull(BlossomToolServer.hashOf("https://cdn.example.com/cat.png"))
    }

    // ---- raw sessions ----

    private class FakeSocket(
        val listener: WebSocketListener,
    ) : WebSocket {
        val sent = mutableListOf<String>()

        override fun needsReconnect() = false

        override fun connect() = listener.onOpen(12, false)

        override fun disconnect() = listener.onClosed(1000, "bye")

        override fun send(msg: String): Boolean = sent.add(msg)
    }

    private class FakeBuilder : WebsocketBuilder {
        val sockets = mutableListOf<FakeSocket>()

        override fun build(
            url: NormalizedRelayUrl,
            out: WebSocketListener,
        ): WebSocket = FakeSocket(out).also { sockets.add(it) }
    }

    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://relay.example.com")!!

    @Test
    fun aSessionHandsOverEachFrameOnceAndRemembersTheChallenge() =
        runBlocking {
            val builder = FakeBuilder()
            val session = RelaySessions().open(relay, builder)!!
            assertEquals(RelaySession.State.OPEN, session.awaitConnected(1_000))
            assertTrue(session.send("""["REQ","a",{"kinds":[1]}]"""))
            assertEquals(listOf("""["REQ","a",{"kinds":[1]}]"""), builder.sockets.single().sent)

            val listener = builder.sockets.single().listener
            listener.onMessage("""["AUTH","challenge-1"]""")
            listener.onMessage("""["EOSE","a"]""")
            assertEquals("challenge-1", session.challenge)

            val unread = session.unread()
            assertEquals(listOf("AUTH", "EOSE"), unread.filter { it.direction == SessionFrame.Direction.RECEIVED }.map { it.label })
            session.markRead(unread.last().seq)
            assertTrue(session.unread().isEmpty())

            assertTrue(session.awaitFrame(0, 10) { it.label == "EOSE" })
            assertFalse(session.awaitFrame(session.lastSeq(), 50) { it.label == "OK" })

            session.close()
            assertFalse(session.send("""["CLOSE","a"]"""))
        }

    @Test
    fun sessionsAreCappedAndClosedOnesMakeRoom() {
        val builder = FakeBuilder()
        val sessions = RelaySessions(max = 2)
        val first = sessions.open(relay, builder)!!
        sessions.open(relay, builder)!!
        assertNull(sessions.open(relay, builder))
        first.close()
        assertTrue(sessions.open(relay, builder) != null)
        assertNull(sessions[first.id])
    }
}
