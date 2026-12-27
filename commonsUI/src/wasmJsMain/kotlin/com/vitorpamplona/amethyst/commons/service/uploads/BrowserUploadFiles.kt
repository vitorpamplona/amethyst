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

package com.vitorpamplona.amethyst.commons.service.uploads

import com.vitorpamplona.amethyst.commons.ui.actions.uploads.PickedFiles
import com.vitorpamplona.amethyst.commons.ui.platform.BrowserFile
import com.vitorpamplona.amethyst.commons.ui.platform.JsBytes
import com.vitorpamplona.amethyst.commons.ui.platform.toByteArray
import com.vitorpamplona.amethyst.commons.ui.platform.toJsBytes
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import kotlinx.coroutines.suspendCancellableCoroutine
import okio.IOException
import okio.Path
import kotlin.coroutines.resume
import kotlin.js.ExperimentalWasmJsInterop

/**
 * Reads picked videos, and those [BrowserVideoTranscoder] wrote, from the browser's own files: they
 * have no copy in the page's memory. Any other file is in there, as everywhere else in the app.
 */
object BrowserUploadFiles : UploadFiles() {
    /** A browser refuses an array of 1 GB. */
    private const val MAX_ARRAY_BYTES = 1_000_000_000L

    override val maxBytes = MAX_ARRAY_BYTES

    private const val CHUNK_BYTES = 8 * 1024 * 1024

    override suspend fun read(path: Path): ByteArray {
        val file = PickedFiles.fileAt(path) ?: return super.read(path)
        if (file.size > MAX_ARRAY_BYTES) throw IOException("${file.name} is too large for a browser to send")
        return readChunks(file, 0, file.size.toInt())
    }

    override suspend fun readRange(
        path: Path,
        offset: Long,
        length: Int,
    ): ByteArray {
        val file = PickedFiles.fileAt(path) ?: return super.readRange(path, offset, length)
        return readChunks(file, offset, minOf(length.toLong(), file.size.toLong() - offset).coerceAtLeast(0).toInt())
    }

    override suspend fun hashOf(bytes: ByteArray): HexKey =
        suspendCancellableCoroutine<JsBytes?> { continuation ->
            digest(bytes.toJsBytes()) { if (continuation.isActive) continuation.resume(it) }
        }?.toByteArray()?.toHexKey() ?: super.hashOf(bytes)

    override fun size(path: Path): Long? = PickedFiles.fileAt(path)?.size?.toLong() ?: super.size(path)

    override fun delete(path: Path) = PickedFiles.forget(path)

    /** A piece at a time, so only one array of the whole length is ever needed. */
    private suspend fun readChunks(
        file: BrowserFile,
        offset: Long,
        length: Int,
    ): ByteArray {
        val bytes = ByteArray(length)
        var done = 0
        while (done < length) {
            val count = minOf(CHUNK_BYTES, length - done)
            val start = (offset + done).toDouble()
            val piece =
                suspendCancellableCoroutine<JsBytes?> { continuation ->
                    readSlice(file, start, start + count) { if (continuation.isActive) continuation.resume(it) }
                }
            if (piece == null || piece.length != count) throw IOException("${file.name} can't be read any more")
            piece.toByteArray().copyInto(bytes, done)
            done += count
        }
        return bytes
    }
}

// Null outside https, where the browser keeps its cryptography to itself.
private fun digest(
    bytes: JsBytes,
    onDone: (JsBytes?) -> Unit,
): Unit =
    js(
        """{
            const subtle = globalThis.crypto && globalThis.crypto.subtle
            if (!subtle) onDone(null)
            else subtle.digest('SHA-256', bytes).then(hash => onDone(new Uint8Array(hash)), () => onDone(null))
        }""",
    )

private fun readSlice(
    file: BrowserFile,
    start: Double,
    end: Double,
    onDone: (JsBytes?) -> Unit,
): Unit = js("{ file.slice(start, end).arrayBuffer().then(buffer => onDone(new Uint8Array(buffer)), () => onDone(null)); }")
