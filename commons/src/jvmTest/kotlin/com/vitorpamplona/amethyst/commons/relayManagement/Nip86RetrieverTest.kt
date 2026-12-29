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
package com.vitorpamplona.amethyst.commons.relayManagement

import com.sun.net.httpserver.HttpServer
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip86RelayManagement.Nip86Client
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Request
import com.vitorpamplona.quartz.nip98HttpAuth.Nip98AuthVerifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Nip86RetrieverTest {
    private val verifier = Nip98AuthVerifier()
    private var refusals = mutableListOf<String>()

    /** A relay's NIP-86 route that takes each NIP-98 token once, as geode's does. */
    private val server =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                val body = exchange.requestBody.readBytes()
                val url = "http://127.0.0.1:${address.port}/"
                val result = runBlocking { verifier.verify(exchange.requestHeaders.getFirst("Authorization"), "POST", url, body) }
                val (code, answer) =
                    if (result is Nip98AuthVerifier.Result.Verified) {
                        200 to """{"result":{"ok":true}}"""
                    } else {
                        val reason = (result as? Nip98AuthVerifier.Result.Malformed)?.reason ?: "missing"
                        refusals += reason
                        401 to "invalid NIP-98 Authorization: $reason"
                    }
                val bytes = answer.toByteArray()
                exchange.sendResponseHeaders(code, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            start()
        }

    @AfterTest
    fun stop() = server.stop(0)

    private val client = Nip86Client(RelayUrlNormalizer.normalizeOrNull("ws://127.0.0.1:${server.address.port}/")!!, NostrSignerInternal(KeyPair()))
    private val retriever = Nip86Retriever { OkHttpClient() }

    @Test
    fun theSameCallTwiceInASecondIsSignedAgainInsteadOfRefusedAsAReplay() =
        runBlocking {
            withContext(Dispatchers.IO) {
                // Back to back, the same status read lands twice in one second: the same token id.
                repeat(4) { assertNull(retriever.execute(client, Nip86Request("stats")).error, "call $it") }
                assertTrue(refusals.isNotEmpty(), "no two calls shared a second")
                assertTrue(refusals.all { it.startsWith("replay") }, "refused for $refusals")
            }
        }

    @Test
    fun aRefusalShowsTheRelaysReason() =
        runBlocking {
            withContext(Dispatchers.IO) {
                val stranger = Nip86Client(RelayUrlNormalizer.normalizeOrNull("ws://localhost:${server.address.port}/")!!, NostrSignerInternal(KeyPair()))
                val answer = retriever.execute(stranger, Nip86Request("stats"))
                assertEquals(2, refusals.size, "refused, signed again, refused")
                assertTrue(answer.error!!.startsWith("Unauthorized: relay rejected authentication: invalid NIP-98 Authorization: url mismatch"), answer.error)
            }
        }
}
