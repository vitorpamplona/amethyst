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
package com.vitorpamplona.amethyst.commons.cashu.ops

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.vitorpamplona.amethyst.commons.cashu.CashuUnsavedClaim
import com.vitorpamplona.amethyst.commons.cashu.CashuUnsavedClaims
import com.vitorpamplona.amethyst.commons.cashu.MemoryClaims
import com.vitorpamplona.amethyst.commons.service.http.MintNotReachedException
import com.vitorpamplona.amethyst.commons.service.http.SendOnceMintTransport
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MeltQuoteBolt11ResponseDto
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpResponse
import com.vitorpamplona.quartz.nip60Cashu.token.CashuProof
import com.vitorpamplona.quartz.nip60Cashu.token.CashuTokenEvent
import com.vitorpamplona.quartz.nip60Cashu.token.TokenContent
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * A mint that carries a request out and whose connection then drops, over real sockets: what the
 * HTTP client does about it decides whether the wallet hears "no answer" or "already spent".
 */
class LostAnswerOverHttpTest {
    private val me = NostrSignerInternal(KeyPair())
    private val keysetId = "00ad268c4d1f5826"
    private val mint = FakeMint(keysetId, invoiceAmount = 8L)
    private val posts = CopyOnWriteArrayList<String>()

    @Volatile private var dropAnswerOf: String? = null

    private val server =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = Executors.newCachedThreadPool()
            createContext("/") { answer(it) }
            start()
        }
    private val url = "http://127.0.0.1:${server.address.port}"

    @AfterTest
    fun stop() = server.stop(0)

    private fun answer(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        val body = exchange.requestBody.readBytes().decodeToString()
        val response =
            runBlocking {
                when {
                    exchange.requestMethod == "GET" -> {
                        mint.Transport().get("https://m$path")
                    }

                    path + body in posts -> {
                        posts += path + body
                        MintHttpResponse(400, """{"code":11001,"detail":"Token already spent."}""")
                    }

                    else -> {
                        posts += path + body
                        mint.Transport().postJson("https://m$path", body)
                    }
                }
            }
        if (path == dropAnswerOf) {
            dropAnswerOf = null
            return exchange.close()
        }
        val bytes = response.body.encodeToByteArray()
        exchange.sendResponseHeaders(response.status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun sent(path: String) = posts.count { it.startsWith("$path{") }

    private val http = OkHttpClient()
    private val store = MemoryClaims()

    private fun ops() = CashuWalletOps(signer = me, publish = {}, mintTransport = SendOnceMintTransport { http }, unsaved = CashuUnsavedClaims(store))

    private suspend fun held(amount: Long): List<TokenEntry> {
        val content = TokenContent(mint = url, proofs = listOf(CashuProof(id = keysetId, amount = amount, secret = "s$amount", c = "02" + "a".repeat(64))))
        val event: Event = me.sign(CashuTokenEvent.build(content, me))
        return listOf(TokenEntry(event as CashuTokenEvent, content))
    }

    private val quote = MeltQuoteBolt11ResponseDto(quote = "q", amount = 8L, feeReserve = 0L, state = "UNPAID")

    @Test
    fun aMeltWhoseAnswerIsLostIsSentOnceAndNotReadAsUnpaid() =
        runBlocking {
            dropAnswerOf = "/v1/melt/bolt11"
            val e = assertFailsWith<Exception> { ops().meltToLightning(url, quote, held(8L)) }
            assertEquals(1, sent("/v1/melt/bolt11"))
            // "Not paid" would let the zap rail pay the same invoice again from another wallet.
            assertEquals(MeltUnconfirmedException::class, e::class)
        }

    @Test
    fun aSwapWhoseAnswerIsLostIsSentOnceAndStaysNoted() =
        runBlocking {
            dropAnswerOf = "/v1/swap"
            assertFailsWith<Exception> { ops().sendAsToken(url, 3L, held(8L)) }
            assertEquals(1, sent("/v1/swap"))
            assertEquals(listOf(CashuUnsavedClaim(url, 8L, "send_token")), store.claims.values.toList())
        }

    @Test
    fun aTokenIsHandedOverBeforeTheWalletLetsGoOfItsProofs() =
        runBlocking {
            val published = CopyOnWriteArrayList<Event>()
            val ops = CashuWalletOps(signer = me, publish = { published += it }, mintTransport = SendOnceMintTransport { http }, unsaved = CashuUnsavedClaims(store))
            var kept: String? = null
            val sent =
                ops.sendAsToken(url, 3L, held(8L)) {
                    assertTrue(published.isEmpty())
                    kept = it
                }
            assertEquals(sent.cashuToken, kept)
            assertTrue(published.isNotEmpty())
        }

    @Test
    fun aMeltThatMayStillPayKeepsItsFeeReserveNoted() =
        runBlocking {
            dropAnswerOf = "/v1/melt/bolt11"
            assertFailsWith<MeltUnconfirmedException> { ops().meltToLightning(url, quote.copy(amount = 6L, feeReserve = 2L), held(8L)) }
            assertEquals(listOf(CashuUnsavedClaim(url, 2L, "melt")), store.claims.values.toList())
        }

    @Test
    fun whatIsSavedIsNoLongerNoted() =
        runBlocking {
            ops().sendAsToken(url, 3L, held(8L))
            ops().meltToLightning(url, quote, held(16L))
            assertTrue(store.claims.isEmpty())
        }

    @Test
    fun aRequestThatNeverLeftSaysSo() =
        runBlocking {
            val transport = SendOnceMintTransport { http }
            server.stop(0)
            assertFailsWith<MintNotReachedException> { transport.postJson("$url/v1/swap", "{}") }
            Unit
        }

    @Test
    fun aReadIsStillSentAgain() =
        runBlocking {
            val transport = SendOnceMintTransport { http }
            transport.get("$url/v1/keys")
            dropAnswerOf = "/v1/checkstate"
            transport.postJson("$url/v1/checkstate", """{"Ys":[]}""")
            assertEquals(2, sent("/v1/checkstate"))
        }
}
