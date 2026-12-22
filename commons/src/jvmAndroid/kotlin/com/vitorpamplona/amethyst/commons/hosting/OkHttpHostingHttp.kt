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
package com.vitorpamplona.amethyst.commons.hosting

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.coroutines.executeAsync
import java.io.IOException

/** [HostingHttp] over OkHttp. [okHttpClient] picks the client for each URL (Tor, proxies). */
class OkHttpHostingHttp(
    private val okHttpClient: (String) -> OkHttpClient,
) : HostingHttp {
    override suspend fun request(
        method: String,
        url: String,
        jsonBody: String?,
        headers: Map<String, String>,
    ): HostingHttpResponse {
        val body: RequestBody? = jsonBody?.toRequestBody(JSON) ?: if (method == "POST" || method == "PUT" || method == "PATCH") "".toRequestBody(JSON) else null
        return execute(url, Request.Builder().url(url).method(method, body), headers)
    }

    override suspend fun postForm(
        url: String,
        fields: Map<String, String>,
    ): HostingHttpResponse {
        val form = FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) } }.build()
        return execute(url, Request.Builder().url(url).post(form), emptyMap())
    }

    private suspend fun execute(
        url: String,
        builder: Request.Builder,
        headers: Map<String, String>,
    ): HostingHttpResponse {
        // JSON unless the caller asks for something else (NIP-11's application/nostr+json, a registry's manifests).
        builder.header("Accept", "application/json")
        headers.forEach { (name, value) -> builder.header(name, value) }
        return okHttpClient(url).newCall(builder.build()).executeAsync().use { response ->
            withContext(Dispatchers.IO) {
                val source = response.body.source()
                if (!source.request(HostingHttp.MAX_BODY_BYTES + 1)) {
                    HostingHttpResponse(response.code, source.buffer.readUtf8(), response.headers.associate { (name, value) -> name.lowercase() to value })
                } else {
                    throw IOException("$url answered with more than ${HostingHttp.MAX_BODY_BYTES} bytes")
                }
            }
        }
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
