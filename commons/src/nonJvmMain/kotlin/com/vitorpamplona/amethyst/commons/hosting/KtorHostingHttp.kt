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

import io.ktor.client.HttpClient
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.Parameters
import io.ktor.http.contentType
import io.ktor.utils.io.readBuffer
import kotlinx.io.IOException
import kotlinx.io.readByteArray

/** [HostingHttp] over Ktor, as OkHttpHostingHttp. [client] picks the client for each URL (Tor). */
class KtorHostingHttp(
    private val client: (String) -> HttpClient,
) : HostingHttp {
    override suspend fun request(
        method: String,
        url: String,
        jsonBody: String?,
        headers: Map<String, String>,
    ): HostingHttpResponse =
        client(url)
            .prepareRequest {
                this.method = HttpMethod.parse(method)
                url(url)
                // JSON unless the caller asks for something else (NIP-11's application/nostr+json, a registry's manifests).
                if (headers.keys.none { it.equals("Accept", ignoreCase = true) }) header("Accept", "application/json")
                headers.forEach { (name, value) -> header(name, value) }
                if (jsonBody != null) {
                    contentType(ContentType.Application.Json)
                    setBody(jsonBody)
                }
            }.execute { read(url, it) }

    override suspend fun postForm(
        url: String,
        fields: Map<String, String>,
    ): HostingHttpResponse =
        client(url)
            .prepareRequest {
                this.method = HttpMethod.Post
                url(url)
                header("Accept", "application/json")
                setBody(FormDataContent(Parameters.build { fields.forEach { (k, v) -> append(k, v) } }))
            }.execute { read(url, it) }

    private suspend fun read(
        url: String,
        response: HttpResponse,
    ): HostingHttpResponse {
        val bytes = response.bodyAsChannel().readBuffer(HostingHttp.MAX_BODY_BYTES + 1).readByteArray()
        if (bytes.size > HostingHttp.MAX_BODY_BYTES) throw IOException("$url answered with more than ${HostingHttp.MAX_BODY_BYTES} bytes")
        return HostingHttpResponse(
            response.status.value,
            bytes.decodeToString(),
            response.headers.names().associate { name -> name.lowercase() to response.headers[name].orEmpty() },
        )
    }
}
