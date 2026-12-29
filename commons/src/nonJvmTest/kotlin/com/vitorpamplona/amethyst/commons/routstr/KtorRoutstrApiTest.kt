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
package com.vitorpamplona.amethyst.commons.routstr

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [KtorRoutstrApi] against a mock node: the same requests the JVM's client sends. */
class KtorRoutstrApiTest {
    private class Seen(
        val method: String,
        val url: String,
        val auth: String?,
        val body: String,
    )

    private val seen = mutableListOf<Seen>()

    private fun api(
        status: HttpStatusCode = HttpStatusCode.OK,
        body: String,
    ): KtorRoutstrApi {
        val engine =
            MockEngine { request ->
                seen += Seen(request.method.value, request.url.toString(), request.headers[HttpHeaders.Authorization], request.body.toByteArray().decodeToString())
                respond(body, status)
            }
        return KtorRoutstrApi { HttpClient(engine) { install(HttpTimeout) } }
    }

    @Test
    fun aNewKeysInvoiceCarriesNoKeyAndATopUpsCarriesItInTheHeaderOnly() =
        runTest {
            val api = api(body = """{"invoice_id":"inv_1","bolt11":"lnbc10u1fake","amount_sats":1000,"expires_at":1794480000,"payment_hash":"ab"}""")

            assertEquals(RoutstrInvoice("inv_1", "lnbc10u1fake", 1000, 1794480000, "ab"), api.createInvoice("https://node.example/v1", 1000, RoutstrPurpose.CREATE, "sk-other"))
            assertEquals("POST", seen.last().method)
            assertEquals("https://node.example/v2/lightning/invoice", seen.last().url)
            assertNull(seen.last().auth)
            assertEquals("""{"amount_sats":1000,"purpose":"create"}""", seen.last().body)

            api.createInvoice("https://node.example/", 500, RoutstrPurpose.TOPUP, "sk-topped")
            assertEquals("Bearer sk-topped", seen.last().auth)
            assertTrue("sk-topped" !in seen.last().body)
        }

    @Test
    fun anInvoiceIdThatWouldChangeThePathIsNeverSent() =
        runTest {
            assertFailsWith<RoutstrException> { api(body = "{}").invoiceStatus("https://node.example", "../admin") }
            assertTrue(seen.isEmpty())
        }

    @Test
    fun theNodesRefusalIsParsed() =
        runTest {
            val refused = assertFailsWith<RoutstrException> { api(HttpStatusCode.Unauthorized, """{"detail":"Not authenticated"}""").balance("https://node.example", "sk-1") }
            assertEquals(401, refused.error.status)
            assertEquals("Bearer sk-1", seen.last().auth)
        }

    @Test
    fun aPaymentWithNoAnswerIsUnreachable() =
        runTest {
            val api = KtorRoutstrApi { HttpClient(MockEngine { throw IOException("gone") }) { install(HttpTimeout) } }
            val lost = assertFailsWith<RoutstrException> { api.createWithCashu("https://node.example", "cashuA") }
            assertEquals(RoutstrFailure.UNREACHABLE, lost.error.failure)
            assertNull(lost.error.code)
        }
}
