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
@file:OptIn(ExperimentalWasmInterop::class, ExperimentalWasmJsInterop::class, UnsafeWasmMemoryApi::class)

package com.vitorpamplona.amethyst.web.playback

import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.js
import kotlin.wasm.ExperimentalWasmInterop
import kotlin.wasm.unsafe.UnsafeWasmMemoryApi
import kotlin.wasm.unsafe.WebAssembly
import kotlin.wasm.unsafe.wasmMemory
import kotlin.wasm.unsafe.withScopedMemoryAllocator

/** The page's `<video>` element, which plays audio files as well. Times are in seconds. */
internal external interface MediaElement : JsAny {
    var currentTime: Double
    val duration: Double
    val paused: Boolean
    val ended: Boolean
    var muted: Boolean
    var volume: Double

    /** How much is loaded: 1 the metadata, 2 the frame at the position, 3 and up enough to play on. */
    val readyState: Int
    val videoWidth: Int
    val videoHeight: Int

    fun pause()
}

/** The listeners put on an element by [listenToMedia]. */
internal external interface MediaListening : JsAny

/**
 * A new element, in the page and out of sight. It loads only the start of a file until it plays, so
 * a feed of paused videos doesn't download them all.
 */
internal fun newMediaElement(stage: JsAny): MediaElement =
    js(
        """(() => {
            const media = document.createElement('video')
            media.preload = 'metadata'
            media.playsInline = true
            media.disableRemotePlayback = true
            media.style.cssText = 'position:absolute;left:0;top:0;width:1px;height:1px;visibility:hidden;background:black'
            stage.appendChild(media)
            return media
        })()""",
    )

/**
 * The layer the elements live in, under the app's canvas: [WebVideoSurface] clears the canvas where
 * a picture belongs, and it shows through. `isolation` keeps it above the page's own background.
 */
internal fun mediaStage(): JsAny =
    js(
        """(() => {
            let stage = document.getElementById('media-stage')
            if (!stage) {
                stage = document.createElement('div')
                stage.id = 'media-stage'
                stage.setAttribute('aria-hidden', 'true')
                stage.style.cssText = 'position:fixed;inset:0;overflow:hidden;pointer-events:none;z-index:-1'
                document.body.style.isolation = 'isolate'
                document.body.appendChild(stage)
            }
            return stage
        })()""",
    )

/** Calls [onEvent] with the name of every event the player follows. */
internal fun listenToMedia(
    media: MediaElement,
    onEvent: (String) -> Unit,
): MediaListening =
    js(
        """(() => {
            const names = ['loadedmetadata', 'loadeddata', 'canplay', 'canplaythrough', 'durationchange', 'resize',
                'play', 'playing', 'pause', 'waiting', 'stalled', 'seeked', 'timeupdate', 'progress', 'ended', 'error',
                'volumechange', 'enterpictureinpicture', 'leavepictureinpicture']
            const listener = event => onEvent(event.type)
            for (const name of names) media.addEventListener(name, listener)
            return { names: names, listener: listener }
        })()""",
    )

/** Takes [media] out of the page and frees its decoder and network connection. */
internal fun disposeMedia(
    media: MediaElement,
    listening: MediaListening,
): Unit =
    js(
        """{
            for (const name of listening.names) media.removeEventListener(name, listening.listener)
            if (document.pictureInPictureElement === media) document.exitPictureInPicture().catch(() => {})
            media.pause()
            media.removeAttribute('src')
            media.load()
            media.remove()
        }""",
    )

/** Starts loading [source], from [position] on. */
internal fun loadMedia(
    media: MediaElement,
    source: String,
    position: Double,
): Unit =
    js(
        """{
            media.src = source
            if (position > 0) media.currentTime = position
        }""",
    )

/** Whether the next load asks the server's leave for the page to read the sound, not only play it. */
internal fun askToRead(
    media: MediaElement,
    asks: Boolean,
): Unit = js("{ media.crossOrigin = asks ? 'anonymous' : null; }")

/** Asks the element to play; [onRefused] gets the error's name when the browser does not let it. */
internal fun playMedia(
    media: MediaElement,
    onRefused: (String) -> Unit,
): Unit = js("{ Promise.resolve(media.play()).catch(error => onRefused(error.name)); }")

/** The speed, kept when another source is loaded. */
internal fun setMediaSpeed(
    media: MediaElement,
    speed: Double,
): Unit = js("{ media.defaultPlaybackRate = speed; media.playbackRate = speed; }")

