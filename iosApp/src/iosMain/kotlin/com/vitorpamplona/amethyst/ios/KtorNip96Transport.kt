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
package com.vitorpamplona.amethyst.ios

import com.vitorpamplona.amethyst.commons.service.uploads.nip96.Nip96HttpResponse
import com.vitorpamplona.amethyst.commons.service.uploads.nip96.Nip96HttpTransport
import io.ktor.client.HttpClient
import io.ktor.client.plugins.onUpload
import io.ktor.client.request.delete
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders

/** [Nip96HttpTransport] over the app's Ktor clients, picked by URL like the Blossom uploads. */
class KtorNip96Transport(
    private val httpClient: (String) -> HttpClient,
) : Nip96HttpTransport<ByteArray> {
    override suspend fun get(
        url: String,
        accept: String?,
    ): Nip96HttpResponse = httpClient(url).get(url) { accept?.let { header(HttpHeaders.Accept, it) } }.toNip96()

    override suspend fun postMultipart(
        url: String,
        authorization: String?,
        fields: List<Pair<String, String>>,
        fileName: String,
        contentType: String?,
        length: Long,
        body: ByteArray,
        onUploadProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)?,
    ): Nip96HttpResponse {
        val parts =
            formData {
                fields.forEach { (name, value) -> append(name, value) }
                append(
                    "file",
                    body,
                    Headers.build {
                        contentType?.let { append(HttpHeaders.ContentType, it) }
                        append(HttpHeaders.ContentDisposition, "filename=\"$fileName\"")
                    },
                )
            }
        return httpClient(url)
            .submitFormWithBinaryData(url, parts) {
                authorization?.let { header(HttpHeaders.Authorization, it) }
                if (onUploadProgress != null) onUpload { sent, total -> onUploadProgress(sent, total ?: length) }
            }.toNip96()
    }

    override suspend fun delete(
        url: String,
        authorization: String?,
    ): Nip96HttpResponse = httpClient(url).delete(url) { authorization?.let { header(HttpHeaders.Authorization, it) } }.toNip96()

    private suspend fun HttpResponse.toNip96() = Nip96HttpResponse(status.value, bodyAsText())
}
