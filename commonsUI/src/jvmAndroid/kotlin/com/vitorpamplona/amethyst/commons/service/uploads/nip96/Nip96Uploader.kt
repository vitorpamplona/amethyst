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

import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploadResult
import com.vitorpamplona.quartz.nip96FileStorage.actions.PartialEvent
import com.vitorpamplona.quartz.nip96FileStorage.info.ServerInfo
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
import okhttp3.OkHttpClient
import java.io.File
import java.io.InputStream

/**
 * NIP-96 HTTP file storage over OkHttp, for Android and the desktop: [Nip96Client] (the logic every
 * platform shares, iOS included) on an [OkHttpNip96Transport]. Platforms feed it a stream or a
 * [File]; [extensionFor] lets Android consult its `MimeTypeMap` before the built-in table.
 */
class Nip96Uploader(
    /** How often the client asks the server how far along its processing is. */
    private val pollIntervalMs: Long = 500,
) {
    private fun client(okHttpClient: (String) -> OkHttpClient) = Nip96Client(OkHttpNip96Transport(okHttpClient), pollIntervalMs)

    suspend fun upload(
        file: File,
        contentType: String?,
        alt: String?,
        sensitiveContent: String?,
        serverBaseUrl: String,
        okHttpClient: (String) -> OkHttpClient,
        onProgress: (percentage: Float) -> Unit,
        httpAuth: suspend (String, String, ByteArray?) -> HTTPAuthorizationEvent?,
        onUploadProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)? = null,
    ): MediaUploadResult =
        upload(
            openStream = { file.inputStream() },
            length = file.length(),
            contentType = contentType,
            alt = alt,
            sensitiveContent = sensitiveContent,
            server = ServerInfoRetriever().loadInfo(serverBaseUrl, okHttpClient),
            okHttpClient = okHttpClient,
            onProgress = onProgress,
            httpAuth = httpAuth,
            onUploadProgress = onUploadProgress,
        )

    /**
     * Uploads the file [openStream] reads. It is called once per attempt: OkHttp writes the
     * body again when it retries, so it must return a new stream each time.
     *
     * [onUploadProgress] follows the bytes sent; [onProgress] follows the server's processing
     * of the file afterwards, when it reports any.
     */
    suspend fun upload(
        openStream: () -> InputStream,
        length: Long,
        contentType: String?,
        alt: String?,
        sensitiveContent: String?,
        server: ServerInfo,
        okHttpClient: (String) -> OkHttpClient,
        onProgress: (percentage: Float) -> Unit,
        httpAuth: suspend (String, String, ByteArray?) -> HTTPAuthorizationEvent?,
        extensionFor: (mimeType: String) -> String? = { null },
        onUploadProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)? = null,
    ): MediaUploadResult = client(okHttpClient).upload(openStream, length, contentType, alt, sensitiveContent, server, onProgress, httpAuth, extensionFor, onUploadProgress)

    fun String.displayUrl() = with(Nip96Client) { displayUrl() }

    internal fun fallbackExtensionForMimeType(mimeType: String): String? = Nip96Client.fallbackExtensionForMimeType(mimeType)

    fun convertToMediaResult(nip96: PartialEvent): MediaUploadResult = Nip96Client.convertToMediaResult(nip96)

    suspend fun delete(
        hash: String,
        contentType: String?,
        server: ServerInfo,
        okHttpClient: (String) -> OkHttpClient,
        httpAuth: (String, String, ByteArray?) -> HTTPAuthorizationEvent?,
        extensionFor: (mimeType: String) -> String? = { null },
    ): Boolean = client(okHttpClient).delete(hash, contentType, server, { url, method, body -> httpAuth(url, method, body) }, extensionFor)

    companion object {
        /** Polls in a row that may fail before the upload is given up. */
        const val MAX_FAILED_POLLS = Nip96Client.MAX_FAILED_POLLS

        /** Polls in all: 10 minutes at the default interval, for a long video the server transcodes. */
        const val MAX_PROCESSING_POLLS = Nip96Client.MAX_PROCESSING_POLLS
    }
}
