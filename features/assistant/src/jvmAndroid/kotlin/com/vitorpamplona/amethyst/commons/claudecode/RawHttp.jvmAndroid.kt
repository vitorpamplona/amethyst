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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.coroutines.executeAsync

actual suspend fun IRoleBasedHttpClientBuilder.sendRaw(
    request: RawRequest,
    upload: Boolean,
    maxBytes: Int,
): RawResponse {
    val builder = Request.Builder().url(request.url)
    request.headers.forEach { (name, value) -> builder.header(name, value) }
    val body =
        request.body?.toRequestBody(request.contentType?.toMediaTypeOrNull())
            ?: if (request.method in BODY_METHODS) ByteArray(0).toRequestBody(null) else null
    builder.method(request.method, body)
    val client = if (upload) okHttpClientForUploads(request.url) else okHttpClientForImage(request.url)
    // executeAsync cancels the call, body read included, when the tool call is stopped.
    return client.newCall(builder.build()).executeAsync().use { response ->
        withContext(Dispatchers.IO) {
            val source = response.body.source()
            source.request(maxBytes.toLong() + 1)
            val available = source.buffer.size
            RawResponse(
                code = response.code,
                message = response.message,
                contentType = response.header("Content-Type"),
                headers = response.headers.map { it.first to it.second },
                body = if (request.method == "HEAD") null else source.readByteArray(minOf(available, maxBytes.toLong())),
                truncated = available > maxBytes,
            )
        }
    }
}

private val BODY_METHODS = setOf("POST", "PUT", "PATCH")
