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
package com.vitorpamplona.amethyst.commons.service.upload

import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.amethyst.commons.service.http.OkHttpPort
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUploadResult
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import okio.source
import java.io.File
import java.io.InputStream

/**
 * A [BlossomClient] on one configured [OkHttpClient] (desktop's per-URL role client, the CLI's
 * local-only guarded one). There is no default: a fresh OkHttpClient would skip the app's Tor
 * routing and the CLI's AMY_LOCAL_ONLY guard.
 */
fun BlossomClient(okHttpClient: OkHttpClient): BlossomClient = BlossomClient(OkHttpPort { okHttpClient })

/** [file], streamed from its start on every attempt. */
fun HttpBody.Companion.file(
    file: File,
    contentType: String?,
    onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)? = null,
) = HttpBody(contentType, file.length(), onProgress) { file.source() }

/** The stream [open] gives, [length] bytes long; [open] is called again on every attempt. */
fun HttpBody.Companion.stream(
    contentType: String?,
    length: Long,
    onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)? = null,
    open: () -> InputStream,
) = HttpBody(contentType, length, onProgress) { open().source() }

/** BUD-02 `PUT /upload` of [file]; [onProgress] follows the bytes sent, restarting on a retry. */
suspend fun BlossomClient.upload(
    file: File,
    contentType: String,
    serverBaseUrl: String,
    authHeader: String?,
    onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)? = null,
): BlossomUploadResult = upload(file.toOkioPath(), contentType, serverBaseUrl, authHeader, onProgress)

/**
 * Upload [file], naming its [sha256] up front as `X-SHA-256` and `Content-Digest`.
 * cdn.zapstore.dev refuses an upload without `Content-Digest`.
 */
suspend fun BlossomClient.upload(
    file: File,
    contentType: String,
    serverBaseUrl: String,
    authHeader: String?,
    sha256: String,
): BlossomUploadResult = upload(HttpBody.file(file, contentType), serverBaseUrl, authHeader, sha256 = sha256, contentDigest = true)

/** BUD-05 `PUT /media` of [file]: the server may optimize it. */
suspend fun BlossomClient.media(
    file: File,
    contentType: String,
    serverBaseUrl: String,
    authHeader: String?,
): BlossomUploadResult = media(HttpBody.file(file, contentType), serverBaseUrl, authHeader)
