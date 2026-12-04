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
package com.vitorpamplona.amethyst.commons.relays.nip11RelayInfo

import com.vitorpamplona.amethyst.commons.service.http.TinyHttpServer
import com.vitorpamplona.amethyst.commons.service.http.TinyHttpServer.Companion.endlessGzip
import com.vitorpamplona.amethyst.commons.service.http.TinyHttpServer.Companion.head
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import java.io.OutputStream
import java.net.ConnectException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Relay info is fetched for every relay a relay-list note shows, on its own: a hostile relay's
 * document must not be read whole, and its redirect must not be followed.
 */
class Nip11RetrieverTest {
    private val servers = mutableListOf<TinyHttpServer>()

    @AfterTest
    fun tearDown() = servers.forEach { it.close() }

    private fun relayAt(handler: (TinyHttpServer.TinyRequest, OutputStream) -> Unit): NormalizedRelayUrl {
        val server = TinyHttpServer(handler).also { servers.add(it) }
        return NormalizedRelayUrl("ws://127.0.0.1:${server.port}/")
    }

    private class Outcome {
        var info: Nip11RelayInformation? = null
        var error: Nip11ErrorCode? = null
    }

    private suspend fun load(relay: NormalizedRelayUrl): Outcome {
        val outcome = Outcome()
        Nip11Retriever { OkHttpClient() }.loadRelayInfo(relay, { outcome.info = it }, { _, code, _ -> outcome.error = code })
        return outcome
    }

    @Test
    fun aSmallDocumentLoads() =
        runTest {
            val relay =
                relayAt { _, out ->
                    out.head("200 OK", "Content-Type" to "application/nostr+json")
                    out.write("""{"name":"tiny"}""".toByteArray())
                }
            assertEquals("tiny", load(relay).info?.name)
        }

    @Test
    fun aGzipBombIsRefusedAtTheCap() =
        runTest {
            val relay =
                relayAt { _, out ->
                    out.head("200 OK", "Content-Type" to "application/nostr+json", "Content-Encoding" to "gzip")
                    // Starts like a document, then inflates far past the cap.
                    out.endlessGzip(8L * 1024 * 1024)
                }
            val outcome = load(relay)
            assertNull(outcome.info)
            assertEquals(Nip11ErrorCode.FAIL_TO_REACH_SERVER, outcome.error)
        }

    @Test
    fun aRedirectIsNotFollowed() =
        runTest {
            val target =
                TinyHttpServer { _, out ->
                    out.head("200 OK", "Content-Type" to "application/nostr+json")
                    out.write("""{"name":"lan"}""".toByteArray())
                }.also { servers.add(it) }
            val relay = relayAt { _, out -> out.head("302 Found", "Location" to target.url("/")) }

            val outcome = load(relay)
            assertNull(outcome.info)
            assertEquals(Nip11ErrorCode.FAIL_WITH_HTTP_STATUS, outcome.error)
            assertEquals(0, target.requests.size)
        }

    @Test
    fun unreachableServerReportsFailToReachServer() =
        runTest {
            // A fake client that simulates connection refused.
            val retriever = Nip11Retriever { _ -> throw ConnectException("Connection refused") }

            var errorCode: Nip11ErrorCode? = null
            retriever.loadRelayInfo(
                relay = NormalizedRelayUrl("ws://127.0.0.1:14591/"),
                onInfo = { error("Expected an error, got relay info") },
                onError = { _, code, _ -> errorCode = code },
            )

            assertEquals(Nip11ErrorCode.FAIL_TO_REACH_SERVER, errorCode)
        }
}
