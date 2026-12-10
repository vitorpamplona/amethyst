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

import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.ByteArrayContent
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import okio.Buffer
import okio.IOException

actual suspend fun IRoleBasedHttpClientBuilder.sendRaw(
    request: RawRequest,
    upload: Boolean,
    maxBytes: Int,
): RawResponse {
    val client = if (upload) ktorClientForUploads(request.url) else ktorClientForImage(request.url)
    // Ktor sets these itself and refuses them as headers (OkHttp takes them): a Content-Type the
    // model gave becomes the body's type instead.
    val (engineHeaders, headers) = request.headers.partition { (name, _) -> ENGINE_HEADERS.any { it.equals(name, ignoreCase = true) } }
    val bodyType =
        (request.contentType ?: engineHeaders.lastOrNull { it.first.equals("Content-Type", ignoreCase = true) }?.second)
            ?.let { runCatching { ContentType.parse(it) }.getOrNull() }
            ?: ContentType.Application.OctetStream
    return try {
        client
            .prepareRequest(request.url) {
                method = HttpMethod.parse(request.method)
                headers.forEach { (name, value) -> header(name, value) }
                request.body?.let { bytes -> setBody(ByteArrayContent(bytes, bodyType)) }
            }.execute { response ->
                val channel = response.bodyAsChannel()
                // At most maxBytes + 1: the one past the limit says there was more. Gathered as it
                // arrives, not in a buffer of maxBytes (20 MB for a download) per request.
                val body = Buffer()
                val chunk = ByteArray(CHUNK_BYTES)
                if (request.method != "HEAD") {
                    while (body.size <= maxBytes) {
                        val n = channel.readAvailable(chunk, 0, minOf(chunk.size, (maxBytes + 1 - body.size).toInt()))
                        if (n <= 0) break
                        body.write(chunk, 0, n)
                    }
                }
                val read = body.size.toInt()
                RawResponse(
                    code = response.status.value,
                    message = response.status.description,
                    contentType = response.headers["Content-Type"],
                    headers = response.headers.entries().flatMap { (name, values) -> values.map { name to it } },
                    body = if (request.method == "HEAD") null else body.readByteArray(minOf(read, maxBytes).toLong()),
                    truncated = read > maxBytes,
                )
            }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        throw IOException(e.message ?: "The request failed", e)
    }
}

private val ENGINE_HEADERS = listOf("Content-Type", "Content-Length", "Transfer-Encoding", "Upgrade")

private const val CHUNK_BYTES = 64 * 1024
