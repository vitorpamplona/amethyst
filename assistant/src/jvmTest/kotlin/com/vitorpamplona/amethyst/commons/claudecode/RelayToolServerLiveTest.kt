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
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAwaitingOkThroughAuth
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthenticator
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.server.NostrServer
import com.vitorpamplona.quartz.nip01Core.relay.server.inprocess.InProcessWebSocket
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.FullAuthPolicy
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.utils.Hex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The relay tools end to end: the app's own [NostrClient] and [Account], talking to in-process
 * relays ([NostrServer]) over [InProcessWebSocket]: [open] serves anyone, [gated] wants NIP-42
 * AUTH before anything ([FullAuthPolicy]). No network.
 */
class RelayToolServerLiveTest {
    private val open = RelayUrlNormalizer.normalizeOrNull("wss://open.test")!!
    private val gated = RelayUrlNormalizer.normalizeOrNull("wss://gated.test")!!

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val servers =
        mapOf(
            open to NostrServer(EventStore(null)),
            gated to NostrServer(EventStore(null), policyBuilder = { FullAuthPolicy(setOf(gated)) }),
        )

    private object NeverConnects : WebSocket {
        override fun needsReconnect() = false

        override fun connect() {}

        override fun disconnect() {}

        override fun send(msg: String) = false
    }

    private val sockets =
        object : WebsocketBuilder {
            override fun build(
                url: NormalizedRelayUrl,
                out: WebSocketListener,
            ): WebSocket = servers[url]?.let { InProcessWebSocket(it, out) } ?: NeverConnects
        }

    private val client = NostrClient(sockets, scope)
    private val signer = NostrSignerInternal(KeyPair())
    private val author = NostrSignerInternal(KeyPair())

    private val account = testAccount(signer, client, scope)

    // The app answers AUTH for the pool; here the user's key always signs, as an allowed relay would.
    private val authenticator = RelayAuthenticator(client, scope) { _, template, _ -> listOf(signer.sign(template)) }

    private val tools = RelayToolServer({ account }, { sockets })

    @AfterTest
    fun tearDown() {
        authenticator.destroy()
        client.close()
        scope.cancel()
    }

    private fun args(json: String) = Json.parseToJsonElement(json).jsonObject

    private suspend fun call(
        tool: String,
        json: String,
    ) = tools.call(tool, args(json))

    private suspend fun seed(
        relay: NormalizedRelayUrl,
        vararg texts: String,
    ): List<Event> =
        texts.mapIndexed { i, text ->
            author.sign<Event>(EventTemplate(1_700_000_000L + i, 1, arrayOf(arrayOf("t", "relaytools")), text)).also {
                assertTrue(client.publishAndConfirm(it, setOf(relay)), "seeding $relay")
            }
        }

    @Test
    fun fetchesAndCountsWithRawFilters() =
        runBlocking {
            val seeded = seed(open, "one", "two", "three")
            val filter = """{"kinds":[1],"authors":["${author.pubKey}"],"#t":["relaytools"]}"""

            val fetched = call(RelayToolServer.FETCH, """{"filters":[$filter],"relays":["${open.url}"],"store":false}""")
            assertFalse(fetched.isError, fetched.text)
            assertContains(fetched.text, "Found 3 events")
            seeded.forEach { assertContains(fetched.text, it.id) }
            assertContains(fetched.text, "${open.url}: eose")

            val brief = call(RelayToolServer.FETCH, """{"filters":[$filter],"relays":["${open.url}"],"format":"brief","max_events":1,"store":false}""")
            assertContains(brief.text, "showing the newest 1")
            assertContains(brief.text, "three")
            assertFalse(brief.text.contains("\"sig\""), brief.text)

            val counted = call(RelayToolServer.COUNT, """{"filters":[$filter],"relays":["${open.url}"]}""")
            assertContains(counted.text, "${open.url}: 3")
        }

    @Test
    fun fetchStopsAtTheCollectCap() =
        runBlocking {
            seed(open, "a", "b", "c", "d")
            val capped = RelayToolServer({ account }, { sockets }, maxCollect = 2)
            val filter = """{"kinds":[1],"authors":["${author.pubKey}"],"#t":["relaytools"]}"""

            val fetched = capped.call(RelayToolServer.FETCH, args("""{"filters":[$filter],"relays":["${open.url}"],"store":false}"""))
            assertFalse(fetched.isError, fetched.text)
            assertContains(fetched.text, "Found 2 events")
            assertContains(fetched.text, "stopped at 2")
        }

