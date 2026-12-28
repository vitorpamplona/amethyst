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
package com.vitorpamplona.amethyst.commons.actions

import com.sun.net.httpserver.HttpServer
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import kotlin.io.encoding.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RelayGroupLivekitTest {
    private var status = 200
    private var body = ""
    private var authorization: String? = null
    private var path: String? = null
    private val server =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                authorization = exchange.requestHeaders.getFirst("Authorization")
                path = exchange.requestURI.toString()
                if (status == 302) exchange.responseHeaders.add("Location", "/elsewhere")
                val bytes = body.encodeToByteArray()
                exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1L else bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            start()
        }
    private val relay = RelayUrlNormalizer.normalize("ws://127.0.0.1:${server.address.port}")
    private val livekit = RelayGroupLivekit(OkHttpClient())
    private val me = NostrSignerInternal(KeyPair())

    @AfterTest
    fun stop() = server.stop(0)

    @Test
    fun aMemberGetsATokenForASignedRequest() =
        runBlocking<Unit> {
            body = """{"server_url":"wss://media.example","participant_token":"a.b&c"}"""
            val access = livekit.access(relay, "room 1", me)
            assertEquals("/.well-known/nip29/livekit/room%201", path)
            assertEquals("wss://media.example", access.serverUrl)
            assertEquals("a.b&c", access.token)
            assertTrue(access.joinUrl.endsWith("token=a.b%26c"), access.joinUrl)
            assertFalse(access.toString().contains("a.b"))

            val auth = Event.fromJson(Base64.decode(assertNotNull(authorization).removePrefix("Nostr ")).decodeToString())
            assertEquals(27235, auth.kind)
            assertEquals(me.pubKey, auth.pubKey)
            assertEquals("http://127.0.0.1:${server.address.port}$path", auth.tags.first { it[0] == "u" }[1])
        }

    @Test
    fun noErrorRepeatsWhatMayHoldAToken() =
        runBlocking<Unit> {
            body = """{"participant_token":"secret"}"""
            assertFalse(assertFailsWith<RelayGroupLivekit.Refused> { livekit.access(relay, "g", me) }.message!!.contains("secret"))
            status = 302
            assertTrue(assertFailsWith<RelayGroupLivekit.Refused> { livekit.access(relay, "g", me) }.message!!.contains("302"))
            assertFalse(path == "/elsewhere")
            status = 403
            body = "not a member"
            assertTrue(assertFailsWith<RelayGroupLivekit.Refused> { livekit.access(relay, "g", me) }.message!!.contains("not a member"))
        }

    @Test
    fun aRelaySaysItRunsRoomsWith204() =
        runBlocking<Unit> {
            status = 204
            assertNull(livekit.unsupportedReason(relay))
            status = 404
            assertNotNull(livekit.unsupportedReason(relay))
        }
}
