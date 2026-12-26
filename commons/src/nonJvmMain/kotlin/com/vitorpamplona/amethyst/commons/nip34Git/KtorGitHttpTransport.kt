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

import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip34Git.git.GitByteSource
import com.vitorpamplona.quartz.nip34Git.git.GitHttpResponse
import com.vitorpamplona.quartz.nip34Git.git.GitHttpTransport
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.ContentType
import io.ktor.http.content.ByteArrayContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * [GitHttpTransport] on a Ktor client (on iOS the Darwin engine, so NSURLSession). [client] picks
 * the client per URL, which is where Tor routing happens. Headers go out as the git clients set
 * them; an HTTP error comes back as its status, never as an exception.
 *
 * [postStreaming] reads the whole response before handing it to `read`: `read` blocks and is not
 * suspending, so it cannot wait on Ktor's channel. A fetch or a search then holds one pack in
 * memory at a time instead of streaming it, which the port allows.
 */
class KtorGitHttpTransport(
    private val client: (String) -> HttpClient,
) : GitHttpTransport {
    override suspend fun get(
        url: String,
        headers: Map<String, String>,
    ): GitHttpResponse =
        client(url).prepareGet(url) { withHeaders(headers) }.execute { response ->
            GitHttpResponse(response.status.value, response.bodyAsBytes())
        }

    override suspend fun post(
        url: String,
        headers: Map<String, String>,
        contentType: String,
        body: ByteArray,
    ): GitHttpResponse =
        client(url)
            .preparePost(url) {
                withHeaders(headers)
                setBody(ByteArrayContent(body, ContentType.parse(contentType)))
            }.execute { response ->
                GitHttpResponse(response.status.value, response.bodyAsBytes())
            }

    override suspend fun <T> postStreaming(
        url: String,
        headers: Map<String, String>,
        contentType: String,
        body: ByteArray,
        read: (status: Int, body: GitByteSource) -> T,
    ): T {
        val response = post(url, headers, contentType, body)
        return withContext(Dispatchers.IO) { read(response.status, GitByteSource.of(response.body)) }
    }

    private fun HttpRequestBuilder.withHeaders(headers: Map<String, String>) {
        for ((name, value) in headers) header(name, value)
    }
}
