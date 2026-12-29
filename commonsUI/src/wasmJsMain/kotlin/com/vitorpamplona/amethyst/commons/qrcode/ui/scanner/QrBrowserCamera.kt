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

package com.vitorpamplona.amethyst.commons.qrcode.ui.scanner

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vitorpamplona.amethyst.commons.ui.platform.JsBytes
import com.vitorpamplona.amethyst.commons.ui.platform.toByteArray
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

/** A grayscale picture, one byte a pixel. */
internal class GrayFrame(
    val width: Int,
    val height: Int,
    val luma: ByteArray,
)

internal enum class CameraStatus {
    /** The browser is asking the user, or the camera is starting. */
    STARTING,
    RUNNING,

    /** The user, or the site's settings, said no. */
    BLOCKED,

    /** None on this device, another app holds it, or the page isn't served over HTTPS. */
    UNAVAILABLE,
}

/**
 * The camera for the QR scanner: the back one where there is a choice. Its picture is a `<video>`
 * under the app's canvas, which the scanner clears to show it, as videos in notes are shown.
 */
@Stable
internal class QrBrowserCamera {
    var status by mutableStateOf(CameraStatus.STARTING)
        private set

    /** Whether the picture is shown as a mirror: a camera that faces the user, as people expect of one. */
    var isMirrored by mutableStateOf(false)
        private set

    var hasTorch by mutableStateOf(false)
        private set

    var maxZoom by mutableFloatStateOf(1f)
        private set

    private var camera: JsCamera? = null

    fun start() {
        camera =
            openCamera(
                onStarted = { mirrored, torch, zoom ->
                    isMirrored = mirrored
                    hasTorch = torch
                    maxZoom = zoom.toFloat().coerceAtLeast(1f)
                    status = CameraStatus.RUNNING
                },
                onFailed = { reason ->
                    Log.w("QrBrowserCamera") { "The camera did not start: $reason" }
                    status = if (reason == "NotAllowedError" || reason == "SecurityError") CameraStatus.BLOCKED else CameraStatus.UNAVAILABLE
                },
            )
    }

    fun stop() {
        camera?.let { closeCamera(it) }
        camera = null
    }

    fun setTorch(on: Boolean) {
        if (hasTorch) camera?.let { applyTorch(it, on) }
    }

    fun setZoom(ratio: Float) {
        if (maxZoom > 1f) camera?.let { applyZoom(it, ratio.toDouble()) }
    }

    /** What the camera sees now, or null while it has no picture or the page is hidden. */
    fun frame(): GrayFrame? = camera?.let { grabFrame(it) }?.toGrayFrame()
}

/** The picture in [file] in gray, its longer edge at most [maxEdge], or null when the browser can't read it. */
internal suspend fun readGray(
    file: JsAny,
    maxEdge: Int,
): GrayFrame? =
    suspendCancellableCoroutine { continuation ->
        drawGray(file, maxEdge) { picture -> if (continuation.isActive) continuation.resume(picture?.toGrayFrame()) }
    }

/** A picture on the clipboard, else its text, else null: empty, or the user or the browser said no. */
internal suspend fun readClipboardForQr(): QrClip? =
    suspendCancellableCoroutine { continuation ->
        readClip { picture, text ->
            val clip =
                when {
                    picture != null -> QrClip.Picture(picture)
                    !text.isNullOrBlank() -> QrClip.Text(text)
                    else -> null
                }
            if (continuation.isActive) continuation.resume(clip)
        }
    }

internal sealed interface QrClip {
    class Text(
        val text: String,
    ) : QrClip

    class Picture(
        val file: JsAny,
    ) : QrClip
}

private external interface JsCamera : JsAny

private external interface JsGray : JsAny {
    val width: Int
    val height: Int
    val luma: JsBytes
}

private fun JsGray.toGrayFrame() = GrayFrame(width, height, luma.toByteArray())

