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
package com.vitorpamplona.amethyst.commons.service.uploads.nip96

import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.amethyst.commons.service.http.HttpPort
import com.vitorpamplona.amethyst.commons.service.http.HttpRequest
import com.vitorpamplona.amethyst.commons.service.http.MultipartForm
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploadResult
import com.vitorpamplona.amethyst.commons.service.uploads.Nip96Port
import com.vitorpamplona.amethyst.commons.service.uploads.UploadBlob
import com.vitorpamplona.amethyst.commons.service.uploads.extensionFromMimeType
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent

/** [Nip96Client]'s requests on the platform's [HttpPort]: OkHttp on JVM and Android, Ktor on iOS. */
class HttpPortNip96Transport(
    private val http: HttpPort,
) : Nip96HttpTransport<HttpBody> {
    override suspend fun get(
        url: String,
        accept: String?,
    ): Nip96HttpResponse = http.execute(HttpRequest.get(url, listOfNotNull(accept?.let { "Accept" to it }))) { Nip96HttpResponse(it.status, it.text()) }

    override suspend fun postMultipart(
        url: String,
        authorization: String?,
        fields: List<Pair<String, String>>,
        fileName: String,
        contentType: String?,
        length: Long,
        body: HttpBody,
        onUploadProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)?,
    ): Nip96HttpResponse {
        val form = MultipartForm.of(fields, "file", fileName, body.withProgress(onUploadProgress))
        val headers = listOfNotNull(authorization?.let { "Authorization" to it })
        return http.execute(HttpRequest.post(url, form, headers)) { Nip96HttpResponse(it.status, it.text()) }
    }

    override suspend fun delete(
        url: String,
        authorization: String?,
    ): Nip96HttpResponse = http.execute(HttpRequest.delete(url, listOfNotNull(authorization?.let { "Authorization" to it }))) { Nip96HttpResponse(it.status, it.text()) }
}

/**
 * The shared [Nip96Port] of every app: [Nip96Client] over [http]. [extensionFor] names the
 * uploaded file's extension from its type before [Nip96Client]'s own table: Android passes its
 * `MimeTypeMap`, the rest keep [extensionFromMimeType].
 */
class HttpPortNip96(
    http: HttpPort,
    private val extensionFor: (mimeType: String) -> String? = ::extensionFromMimeType,
) : Nip96Port {
    private val client = Nip96Client(HttpPortNip96Transport(http))

    override suspend fun upload(
        blob: UploadBlob,
        alt: String?,
        sensitiveContent: String?,
        serverBaseUrl: String,
        httpAuth: suspend (url: String, method: String, body: ByteArray?) -> HTTPAuthorizationEvent?,
        onUploadProgress: (bytesWritten: Long, totalBytes: Long) -> Unit,
        onProcessing: (percentage: Float) -> Unit,
    ): MediaUploadResult =
        client.upload(
            body = blob.body,
            length = blob.size,
            contentType = blob.contentType,
            alt = alt,
            sensitiveContent = sensitiveContent,
            server = client.loadServerInfo(serverBaseUrl),
            onProgress = onProcessing,
            httpAuth = httpAuth,
            extensionFor = extensionFor,
            onUploadProgress = onUploadProgress,
        )
}
