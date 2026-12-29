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

package com.vitorpamplona.amethyst.commons.ui.actions.uploads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.ui.platform.JsBytes
import com.vitorpamplona.amethyst.commons.ui.platform.toByteArray
import com.vitorpamplona.amethyst.commons.ui.platform.toJsBytes
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okio.Path.Companion.toPath
import org.jetbrains.skia.Image
import kotlin.coroutines.resume
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

/** The first frame, as the browser's own video element decodes it; null for a format it can't play. */
@Composable
actual fun rememberVideoThumbnail(media: SelectedMedia): ImageBitmap? {
    val thumbnail by produceState<ImageBitmap?>(null, media) { value = firstFrame(media) }
    return thumbnail
}

private suspend fun firstFrame(media: SelectedMedia): ImageBitmap? =
    try {
        val path = media.uri.toString().toPath()
        // The file the user picked, which the browser reads from the disk: no copy of the video.
        val video: JsAny = PickedFiles.fileAt(path) ?: platformFileSystem.read(path) { readByteArray() }.toJsBytes()
        val jpeg =
            suspendCancellableCoroutine { continuation ->
                grabFirstFrame(video, media.mimeType.orEmpty()) { if (continuation.isActive) continuation.resume(it) }
            }
        jpeg?.let { Image.makeFromEncoded(it.toByteArray()).toComposeImageBitmap() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("VideoThumbnail", "Could not read a frame of the video", e)
        null
    }

// `finish` runs once, whichever of the frame, the error and the timeout comes first.
private fun grabFirstFrame(
    source: JsAny,
    mimeType: String,
    onDone: (JsBytes?) -> Unit,
): Unit =
    js(
        """{
            const url = URL.createObjectURL(new Blob([source], { type: mimeType }))
            const video = document.createElement('video')
            let finished = false
            const finish = result => {
                if (finished) return
                finished = true
                clearTimeout(timer)
                video.removeAttribute('src')
                URL.revokeObjectURL(url)
                onDone(result)
            }
            const timer = setTimeout(() => finish(null), 15000)
            video.muted = true
            video.playsInline = true
            video.preload = 'auto'
            video.onerror = () => finish(null)
            video.onloadeddata = () => {
                const scale = Math.min(1, 1280 / Math.max(video.videoWidth, video.videoHeight, 1))
                const canvas = document.createElement('canvas')
                canvas.width = Math.round(video.videoWidth * scale)
                canvas.height = Math.round(video.videoHeight * scale)
                if (!canvas.width || !canvas.height) return finish(null)
                canvas.getContext('2d').drawImage(video, 0, 0, canvas.width, canvas.height)
                canvas.toBlob(blob => {
                    if (!blob) return finish(null)
                    blob.arrayBuffer().then(buffer => finish(new Uint8Array(buffer)), () => finish(null))
                }, 'image/jpeg', 0.85)
            }
            video.src = url
            video.load()
        }""",
    )