// The answer can come after the scanner closed: then the camera is turned off again at once.
private fun openCamera(
    onStarted: (mirrored: Boolean, torch: Boolean, maxZoom: Double) -> Unit,
    onFailed: (String) -> Unit,
): JsCamera =
    js(
        """(() => {
            const camera = { closed: false, stream: null, track: null, video: null, canvas: null, minZoom: 1 }
            const devices = globalThis.navigator.mediaDevices
            if (!devices || !devices.getUserMedia) {
                onFailed('no camera access on this page')
                return camera
            }
            const wanted = { facingMode: { ideal: 'environment' }, width: { ideal: 1280 }, height: { ideal: 720 } }
            devices.getUserMedia({ video: wanted, audio: false }).then(stream => {
                if (camera.closed) {
                    stream.getTracks().forEach(track => track.stop())
                    return
                }
                const track = stream.getVideoTracks()[0]
                const settings = track.getSettings ? track.getSettings() : {}
                const abilities = track.getCapabilities ? track.getCapabilities() : {}
                // A computer's camera says nothing of where it faces: towards the user.
                const touch = globalThis.matchMedia && globalThis.matchMedia('(pointer: coarse)').matches
                const mirrored = settings.facingMode ? settings.facingMode === 'user' : !touch
                const video = document.createElement('video')
                video.muted = true
                video.playsInline = true
                video.setAttribute('playsinline', '')
                video.style.cssText = 'position:fixed;inset:0;width:100%;height:100%;object-fit:cover;pointer-events:none;z-index:-1;background:black'
                if (mirrored) video.style.transform = 'scaleX(-1)'
                video.srcObject = stream
                // Keeps what is under the canvas above the page's own background.
                document.body.style.isolation = 'isolate'
                document.body.appendChild(video)
                camera.stream = stream
                camera.track = track
                camera.video = video
                // Unplugged, or taken back in the browser's settings while the scanner is open.
                track.addEventListener('ended', () => { if (!camera.closed) onFailed('ended') })
                let zoom = 1
                if (abilities.zoom && abilities.zoom.min > 0) {
                    camera.minZoom = abilities.zoom.min
                    zoom = Math.min(8, abilities.zoom.max / abilities.zoom.min)
                }
                video.play().then(
                    () => { if (!camera.closed) onStarted(mirrored, !!abilities.torch, zoom) },
                    error => { if (!camera.closed) onFailed(String(error.name)) }
                )
            }, error => { if (!camera.closed) onFailed(String(error.name)) })
            return camera
        })()""",
    )

private fun closeCamera(camera: JsCamera): Unit =
    js(
        """{
            camera.closed = true
            if (camera.stream) camera.stream.getTracks().forEach(track => track.stop())
            if (camera.video) {
                camera.video.srcObject = null
                camera.video.remove()
            }
        }""",
    )

private fun applyTorch(
    camera: JsCamera,
    on: Boolean,
): Unit = js("{ camera.track.applyConstraints({ advanced: [{ torch: on }] }).catch(() => {}); }")

private fun applyZoom(
    camera: JsCamera,
    ratio: Double,
): Unit = js("{ camera.track.applyConstraints({ advanced: [{ zoom: camera.minZoom * ratio }] }).catch(() => {}); }")

private const val TO_GRAY = """
    const pixels = context.getImageData(0, 0, width, height).data
    const luma = new Uint8Array(width * height)
    for (let i = 0, p = 0; i < luma.length; i++, p += 4) luma[i] = (pixels[p] * 306 + pixels[p + 1] * 601 + pixels[p + 2] * 117) >> 10
    const gray = { width: width, height: height, luma: luma }
"""

private fun grabFrame(camera: JsCamera): JsGray? =
    js(
        """(() => {
            const video = camera.video
            if (!video || document.hidden || video.readyState < 2 || !video.videoWidth) return null
            const scale = Math.min(1, 1280 / Math.max(video.videoWidth, video.videoHeight))
            const width = Math.round(video.videoWidth * scale)
            const height = Math.round(video.videoHeight * scale)
            if (!camera.canvas) camera.canvas = document.createElement('canvas')
            if (camera.canvas.width !== width) camera.canvas.width = width
            if (camera.canvas.height !== height) camera.canvas.height = height
            const context = camera.canvas.getContext('2d', { willReadFrequently: true })
            context.drawImage(video, 0, 0, width, height)
            """ + TO_GRAY + """
            return gray
        })()""",
    )

// On white: a code saved as a PNG often has nothing behind its dark modules.
private fun drawGray(
    file: JsAny,
    maxEdge: Int,
    onDone: (JsGray?) -> Unit,
): Unit =
    js(
        """{
            globalThis.createImageBitmap(file).then(bitmap => {
                const scale = Math.min(1, maxEdge / Math.max(bitmap.width, bitmap.height))
                const width = Math.max(1, Math.round(bitmap.width * scale))
                const height = Math.max(1, Math.round(bitmap.height * scale))
                const canvas = document.createElement('canvas')
                canvas.width = width
                canvas.height = height
                const context = canvas.getContext('2d', { willReadFrequently: true })
                context.fillStyle = 'white'
                context.fillRect(0, 0, width, height)
                context.imageSmoothingQuality = 'high'
                context.drawImage(bitmap, 0, 0, width, height)
                bitmap.close()
                """ + TO_GRAY + """
                return gray
            }).then(gray => onDone(gray), () => onDone(null))
        }""",
    )

private fun readClip(onDone: (picture: JsAny?, text: String?) -> Unit): Unit =
    js(
        """{
            const clipboard = globalThis.navigator.clipboard
            const readText = () => clipboard && clipboard.readText
                ? clipboard.readText().then(text => onDone(null, text), () => onDone(null, null))
                : onDone(null, null)
            if (clipboard && clipboard.read) {
                clipboard.read().then(async items => {
                    for (const item of items) {
                        const type = item.types.find(type => type.startsWith('image/'))
                        if (type) return onDone(await item.getType(type), null)
                    }
                    for (const item of items) {
                        if (item.types.includes('text/plain')) return onDone(null, await (await item.getType('text/plain')).text())
                    }
                    onDone(null, null)
                }).catch(readText)
            } else {
                readText()
            }
        }""",
    )
