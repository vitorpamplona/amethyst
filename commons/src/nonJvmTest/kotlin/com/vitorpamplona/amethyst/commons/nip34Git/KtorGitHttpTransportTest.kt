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
package com.vitorpamplona.amethyst.commons.nip34Git

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/** [KtorGitHttpTransport] against a mock server: headers go out as given, statuses come back as values. */
class KtorGitHttpTransportTest {
    @Test
    fun getSendsTheGitHeaders() =
        runTest {
            var protocol: String? = null
            var accept: String? = null
            val engine =
                MockEngine { request ->
                    protocol = request.headers["Git-Protocol"]
                    accept = request.headers[HttpHeaders.Accept]
                    respond(byteArrayOf(1, 2, 3), HttpStatusCode.OK)
                }

            val response = KtorGitHttpTransport { HttpClient(engine) }.get("https://example.com/r.git/info/refs", mapOf("Git-Protocol" to "version=2", "Accept" to "*/*"))

            assertEquals(200, response.status)
            assertContentEquals(byteArrayOf(1, 2, 3), response.body)
            assertEquals("version=2", protocol)
            assertEquals("*/*", accept)
        }

    @Test
    fun anErrorStatusIsAResponse() =
        runTest {
            val engine = MockEngine { respond("missing", HttpStatusCode.NotFound) }

            val response = KtorGitHttpTransport { HttpClient(engine) }.get("https://example.com/r.git/info/refs", emptyMap())

            assertEquals(404, response.status)
            assertEquals(false, response.isSuccessful)
        }

    @Test
    fun postStreamingHandsTheBodyToRead() =
        runTest {
            var method: HttpMethod? = null
            var contentType: String? = null
            var sent: ByteArray? = null
            val engine =
                MockEngine { request ->
                    method = request.method
                    contentType = request.body.contentType?.toString()
                    sent = request.body.toByteArray()
                    respond(ByteArray(10_000) { it.toByte() }, HttpStatusCode.OK)
                }

            val read =
                KtorGitHttpTransport { HttpClient(engine) }.postStreaming(
                    "https://example.com/r.git/git-upload-pack",
                    emptyMap(),
                    "application/x-git-upload-pack-request",
                    byteArrayOf(9, 8),
                ) { status, body ->
                    val buffer = ByteArray(4096)
                    var total = 0
                    while (true) {
                        val n = body.read(buffer, 0, buffer.size)
                        if (n < 0) break
                        total += n
                    }
                    status to total
                }

            assertEquals(200 to 10_000, read)
            assertEquals(HttpMethod.Post, method)
            assertEquals("application/x-git-upload-pack-request", contentType)
            assertContentEquals(byteArrayOf(9, 8), sent)
        }
}