    @Test
    fun fetchGetsPastAnAuthWallThroughTheAppsAuthenticator() =
        runBlocking {
            // The seeding client authenticates as the user too: the gated relay takes nothing before AUTH.
            val event = signer.sign<Event>(EventTemplate(1_700_000_100L, 1, emptyArray(), "behind the wall"))
            assertTrue(client.publishAwaitingOkThroughAuth(event, setOf(gated)).getValue(gated).accepted)

            val fetched = call(RelayToolServer.FETCH, """{"filters":[{"ids":["${event.id}"]}],"relays":["${gated.url}"],"store":false}""")
            assertFalse(fetched.isError, fetched.text)
            assertContains(fetched.text, event.id)
        }

    @Test
    fun publishesATemplateSignedByTheUserAndReportsEachRelay() =
        runBlocking {
            val result = call(RelayToolServer.PUBLISH, """{"event":{"kind":1,"content":"from the assistant","tags":[["t","relaytools"]]},"relays":["${open.url}","${gated.url}"]}""")
            assertFalse(result.isError, result.text)
            assertContains(result.text, "2 of 2 relays accepted it")
            assertContains(result.text, "\"pubkey\":\"${signer.pubKey}\"")

            val back = call(RelayToolServer.FETCH, """{"filters":[{"authors":["${signer.pubKey}"],"kinds":[1]}],"relays":["${open.url}"],"store":false}""")
            assertContains(back.text, "from the assistant")
        }

    @Test
    fun signOnlySignsAndRefusesWhatIsSignedAlready() =
        runBlocking {
            val signed = call(RelayToolServer.SIGN, """{"event":{"kind":1,"content":"just sign"}}""")
            assertFalse(signed.isError, signed.text)
            assertContains(signed.text, "\"sig\":")
            val json = signed.text.substringAfter("\n")
            val again = tools.call(RelayToolServer.SIGN, args("""{"event":$json}"""))
            assertTrue(again.isError)
        }

    @Test
    fun aRawSessionShowsExactlyWhatTheRelaySends() =
        runBlocking {
            seed(open, "raw one", "raw two")
            val opened = call(RelayToolServer.OPEN, """{"relay":"${open.url}"}""")
            assertFalse(opened.isError, opened.text)
            assertContains(opened.text, "Session s1 is open")

            val sent = call(RelayToolServer.SEND, """{"session":"s1","frame":["REQ","q",{"kinds":[1],"#t":["relaytools"]}]}""")
            assertContains(sent.text, "[\"EVENT\",\"q\"")
            assertContains(sent.text, "raw two")
            assertContains(sent.text, "[\"EOSE\",\"q\"]")

            // Nothing new since: the read waits, then says so.
            val read = call(RelayToolServer.READ, """{"session":"s1","wait_ms":100}""")
            assertContains(read.text, "no frames from the relay yet")

            val refused = call(RelayToolServer.SEND, """{"session":"s1","frame":["EVENT",{}]}""")
            assertTrue(refused.isError)
            assertContains(refused.text, RelayToolServer.SESSION_PUBLISH)

            assertContains(call(RelayToolServer.SESSIONS, "{}").text, "s1: ${open.url}")
            assertContains(call(RelayToolServer.CLOSE, """{"session":"s1"}""").text, "Closed session s1")
            assertContains(call(RelayToolServer.SESSIONS, "{}").text, "No sessions are open")
        }

    @Test
    fun aRawSessionLogsInWithRelayAuthAndThenReads() =
        runBlocking {
            val opened = call(RelayToolServer.OPEN, """{"relay":"${gated.url}"}""")
            assertContains(opened.text, "[\"AUTH\",")

            val walled = call(RelayToolServer.SEND, """{"frame":["REQ","w",{"kinds":[1]}]}""")
            assertContains(walled.text, "auth-required")

            val auth = call(RelayToolServer.AUTH, "{}")
            assertFalse(auth.isError, auth.text)
            assertContains(auth.text, "[\"OK\",")
            assertContains(auth.text, "true")

            val served = call(RelayToolServer.SEND, """{"frame":["REQ","w2",{"kinds":[1]}]}""")
            assertContains(served.text, "[\"EOSE\",\"w2\"]")

            val published = call(RelayToolServer.SESSION_PUBLISH, """{"event":{"kind":1,"content":"on the raw socket"}}""")
            assertContains(published.text, "[\"OK\",")
            assertContains(published.text, "true")
        }