/** The end of the buffered range around the position, in seconds; the position itself when there is none. */
internal fun bufferedEnd(media: MediaElement): Double =
    js(
        """(() => {
            const at = media.currentTime
            for (let i = 0; i < media.buffered.length; i++) {
                if (media.buffered.start(i) <= at + 0.1 && media.buffered.end(i) >= at) return media.buffered.end(i)
            }
            return at
        })()""",
    )

/** The last position that can be reached, which is the live edge of a live stream, or a negative number. */
internal fun seekableEnd(media: MediaElement): Double = js("media.seekable.length > 0 ? media.seekable.end(media.seekable.length - 1) : -1")

/** Whether the loaded video is known to have sound. Each engine tells in its own way, Chromium only once it has played some. */
internal fun hasSound(media: MediaElement): Boolean = js("!!(media.mozHasAudio || (media.audioTracks && media.audioTracks.length > 0) || media.webkitAudioDecodedByteCount > 0)")

/** The `MediaError` code, 0 when there is none. */
internal fun mediaErrorCode(media: MediaElement): Int = js("media.error ? media.error.code : 0")

internal fun mediaErrorMessage(media: MediaElement): String = js("media.error ? String(media.error.message || '') : ''")

/** Whether this browser may play files of [mimeType]. */
internal fun canPlayMediaType(mimeType: String): Boolean = js("document.createElement('video').canPlayType(mimeType) !== ''")

/** Puts the element where the canvas is cleared for it, in CSS pixels of the page; [fit] is its `object-fit`. */
internal fun showMedia(
    media: MediaElement,
    left: Double,
    top: Double,
    width: Double,
    height: Double,
    fit: String,
): Unit =
    js(
        """{
            const style = media.style
            style.left = left + 'px'
            style.top = top + 'px'
            style.width = width + 'px'
            style.height = height + 'px'
            style.objectFit = fit
            style.visibility = 'visible'
        }""",
    )

internal fun hideMedia(media: MediaElement): Unit = js("{ media.style.visibility = 'hidden'; }")

internal fun canUsePictureInPicture(): Boolean = js("document.pictureInPictureEnabled === true")

internal fun isInPictureInPicture(media: MediaElement): Boolean = js("document.pictureInPictureElement === media")

/** Floats the picture in the browser's own window. It refuses media without a picture, and calls no click led to. */
internal fun requestPictureInPicture(
    media: MediaElement,
    onDone: (String?) -> Unit,
): Unit = js("{ media.requestPictureInPicture().then(() => onDone(null), error => onDone(String(error))); }")

private external interface BlobParts : JsAny

private const val CHUNK_SIZE = 64 * 1024

/** An address that reads [bytes] as a file of [mimeType], until [revokeObjectUrl]. */
internal fun objectUrlOf(
    bytes: ByteArray,
    mimeType: String,
): String {
    val parts = newBlobParts()
    if (bytes.isNotEmpty()) {
        // JavaScript doesn't see Kotlin's arrays: the bytes cross in the module's memory, a chunk at a time.
        withScopedMemoryAllocator { allocator ->
            val buffer = allocator.allocate(minOf(CHUNK_SIZE, bytes.size))
            var offset = 0
            while (offset < bytes.size) {
                val count = minOf(CHUNK_SIZE, bytes.size - offset)
                for (i in 0 until count) (buffer + i).storeByte(bytes[offset + i])
                addPart(parts, wasmMemory, buffer.address.toDouble(), count)
                offset += count
            }
        }
    }
    return objectUrl(parts, mimeType)
}

private fun newBlobParts(): BlobParts = js("[]")

private fun addPart(
    parts: BlobParts,
    memory: WebAssembly.Memory,
    address: Double,
    count: Int,
): Unit = js("{ parts.push(new Uint8Array(memory.buffer, address, count).slice()); }")

private fun objectUrl(
    parts: BlobParts,
    mimeType: String,
): String = js("URL.createObjectURL(new Blob(parts, { type: mimeType }))")

internal fun revokeObjectUrl(url: String): Unit = js("{ URL.revokeObjectURL(url); }")

/** Saves what [objectUrl] reads as [fileName] to the browser's downloads, then frees it. */
internal fun saveAndRevoke(
    objectUrl: String,
    fileName: String,
): Unit =
    js(
        """{
            const link = document.createElement('a')
            link.href = objectUrl
            link.download = fileName
            link.style.display = 'none'
            document.body.appendChild(link)
            link.click()
            link.remove()
            setTimeout(() => URL.revokeObjectURL(objectUrl), 60000)
        }""",
    )
