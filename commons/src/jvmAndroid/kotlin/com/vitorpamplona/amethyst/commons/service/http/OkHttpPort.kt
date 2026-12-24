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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import okhttp3.coroutines.executeAsync
import okio.BufferedSink
import okio.use

/**
 * [HttpPort] on OkHttp: [clientFor] picks the client for each URL (the role client, through Tor or
 * not), the same `Call` and `executeAsync` the clients used before. The body streams from
 * [HttpBody.open] on every attempt, so OkHttp can retry it.
 */
class OkHttpPort(
    private val clientFor: (url: String) -> OkHttpClient,
) : HttpPort {
    override suspend fun <T> execute(
        request: HttpRequest,
        read: suspend (HttpResponse) -> T,
    ): T {
        val body = request.body?.let(::StreamingBody) ?: if (needsBody(request.method)) ByteArray(0).toRequestBody(null) else null
        val okRequest =
            Request
                .Builder()
                .url(request.url)
                .apply { request.headers.forEach { (name, value) -> addHeader(name, value) } }
                .method(request.method, body)
                .build()
        return clientFor(request.url).newCall(okRequest).executeAsync().use { response ->
            read(HttpResponse(response.code, { response.header(it) }, OkHttpResponseBody(response.body)))
        }
    }

    private fun needsBody(method: String) = method == "PUT" || method == "POST" || method == "PATCH"

    private class StreamingBody(
        private val body: HttpBody,
    ) : RequestBody() {
        override fun contentType() = body.contentType?.toMediaTypeOrNull()

        override fun contentLength() = body.length

        override fun writeTo(sink: BufferedSink) {
            body.openCounting().use { sink.writeAll(it) }
        }
    }

    private class OkHttpResponseBody(
        private val body: ResponseBody,
    ) : HttpResponseBody {
        override suspend fun bytes(): ByteArray = withContext(Dispatchers.IO) { body.bytes() }

        override suspend fun readChunks(onChunk: (buffer: ByteArray, count: Int) -> Unit): Long =
            withContext(Dispatchers.IO) {
                val buffer = ByteArray(CHUNK)
                var total = 0L
                body.byteStream().use { stream ->
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        if (read > 0) {
                            onChunk(buffer, read)
                            total += read
                        }
                    }
                }
                total
            }
    }

    private companion object {
        const val CHUNK = 64 * 1024
    }
}
