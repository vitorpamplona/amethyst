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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.commons.service.http

import com.vitorpamplona.amethyst.commons.util.JsBytes
import com.vitorpamplona.amethyst.commons.util.toByteArray
import com.vitorpamplona.amethyst.commons.util.toJsBytes
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.yield
import okio.IOException
import okio.buffer
import okio.use
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

/**
 * [HttpPort] for files going up from a page: a request with a body goes out as a `Blob` on the
 * browser's own `XMLHttpRequest`, which also says how much of it was sent. Ktor's engine takes a body
 * apart into a JavaScript array, an element per byte: the page freezes for seconds, and past 128 MB
 * there is no such array. The rest goes to [others].
 */
class BrowserUploadPort(
    private val others: HttpPort,
) : HttpPort {
    override suspend fun <T> execute(
        request: HttpRequest,
        read: suspend (HttpResponse) -> T,
    ): T {
        val body = request.body ?: return others.execute(request, read)
        val answer = send(request, body, blobOf(body))
        return read(
            HttpResponse(
                statusOf(answer),
                { headerOf(answer, it) },
                object : HttpResponseBody {
                    override suspend fun bytes(): ByteArray = bodyOf(answer).toByteArray()

                    override suspend fun readChunks(onChunk: (buffer: ByteArray, count: Int) -> Unit): Long {
                        val bytes = bytes()
                        if (bytes.isNotEmpty()) onChunk(bytes, bytes.size)
                        return bytes.size.toLong()
                    }
                },
            ),
        )
    }

    /** A piece at a time, so the page goes on drawing and no second array of the whole length is needed. */
    private suspend fun blobOf(body: HttpBody): Blob {
        val parts = newParts()
        body.open().buffer().use { source ->
            while (source.request(1)) {
                source.request(PIECE_BYTES)
                addPart(parts, source.readByteArray(minOf(PIECE_BYTES, source.buffer.size)).toJsBytes())
                yield()
            }
        }
        return joinParts(parts, body.contentType.orEmpty())
    }

    private suspend fun send(
        request: HttpRequest,
        body: HttpBody,
        blob: Blob,
    ): Xhr =
        suspendCancellableCoroutine { continuation ->
            val xhr = openRequest(request.method, request.url)
            request.headers.forEach { (name, value) ->
                // The browser sets the length itself, and the blob has its type.
                if (!name.equals("Content-Length", ignoreCase = true) && !name.equals("Content-Type", ignoreCase = true)) addHeader(xhr, name, value)
            }
            sendBlob(
                xhr,
                blob,
                onSent = { sent -> body.onProgress?.invoke(minOf(sent.toLong(), body.length), body.length) },
                onDone = { if (continuation.isActive) continuation.resume(xhr) },
                onFailed = {
                    if (continuation.isActive) {
                        continuation.resumeWithException(IOException("Could not send to ${request.url.substringAfter("://").substringBefore('/')}: offline, or the server does not allow web pages to use it"))
                    }
                },
            )
            continuation.invokeOnCancellation { abort(xhr) }
        }

    private companion object {
        const val PIECE_BYTES = 8L * 1024 * 1024
    }
}

private external interface Blob : JsAny

private external interface BlobParts : JsAny

private external interface Xhr : JsAny

private fun newParts(): BlobParts = js("[]")

// Each a blob already, which the browser may keep out of the page's memory.
private fun addPart(
    parts: BlobParts,
    bytes: JsBytes,
): Unit = js("{ parts.push(new Blob([bytes])); }")

private fun joinParts(
    parts: BlobParts,
    type: String,
): Blob = js("new Blob(parts, { type: type })")

private fun openRequest(
    method: String,
    url: String,
): Xhr =
    js(
        """(() => {
            const xhr = new XMLHttpRequest()
            xhr.open(method, url)
            xhr.responseType = 'arraybuffer'
            return xhr
        })()""",
    )

private fun addHeader(
    xhr: Xhr,
    name: String,
    value: String,
): Unit = js("{ xhr.setRequestHeader(name, value); }")

private fun sendBlob(
    xhr: Xhr,
    blob: Blob,
    onSent: (Double) -> Unit,
    onDone: () -> Unit,
    onFailed: () -> Unit,
): Unit =
    js(
        """{
            xhr.upload.onprogress = event => onSent(event.loaded)
            xhr.onload = () => onDone()
            xhr.onerror = () => onFailed()
            xhr.ontimeout = () => onFailed()
            xhr.send(blob)
        }""",
    )

private fun abort(xhr: Xhr): Unit = js("{ xhr.abort(); }")

private fun statusOf(xhr: Xhr): Int = js("xhr.status")

private fun headerOf(
    xhr: Xhr,
    name: String,
): String? = js("xhr.getResponseHeader(name)")

private fun bodyOf(xhr: Xhr): JsBytes = js("new Uint8Array(xhr.response || 0)")
