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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vitorpamplona.amethyst.commons.service.uploads.video.VideoInfo
import com.vitorpamplona.amethyst.commons.service.uploads.video.VideoResolution
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.PickedFiles
import com.vitorpamplona.amethyst.commons.ui.platform.BrowserFile
import com.vitorpamplona.amethyst.commons.ui.platform.JsBytes
import com.vitorpamplona.amethyst.commons.ui.platform.toByteArray
import com.vitorpamplona.amethyst.commons.ui.platform.toJsBytes
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.Path
import kotlin.coroutines.resume
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

private const val TAG = "BrowserVideoTranscoder"

/**
 * [VideoTranscoder] on the browser's own codecs (WebCodecs). The work runs in
 * `amethyst-video-worker.js` (webApp's `workers/video-worker.js`), each call in a worker of its own:
 * the page has one thread, and ending the worker is what cancels a call. Frames come from a `<video>`
 * element, which plays more than WebCodecs decodes.
 *
 * Rewriting a file without its metadata, and cutting it, need no codec, so they work in every browser.
 */
class BrowserVideoTranscoder(
    private val tempDir: Path,
) : VideoTranscoder {
    // Asked at once and answered within milliseconds; the composer's controls follow the state.
    override var support by mutableStateOf(VideoCompressionSupport.Unsupported)
        private set

    override var encodesH265 by mutableStateOf(false)
        private set

    init {
        // 1080p, High 4.0 and Main 4.0: what a phone's video needs at the highest level.
        canEncode("avc1.640028") { if (it) support = VideoCompressionSupport.Supported }
        canEncode("hvc1.1.6.L120.B0") { encodesH265 = it }
    }

    /** One encode at a time: each wants the device's encoder and all its processors. */
    private val encoding = Mutex()

    private val probing = Mutex()
    private val probes = LinkedHashMap<String, ProbedVideo>()

    // The Studio asks for the size, the range and the length one after another: one reading answers all.
    override suspend fun probe(source: Path): ProbedVideo? =
        probing.withLock {
            val key = source.toString()
            probes[key]?.let { return@withLock it }
            val found = work(source, WorkerJob("probe")) ?: return@withLock null
            val info = if (found.width > 0) VideoInfo(VideoResolution(found.width, found.height), found.frameRate.toFloat()) else null
            ProbedVideo(info, found.durationMs.toLong(), found.hdr).also {
                probes[key] = it
                if (probes.size > KEPT_PROBES) probes.remove(probes.keys.first())
            }
        }

    override suspend fun compress(
        source: Path,
        target: VideoTarget,
        onProgress: (Double) -> Unit,
    ): TranscodedVideo? {
        val job =
            WorkerJob(
                op = "compress",
                width = target.width ?: 0,
                height = target.height ?: 0,
                bitrate = target.bitrate,
                codec = if (target.h265) "hevc" else "avc",
            )
        return encoding.withLock { write(source, job, onProgress) }
    }

    override suspend fun convertGif(
        source: Path,
        bitrate: Int,
        onProgress: (Double) -> Unit,
    ): TranscodedVideo? = encoding.withLock { write(source, WorkerJob("gif", bitrate = bitrate), onProgress) }

    override suspend fun strip(source: Path): TranscodedVideo? = write(source, WorkerJob("copy"))

    override suspend fun trim(
        source: Path,
        trim: VideoTrim,
    ): TranscodedVideo? = write(source, WorkerJob("copy", startMs = trim.startMs.toDouble(), endMs = trim.endMs.toDouble()))

    override suspend fun frames(
        source: Path,
        times: List<Long>,
        maxEdge: Int,
    ): List<ByteArray?> {
        val frames = arrayOfNulls<ByteArray>(times.size)
        val file = fileOf(source) ?: return frames.toList()
        suspendCancellableCoroutine<Unit> { continuation ->
            val reading =
                readFrames(
                    file = file,
                    times = times.joinToString(","),
                    maxEdge = maxEdge,
                    onFrame = { index, jpeg -> frames[index] = jpeg.toByteArray() },
                    onDone = { if (continuation.isActive) continuation.resume(Unit) },
                )
            continuation.invokeOnCancellation { stopReading(reading) }
        }
        return frames.toList()
    }

    /** The browser's file at [path], or one made of the app's own copy; null when there is neither. */
    private fun fileOf(path: Path): BrowserFile? =
        PickedFiles.fileAt(path) ?: try {
            newFile(platformFileSystem.read(path) { readByteArray() }.toJsBytes(), path.name)
        } catch (e: Exception) {
            Log.w(TAG, "Could not read $path", e)
            null
        }

    /** Runs [job] and keeps the file it wrote, which stays with the browser: [BrowserUploadFiles] reads it. */
    private suspend fun write(
        source: Path,
        job: WorkerJob,
        onProgress: (Double) -> Unit = {},
    ): TranscodedVideo? {
        val result = work(source, job, onProgress) ?: return null
        val written = result.file
        if (written == null) {
            Log.w(TAG) { "This browser can't ${job.op} $source" }
            return null
        }
        val path = tempDir / "video-${Random.nextLong().toULong().toString(16)}.${extensionOf(result.mimeType)}"
        PickedFiles.keep(path, written)
        return TranscodedVideo(path, result.mimeType, result.width, result.height)
    }

    /** The worker's answer to [job], or null when it failed or went quiet. Cancelling ends the worker. */
    private suspend fun work(
        source: Path,
        job: WorkerJob,
        onProgress: (Double) -> Unit = {},
    ): WorkerResult? {
        val file = fileOf(source) ?: return null
        var heardAt = TimeSource.Monotonic.markNow()
        val worker = startWorker() ?: return null
        try {
            return coroutineScope {
                val watchdog =
                    launch {
                        while (heardAt.elapsedNow() < STALL_LIMIT) delay(5.seconds)
                        Log.w(TAG) { "${job.op} of $source stopped answering" }
                        giveUp(worker)
                    }
                val (result, error) =
                    suspendCancellableCoroutine<Pair<WorkerResult?, String?>> { continuation ->
                        ask(
                            worker = worker,
                            op = job.op,
                            file = file,
                            startMs = job.startMs,
                            endMs = job.endMs,
                            width = job.width,
                            height = job.height,
                            bitrate = job.bitrate,
                            codec = job.codec,
                            onProgress = {
                                heardAt = TimeSource.Monotonic.markNow()
                                if (continuation.isActive) onProgress(it)
                            },
                            onDone = { result, error -> if (continuation.isActive) continuation.resume(result to error) },
                        )
                    }
                watchdog.cancel()
                if (error != null) Log.w(TAG) { "${job.op} of $source failed: $error" }
                result
            }
        } finally {
            endWorker(worker)
        }
    }

    private class WorkerJob(
        val op: String,
        val startMs: Double = 0.0,
        val endMs: Double = 0.0,
        val width: Int = 0,
        val height: Int = 0,
        val bitrate: Int = 0,
        val codec: String = "avc",
    )

    private companion object {
        const val KEPT_PROBES = 16

        /** As on the desktop: an encoder that says nothing for this long is stuck. */
        val STALL_LIMIT: Duration = 60.seconds

        fun extensionOf(mimeType: String): String =
            when (mimeType) {
                "video/quicktime" -> "mov"
                "video/x-matroska" -> "mkv"
                "audio/mp4" -> "m4a"
                "audio/mpeg" -> "mp3"
                else -> mimeType.substringAfter('/')
            }
    }
}

