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
package com.vitorpamplona.amethyst.commons.service.http

import io.ktor.client.HttpClient
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.writeFully
import okio.buffer
import okio.use

/**
 * [HttpPort] on Ktor (NSURLSession on iOS): [clientFor] picks the client for each URL, the role
 * client through Tor or not. The body streams from [HttpBody.open] in chunks.
 */
class KtorHttpPort(
    private val clientFor: (url: String) -> HttpClient,
) : HttpPort {
    override suspend fun <T> execute(
        request: HttpRequest,
        read: suspend (HttpResponse) -> T,
    ): T =
        clientFor(request.url)
            .prepareRequest(request.url) {
                method = HttpMethod.parse(request.method)
                // Ktor sets these from the body itself and refuses them as plain headers.
                request.headers.forEach { (name, value) ->
                    if (!name.equals(HttpHeaders.ContentType, ignoreCase = true) && !name.equals(HttpHeaders.ContentLength, ignoreCase = true)) {
                        headers.append(name, value)
                    }
                }
                request.body?.let { setBody(StreamingContent(it)) }
            }.execute { response ->
                read(
                    HttpResponse(
                        response.status.value,
                        { response.headers[it] },
                        object : HttpResponseBody {
                            override suspend fun bytes(): ByteArray = response.bodyAsBytes()

                            override suspend fun readChunks(onChunk: (buffer: ByteArray, count: Int) -> Unit): Long {
                                val channel = response.bodyAsChannel()
                                val buffer = ByteArray(CHUNK)
                                var total = 0L
                                while (true) {
                                    val n = channel.readAvailable(buffer, 0, buffer.size)
                                    if (n == -1) break
                                    if (n > 0) {
                                        onChunk(buffer, n)
                                        total += n
                                    }
                                }
                                return total
                            }
                        },
                    ),
                )
            }

    private class StreamingContent(
        private val body: HttpBody,
    ) : OutgoingContent.WriteChannelContent() {
        override val contentType: ContentType? = body.contentType?.let { ContentType.parse(it) }

        override val contentLength: Long = body.length

        override suspend fun writeTo(channel: ByteWriteChannel) {
            body.openCounting().buffer().use { source ->
                val buffer = ByteArray(CHUNK)
                while (true) {
                    val n = source.read(buffer)
                    if (n == -1) break
                    if (n > 0) channel.writeFully(buffer, 0, n)
                }
            }
        }
    }

    private companion object {
        const val CHUNK = 64 * 1024
    }
}
