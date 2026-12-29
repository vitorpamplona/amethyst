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
package com.vitorpamplona.amethyst.commons.service.upload.blossom.bud10

import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.service.http.answersButHidesFromPages
import io.ktor.client.HttpClient
import io.ktor.client.request.head
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException

/**
 * The `HEAD` a [BlossomUriResolver] asks servers with, on the Ktor client of the blob's role. The
 * counterpart of the one in the JVM's `BlossomServerResolver`.
 *
 * A header may be missing from a good answer here: a browser leaves out the size of a compressed one.
 * The blob is still there, so it counts as found.
 */
fun ktorBlobHead(http: IRoleBasedHttpClientBuilder): suspend (url: String, clientMimeType: String?) -> BlobAnswer =
    { url, clientMimeType ->
        try {
            val response = http.blossomClientFor(url, clientMimeType).head(url)
            if (response.status.isSuccess()) {
                BlobAnswer.Found(
                    mimeType =
                        response.headers[HttpHeaders.ContentType]
                            ?.substringBefore(';')
                            ?.trim()
                            ?.ifEmpty { null },
                    size = response.headers[HttpHeaders.ContentLength]?.toLongOrNull(),
                )
            } else {
                BlobAnswer.Missing(lasting = response.status.value == 404 || response.status.value == 410)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A failed fetch looks the same for a dead server and for one that doesn't let pages read it.
            if (answersButHidesFromPages(url)) BlobAnswer.Unreadable else BlobAnswer.Missing(lasting = false)
        }
    }

private fun IRoleBasedHttpClientBuilder.blossomClientFor(
    url: String,
    mimeType: String?,
): HttpClient =
    when {
        mimeType == null -> ktorClientForPreview(url)
        mimeType.startsWith("audio/") || mimeType.startsWith("video/") -> ktorClientForVideo(url)
        mimeType.startsWith("image/") -> ktorClientForImage(url)
        else -> ktorClientForPreview(url)
    }