private external interface VideoWorker : JsAny

private external interface WorkerResult : JsAny {
    // Of "probe" alone.
    val frameRate: Double
    val durationMs: Double
    val hdr: Boolean

    // Of all.
    val width: Int
    val height: Int

    // Of the ones that write a file.
    val mimeType: String
    val file: BrowserFile?
}

private external interface FrameReading : JsAny

private fun canEncode(
    codec: String,
    onAnswer: (Boolean) -> Unit,
): Unit =
    js(
        """{
            if (typeof VideoEncoder === 'undefined' || typeof VideoDecoder === 'undefined' || typeof OffscreenCanvas === 'undefined') {
                onAnswer(false)
            } else {
                VideoEncoder.isConfigSupported({ codec: codec, width: 1920, height: 1080, bitrate: 4000000, framerate: 30 })
                    .then(answer => onAnswer(answer.supported === true), () => onAnswer(false))
            }
        }""",
    )

private fun startWorker(): VideoWorker? =
    js(
        """(() => {
            try {
                return new Worker('amethyst-video-worker.js')
            } catch (e) {
                return null
            }
        })()""",
    )

private fun endWorker(worker: VideoWorker): Unit = js("{ worker.terminate(); }")

/** Answers the worker's pending question as failed, for one that won't. */
private fun giveUp(worker: VideoWorker): Unit = js("{ worker.dispatchEvent(new Event('error')); }")