    @Test
    fun theCardWarnsBeforeReplacingTheUsersOwnList() {
        val card = tools.card(RelayToolServer.PUBLISH, args("""{"event":{"kind":3,"content":"","tags":[["p","${author.pubKey}"]]}}"""))!!
        val keys = card.lines.filterIsInstance<CardText.Text>().map { it.key }
        assertEquals(listOf(CardKey.EVENT_PUBLISH, CardKey.EVENT_REPLACES, CardKey.EVENT_TAGS), keys)

        val note = tools.card(RelayToolServer.SIGN, args("""{"event":{"kind":1,"content":"hi"}}"""))!!
        assertEquals(listOf(CardKey.EVENT_SIGN_ONLY, CardKey.EVENT_CONTENT), note.lines.filterIsInstance<CardText.Text>().map { it.key })
    }

    /** The ciphertext after the tool's first line. */
    private fun payloadOf(text: String) = text.substringAfter('\n')

    @Test
    fun encryptsForAPeerWhoCanReadIt() =
        runBlocking {
            for (scheme in listOf("nip44", "nip04")) {
                val sealed = call(RelayToolServer.ENCRYPT, """{"text":"meet at noon","to":"${author.pubKey}","scheme":"$scheme"}""")
                assertFalse(sealed.isError, sealed.text)
                val ciphertext = payloadOf(sealed.text)
                assertEquals("meet at noon", author.decrypt(ciphertext, signer.pubKey), scheme)
            }
        }

    @Test
    fun decryptsWhatAPeerSentEitherScheme() =
        runBlocking {
            val npub = Hex.decode(author.pubKey).toNpub()
            val nip44 = author.nip44Encrypt("from nip-44", signer.pubKey)
            val opened = call(RelayToolServer.DECRYPT, """{"ciphertext":"$nip44","from":"$npub"}""")
            assertFalse(opened.isError, opened.text)
            assertContains(opened.text, "(NIP-44)")
            assertEquals("from nip-44", payloadOf(opened.text))

            val nip04 = author.nip04Encrypt("from nip-04", signer.pubKey)
            val old = call(RelayToolServer.DECRYPT, """{"ciphertext":"$nip04","from":"${author.pubKey}"}""")
            assertContains(old.text, "(NIP-04)")
            assertEquals("from nip-04", payloadOf(old.text))
        }

    @Test
    fun selfEncryptionRoundTrips() =
        runBlocking {
            val sealed = payloadOf(call(RelayToolServer.ENCRYPT, """{"text":"private item","to":"${signer.pubKey}"}""").text)
            assertEquals("private item", payloadOf(call(RelayToolServer.DECRYPT, """{"ciphertext":"$sealed","from":"${signer.pubKey}"}""").text))
        }

    @Test
    fun badEncryptionArgumentsSayWhatsMissing() =
        runBlocking {
            assertTrue(call(RelayToolServer.ENCRYPT, """{"text":"x","to":"nobody"}""").isError)
            assertTrue(call(RelayToolServer.ENCRYPT, """{"text":"x","to":"${author.pubKey}","scheme":"rot13"}""").isError)
            assertTrue(call(RelayToolServer.ENCRYPT, """{"to":"${author.pubKey}"}""").isError)
            assertTrue(call(RelayToolServer.DECRYPT, """{"ciphertext":"","from":"${author.pubKey}"}""").isError)
            val wrongPeer = author.nip44Encrypt("secret", signer.pubKey)
            assertTrue(call(RelayToolServer.DECRYPT, """{"ciphertext":"$wrongPeer","from":"${NostrSignerInternal(KeyPair()).pubKey}"}""").isError)
        }

    @Test
    fun encryptionAlwaysAsksWithItsOwnCard() {
        assertTrue(tools.alwaysAsks(RelayToolServer.ENCRYPT))
        assertTrue(tools.alwaysAsks(RelayToolServer.DECRYPT))
        val sealing = tools.card(RelayToolServer.ENCRYPT, args("""{"text":"hi","to":"${signer.pubKey}"}"""))!!
        assertEquals(listOf(CardKey.ENCRYPT_TEXT, CardKey.EVENT_CONTENT), sealing.lines.filterIsInstance<CardText.Text>().map { it.key })
        val opening = tools.card(RelayToolServer.DECRYPT, args("""{"ciphertext":"abc","from":"${author.pubKey}"}"""))!!
        assertEquals(listOf(CardKey.DECRYPT_TEXT), opening.lines.filterIsInstance<CardText.Text>().map { it.key })
    }
}
