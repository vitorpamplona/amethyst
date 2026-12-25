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

import com.vitorpamplona.amethyst.commons.service.upload.ReopenableStreamBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.coroutines.executeAsync
import java.io.InputStream

/**
 * [Nip96HttpTransport] over OkHttp. The file is a stream opener, called once per attempt: OkHttp
 * writes the body again when it retries, so it must return a new stream each time.
 */
class OkHttpNip96Transport(
    private val okHttpClient: (String) -> OkHttpClient,
) : Nip96HttpTransport<() -> InputStream> {
    override suspend fun get(
        url: String,
        accept: String?,
    ): Nip96HttpResponse {
        val request =
            Request
                .Builder()
                .url(url)
                .also { builder -> accept?.let { builder.header("Accept", it) } }
                .build()
        return execute(url, request)
    }

    override suspend fun postMultipart(
        url: String,
        authorization: String?,
        fields: List<Pair<String, String>>,
        fileName: String,
        contentType: String?,
        length: Long,
        body: () -> InputStream,
        onUploadProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)?,
    ): Nip96HttpResponse {
        val multipart =
            MultipartBody
                .Builder()
                .setType(MultipartBody.FORM)
                .also { builder -> fields.forEach { (name, value) -> builder.addFormDataPart(name, value) } }
                .addFormDataPart("file", fileName, ReopenableStreamBody(contentType?.toMediaType(), length, onUploadProgress, body))
                .build()

        val request =
            Request
                .Builder()
                .url(url)
                .also { builder -> authorization?.let { builder.addHeader("Authorization", it) } }
                .post(multipart)
                .build()
        return execute(url, request)
    }

    override suspend fun delete(
        url: String,
        authorization: String?,
    ): Nip96HttpResponse {
        val request =
            Request
                .Builder()
                .url(url)
                .also { builder -> authorization?.let { builder.addHeader("Authorization", it) } }
                .delete()
                .build()
        return execute(url, request)
    }

    private suspend fun execute(
        url: String,
        request: Request,
    ): Nip96HttpResponse =
        okHttpClient(url).newCall(request).executeAsync().use { response: Response ->
            withContext(Dispatchers.IO) { Nip96HttpResponse(response.code, response.body.string()) }
        }
}