private fun ask(
    worker: VideoWorker,
    op: String,
    file: BrowserFile,
    startMs: Double,
    endMs: Double,
    width: Int,
    height: Int,
    bitrate: Int,
    codec: String,
    onProgress: (Double) -> Unit,
    onDone: (WorkerResult?, String?) -> Unit,
): Unit =
    js(
        """{
            worker.onerror = event => onDone(null, String(event.message || 'the worker failed'))
            worker.onmessage = event => {
                const data = event.data
                if (typeof data.progress === 'number') return onProgress(data.progress)
                if (typeof data.error === 'string') return onDone(null, data.error)
                const result = data.result
                result.file = result.blob ? new File([result.blob], '', { type: result.mimeType }) : null
                onDone(result, null)
            }
            worker.postMessage({
                id: 1, op: op, file: file, startMs: startMs, endMs: endMs,
                width: width, height: height, bitrate: bitrate, codec: codec
            })
        }""",
    )

private fun newFile(
    bytes: JsBytes,
    name: String,
): BrowserFile = js("new File([bytes], name)")

private fun stopReading(reading: FrameReading): Unit = js("{ reading.stop(); }")

/** Draws the video at each of [times] (milliseconds, joined by commas), one after another. */
private fun readFrames(
    file: BrowserFile,
    times: String,
    maxEdge: Int,
    onFrame: (Int, JsBytes) -> Unit,
    onDone: () -> Unit,
): FrameReading =
    js(
        """(() => {
            const wanted = times.split(',').map(Number)
            const url = URL.createObjectURL(file)
            const video = document.createElement('video')
            let index = -1
            let finished = false
            let timer = 0
            const finish = () => {
                if (finished) return
                finished = true
                clearTimeout(timer)
                video.removeAttribute('src')
                video.load()
                URL.revokeObjectURL(url)
                onDone()
            }
            const next = () => {
                if (finished) return
                clearTimeout(timer)
                index++
                if (index >= wanted.length) return finish()
                timer = setTimeout(finish, 15000)
                const last = Number.isFinite(video.duration) ? Math.max(0, video.duration - 0.05) : Infinity
                const at = Math.min(wanted[index] / 1000, last)
                if (Math.abs(video.currentTime - at) < 0.001 && video.readyState >= 2) return draw()
                video.currentTime = at
            }
            const draw = () => {
                if (finished) return
                const scale = Math.min(1, maxEdge / Math.max(video.videoWidth, video.videoHeight, 1))
                const canvas = document.createElement('canvas')
                canvas.width = Math.round(video.videoWidth * scale)
                canvas.height = Math.round(video.videoHeight * scale)
                if (!canvas.width || !canvas.height) return finish()
                canvas.getContext('2d').drawImage(video, 0, 0, canvas.width, canvas.height)
                const drawn = index
                canvas.toBlob(blob => {
                    if (!blob) return next()
                    blob.arrayBuffer().then(buffer => {
                        if (finished) return
                        onFrame(drawn, new Uint8Array(buffer))
                        next()
                    }, finish)
                }, 'image/jpeg', 0.8)
            }
            timer = setTimeout(finish, 15000)
            video.muted = true
            video.playsInline = true
            video.preload = 'auto'
            video.onerror = finish
            video.onloadeddata = next
            video.onseeked = draw
            video.src = url
            video.load()
            return { stop: finish }
        })()""",
    )
