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

package com.vitorpamplona.amethyst.commons.audio

import com.vitorpamplona.amethyst.commons.ui.platform.JsBytes
import com.vitorpamplona.amethyst.commons.ui.platform.toByteArray
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.amethyst.commons.util.platformTempDirectory
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Whether this browser can record the microphone: it needs HTTPS too. */
fun canRecordVoice(): Boolean = js("typeof globalThis.MediaRecorder === 'function' && !!(globalThis.navigator.mediaDevices && globalThis.navigator.mediaDevices.getUserMedia)")

/**
 * Records a voice message with the browser's `MediaRecorder`: AAC in an MP4 where it can, which
 * every phone plays, else Opus. The peak level is sampled for the waveform on Android's scale.
 */
class BrowserVoiceRecorder : VoiceRecorder {
    private var recording: JsRecording? = null
    private var sampling: Job? = null
    private val amplitudes = mutableListOf<Float>()

    override fun start(scope: CoroutineScope): Boolean = start(scope) {}

    // The microphone opens a moment later, and a refusal comes then too.
    override fun start(
        scope: CoroutineScope,
        onFailed: () -> Unit,
    ): Boolean {
        if (recording != null || !canRecordVoice()) return false
        val started =
            startRecording { reason ->
                Log.w(TAG) { "The recorder did not start: $reason" }
                onFailed()
            }
        recording = started
        amplitudes.clear()
        sampling =
            scope.launch {
                while (isActive) {
                    delay(SAMPLE_INTERVAL_MS)
                    val level = peakLevel(started)
                    if (level >= 0) amplitudes += (level * MAX_AMPLITUDE).toFloat()
                }
            }
        return true
    }

    /** Throws the recording away: a browser hands it over only later, to [finish]. */
    override fun stop(): RecordingResult? {
        sampling?.cancel()
        sampling = null
        recording?.let { endRecording(it) { _, _, _ -> } }
        recording = null
        return null
    }

    @OptIn(ExperimentalUuidApi::class)
    override suspend fun finish(): RecordingResult? {
        val current = recording ?: return null
        recording = null
        sampling?.cancel()
        sampling = null
        val levels = amplitudes.toList()
        val recorded =
            suspendCancellableCoroutine<Recorded?> { continuation ->
                endRecording(current) { bytes, type, seconds ->
                    val whole = bytes?.let { Recorded(it.toByteArray(), type, seconds.toInt()) }
                    if (continuation.isActive) continuation.resume(whole)
                }
            } ?: return null
        if (recorded.seconds < 1 || recorded.bytes.isEmpty()) return null

        val extension =
            when (recorded.type) {
                "audio/mp4" -> "m4a"
                "audio/ogg" -> "ogg"
                else -> "webm"
            }
        val folder = platformTempDirectory / "voice"
        platformFileSystem.createDirectories(folder)
        val file = folder / "${Uuid.random()}.$extension"
        platformFileSystem.write(file) { write(recorded.bytes) }
        return RecordingResult(file, recorded.type, levels.downsampledWaveform(), recorded.seconds)
    }

    private class Recorded(
        val bytes: ByteArray,
        val type: String,
        val seconds: Int,
    )

    private companion object {
        const val TAG = "BrowserVoiceRecorder"
        const val SAMPLE_INTERVAL_MS = 100L

        /** MediaRecorder's own scale on Android, so every platform draws the same bars. */
        const val MAX_AMPLITUDE = 32767.0
    }
}

private external interface JsRecording : JsAny

private fun startRecording(onFailed: (String) -> Unit): JsRecording =
    js(
        """(() => {
            const recording = { ended: false, stream: null, recorder: null, chunks: [], startedAt: 0, endedAt: 0, context: null, meter: null, samples: null }
            const types = ['audio/mp4;codecs=mp4a.40.2', 'audio/mp4', 'audio/webm;codecs=opus', 'audio/ogg;codecs=opus']
            globalThis.navigator.mediaDevices.getUserMedia({ audio: true }).then(stream => {
                // Stopped before the microphone opened.
                if (recording.ended) {
                    stream.getTracks().forEach(track => track.stop())
                    return
                }
                recording.stream = stream
                const type = types.find(type => MediaRecorder.isTypeSupported(type))
                const recorder = new MediaRecorder(stream, type ? { mimeType: type } : {})
                recorder.ondataavailable = event => { if (event.data.size) recording.chunks.push(event.data) }
                recorder.addEventListener('stop', () => { recording.endedAt = performance.now() })
                recorder.start()
                recording.recorder = recorder
                recording.startedAt = performance.now()
                try {
                    const context = new AudioContext()
                    const meter = context.createAnalyser()
                    // 170 ms at 48 kHz: more than the time between two looks, so no peak is missed.
                    meter.fftSize = 8192
                    context.createMediaStreamSource(stream).connect(meter)
                    recording.context = context
                    recording.meter = meter
                    recording.samples = new Float32Array(meter.fftSize)
                } catch (e) {
                    // Without a meter the message has no waveform, and still plays.
                }
            }).catch(error => {
                if (recording.stream) recording.stream.getTracks().forEach(track => track.stop())
                if (!recording.ended) onFailed(String(error))
            })
            return recording
        })()""",
    )

/** The loudest sample of the last moment, 0 to 1, or -1 while there is no meter. */
private fun peakLevel(recording: JsRecording): Double =
    js(
        """(() => {
            if (!recording.meter) return -1
            recording.meter.getFloatTimeDomainData(recording.samples)
            let peak = 0
            for (const sample of recording.samples) peak = Math.max(peak, Math.abs(sample))
            return Math.min(1, peak)
        })()""",
    )

private fun endRecording(
    recording: JsRecording,
    onDone: (bytes: JsBytes?, type: String, seconds: Double) -> Unit,
): Unit =
    js(
        """{
            recording.ended = true
            const recorder = recording.recorder
            const release = () => {
                if (recording.stream) recording.stream.getTracks().forEach(track => track.stop())
                if (recording.context) recording.context.close()
            }
            if (!recorder) {
                release()
                onDone(null, '', 0)
            } else {
                const deliver = () => {
                    const seconds = (recording.endedAt - recording.startedAt) / 1000
                    release()
                    // Without its codec: servers and other apps match the plain type.
                    const type = (recorder.mimeType || 'audio/webm').split(';')[0]
                    new Blob(recording.chunks).arrayBuffer().then(buffer => onDone(new Uint8Array(buffer), type, seconds), () => onDone(null, '', 0))
                }
                // The browser ended it itself when the microphone was unplugged.
                if (recorder.state === 'inactive') {
                    deliver()
                } else {
                    recorder.onstop = deliver
                    recorder.stop()
                }
            }
        }""",
    )
