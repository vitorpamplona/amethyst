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

package com.vitorpamplona.amethyst.commons.audio

import com.vitorpamplona.amethyst.commons.ui.platform.JsBytes
import com.vitorpamplona.amethyst.commons.ui.platform.toByteArray
import com.vitorpamplona.amethyst.commons.ui.platform.toJsBytes
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import okio.Path
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlin.wasm.ExperimentalWasmInterop
import kotlin.wasm.unsafe.UnsafeWasmMemoryApi
import kotlin.wasm.unsafe.WebAssembly
import kotlin.wasm.unsafe.wasmMemory
import kotlin.wasm.unsafe.withScopedMemoryAllocator

/** Whether this browser can read a recording and write it again. */
fun canDisguiseVoice(): Boolean = js("typeof globalThis.OfflineAudioContext === 'function' && (typeof globalThis.AudioEncoder === 'function' || typeof globalThis.MediaRecorder === 'function')")

/**
 * Re-voices a recording in the browser, as Android's `VoiceAnonymizer`: Web Audio decodes it, the shared
 * [PitchShifter] changes the voice, and WebCodecs encodes it, as AAC where the browser can, else as Opus,
 * in an MP4 ([audioMp4]). A browser without WebCodecs for sound records the new voice with
 * `MediaRecorder`, silently, which takes as long as the message lasts.
 *
 * Everything runs on the page's one thread, so the work stops every few milliseconds for the screen.
 */
object BrowserVoiceDisguise {
    private const val TAG = "BrowserVoiceDisguise"

    /** Every browser encodes both formats at this rate, and Opus has no other. */
    private const val SAMPLE_RATE = 48_000

    private val LONGEST_TURN = 8.milliseconds

    /** Writes the re-voiced copy of [input] beside it. On a failure there is no file, never the original's sound. */
    suspend fun disguise(
        input: Path,
        preset: VoicePreset,
    ): Result<AnonymizedResult> {
        if (preset == VoicePreset.NONE) return Result.failure(IllegalArgumentException("Cannot anonymize with NONE preset"))
        return try {
            val pcm = decode(platformFileSystem.read(input) { readByteArray() })
            check(pcm.isNotEmpty()) { "The recording has no sound" }
            val shifted = shift(pcm, preset.frequencyRatio())
            val waveform = waveformOfPcm(shifted, SAMPLE_RATE)

            val sound = shifted.toJsFloats()
            val encoded = encodeWithCodec(sound, shifted.size) ?: recordAgain(sound)
            val name = input.name.substringBeforeLast('.')
            val file = input.parent!! / "${name}_${preset.name.lowercase()}.${encoded.extension}"
            platformFileSystem.write(file) { write(encoded.bytes) }
            Result.success(AnonymizedResult(file, waveform, shifted.size / SAMPLE_RATE, encoded.mimeType))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to anonymize audio", e)
            Result.failure(e)
        }
    }

    private suspend fun shift(
        pcm: FloatArray,
        ratio: Double,
    ): FloatArray {
        var turn = TimeSource.Monotonic.markNow()
        return PitchShifter().shiftPausing(pcm, ratio) {
            if (turn.elapsedNow() > LONGEST_TURN) {
                // A timer, not yield(): the browser draws only between its own tasks.
                delay(1)
                turn = TimeSource.Monotonic.markNow()
            }
        }
    }

    private suspend fun decode(file: ByteArray): FloatArray {
        val bytes = file.toJsBytes()
        return await<JsFloats> { done, failed -> decodeToMono(bytes, SAMPLE_RATE, done, failed) }.toFloatArray()
    }

    private class Encoded(
        val bytes: ByteArray,
        val mimeType: String,
    ) {
        val extension: String
            get() =
                when (mimeType) {
                    "audio/mp4" -> "m4a"
                    "audio/ogg" -> "ogg"
                    else -> "webm"
                }
    }

    /** Null where the browser has no encoder for sound, or it failed. */
    private suspend fun encodeWithCodec(
        sound: JsFloats,
        samples: Int,
    ): Encoded? =
        try {
            val packets = await<JsPackets> { done, failed -> encodePackets(sound, SAMPLE_RATE, done, failed) }
            val config = packets.config?.toByteArray()
            val codec =
                if (packets.isAac) {
                    Mp4AudioCodec.Aac(checkNotNull(config) { "The encoder gave no AAC config" })
                } else {
                    // The config is an Ogg "OpusHead", when the encoder gives one: the run-up is in bytes 10 and 11.
                    val preSkip = if (config != null && config.size >= 12) (config[10].toInt() and 0xFF) or ((config[11].toInt() and 0xFF) shl 8) else null
                    Mp4AudioCodec.Opus(preSkip ?: 312, packets.samplesPerPacket)
                }
            val all = packets.bytes.toByteArray()
            var from = 0
            val each = List(packets.count) { i -> all.copyOfRange(from, from + packetSize(packets, i)).also { from += it.size } }
            check(each.isNotEmpty()) { "The encoder gave no sound" }
            Encoded(audioMp4(codec, SAMPLE_RATE, samples.toLong(), each), "audio/mp4")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "No WebCodecs encoder for sound, recording it instead", e)
            null
        }

    private suspend fun recordAgain(sound: JsFloats): Encoded =
        suspendCancellableCoroutine { continuation ->
            val recording =
                recordSound(
                    sound,
                    SAMPLE_RATE,
                    onDone = { bytes, type -> if (continuation.isActive) continuation.resume(Encoded(bytes.toByteArray(), type)) },
                    onFailed = { if (continuation.isActive) continuation.resumeWithException(IllegalStateException(it)) },
                )
            continuation.invokeOnCancellation { stopRecordingSound(recording) }
        }

    private suspend fun <T : JsAny> await(start: (done: (T) -> Unit, failed: (String) -> Unit) -> Unit): T =
        suspendCancellableCoroutine { continuation ->
            start(
                { if (continuation.isActive) continuation.resume(it) },
                { if (continuation.isActive) continuation.resumeWithException(IllegalStateException(it)) },
            )
        }
}

// Samples between Kotlin and JavaScript, through the module's memory as BrowserBytes.kt does for bytes.

/** A JavaScript `Float32Array`. */
private external interface JsFloats : JsAny {
    val length: Int
}

private const val FLOATS_CHUNK = 16 * 1024

private fun FloatArray.toJsFloats(): JsFloats {
    val source = this
    val result = newJsFloats(source.size)
    withScopedMemoryAllocator { allocator ->
        val buffer = allocator.allocate(FLOATS_CHUNK * 4)
        var offset = 0
        while (offset < source.size) {
            val count = minOf(FLOATS_CHUNK, source.size - offset)
            for (i in 0 until count) (buffer + i * 4).storeInt(source[offset + i].toRawBits())
            floatsFromMemory(wasmMemory, buffer.address.toDouble(), count, result, offset)
            offset += count
        }
    }
    return result
}

private fun JsFloats.toFloatArray(): FloatArray {
    val source = this
    val result = FloatArray(source.length)
    withScopedMemoryAllocator { allocator ->
        val buffer = allocator.allocate(FLOATS_CHUNK * 4)
        var offset = 0
        while (offset < result.size) {
            val count = minOf(FLOATS_CHUNK, result.size - offset)
            floatsToMemory(wasmMemory, buffer.address.toDouble(), count, source, offset)
            for (i in 0 until count) result[offset + i] = Float.fromBits((buffer + i * 4).loadInt())
            offset += count
        }
    }
    return result
}

private fun newJsFloats(size: Int): JsFloats = js("new Float32Array(size)")

private fun floatsFromMemory(
    memory: WebAssembly.Memory,
    address: Double,
    count: Int,
    target: JsFloats,
    offset: Int,
): Unit = js("{ target.set(new Float32Array(memory.buffer, address, count), offset); }")

private fun floatsToMemory(
    memory: WebAssembly.Memory,
    address: Double,
    count: Int,
    source: JsFloats,
    offset: Int,
): Unit = js("{ new Float32Array(memory.buffer, address, count).set(source.subarray(offset, offset + count)); }")

/** An offline context decodes at its own rate and never touches the speaker. */
private fun decodeToMono(
    bytes: JsBytes,
    sampleRate: Int,
    onDone: (JsFloats) -> Unit,
    onFailed: (String) -> Unit,
): Unit =
    js(
        """{
            const context = new OfflineAudioContext(1, 1, sampleRate)
            context.decodeAudioData(bytes.buffer).then(sound => {
                const mono = new Float32Array(sound.length)
                for (let c = 0; c < sound.numberOfChannels; c++) {
                    const channel = sound.getChannelData(c)
                    for (let i = 0; i < mono.length; i++) mono[i] += channel[i] / sound.numberOfChannels
                }
                onDone(mono)
            }).catch(error => onFailed(String(error)))
        }""",
    )

private external interface JsPackets : JsAny {
    val isAac: Boolean
    val samplesPerPacket: Int
    val count: Int
    val bytes: JsBytes
    val config: JsBytes?
}

private fun packetSize(
    packets: JsPackets,
    index: Int,
): Int = js("packets.sizes[index]")

/** At Android's 128 kbps for AAC; Opus needs half of that for a voice. */
private fun encodePackets(
    sound: JsFloats,
    sampleRate: Int,
    onDone: (JsPackets) -> Unit,
    onFailed: (String) -> Unit,
): Unit =
    js(
        """{
            const encode = async () => {
                if (typeof globalThis.AudioEncoder !== 'function') throw new Error('No AudioEncoder')
                const base = { sampleRate: sampleRate, numberOfChannels: 1 }
                const choices = [{ codec: 'mp4a.40.2', bitrate: 128000, ...base }, { codec: 'opus', bitrate: 64000, ...base }]
                let config = null
                for (const choice of choices) {
                    const answer = await AudioEncoder.isConfigSupported(choice).catch(() => null)
                    if (answer && answer.supported) { config = choice; break }
                }
                if (!config) throw new Error('No encoder for AAC or Opus')
                const isAac = config.codec !== 'opus'
                const packets = []
                let description = null
                let duration = 0
                let failure = null
                const encoder = new AudioEncoder({
                    output: (chunk, metadata) => {
                        const packet = new Uint8Array(chunk.byteLength)
                        chunk.copyTo(packet)
                        packets.push(packet)
                        if (!duration && chunk.duration) duration = chunk.duration
                        const about = metadata && metadata.decoderConfig && metadata.decoderConfig.description
                        if (about && !description) {
                            description = about instanceof ArrayBuffer ? new Uint8Array(about.slice(0))
                                : new Uint8Array(about.buffer, about.byteOffset, about.byteLength).slice()
                        }
                    },
                    error: error => { failure = error },
                })
                try {
                    encoder.configure(config)
                    const step = sampleRate / 10
                    for (let from = 0; from < sound.length && !failure; from += step) {
                        const part = sound.slice(from, from + step)
                        const data = new AudioData({ format: 'f32-planar', sampleRate: sampleRate, numberOfFrames: part.length,
                            numberOfChannels: 1, timestamp: Math.round(from * 1000000 / sampleRate), data: part })
                        encoder.encode(data)
                        data.close()
                        while (encoder.encodeQueueSize > 20 && !failure) await new Promise(resolve => setTimeout(resolve, 5))
                    }
                    if (!failure) await encoder.flush()
                    if (failure) throw failure
                } finally {
                    if (encoder.state !== 'closed') encoder.close()
                }
                const bytes = new Uint8Array(await new Blob(packets).arrayBuffer())
                onDone({ isAac: isAac, samplesPerPacket: Math.round(duration * sampleRate / 1000000) || 960, count: packets.length,
                    sizes: packets.map(packet => packet.length), bytes: bytes, config: description })
            }
            encode().catch(error => onFailed(String(error)))
        }""",
    )

private external interface JsSoundRecording : JsAny

/** Plays [sound] into a recorder and nowhere else. In real time: a browser's recorder knows no other. */
private fun recordSound(
    sound: JsFloats,
    sampleRate: Int,
    onDone: (JsBytes, String) -> Unit,
    onFailed: (String) -> Unit,
): JsSoundRecording =
    js(
        """(() => {
            const recording = { stopped: false, context: null, recorder: null }
            const run = async () => {
                const context = recording.context = new AudioContext()
                await context.resume()
                const buffer = context.createBuffer(1, sound.length, sampleRate)
                buffer.copyToChannel(sound, 0)
                const source = context.createBufferSource()
                source.buffer = buffer
                const output = context.createMediaStreamDestination()
                source.connect(output)
                const types = ['audio/mp4;codecs=mp4a.40.2', 'audio/mp4', 'audio/webm;codecs=opus', 'audio/ogg;codecs=opus']
                const type = types.find(type => MediaRecorder.isTypeSupported(type))
                const recorder = recording.recorder = new MediaRecorder(output.stream, type ? { mimeType: type } : {})
                const chunks = []
                recorder.ondataavailable = event => { if (event.data.size) chunks.push(event.data) }
                const ended = new Promise((resolve, reject) => {
                    recorder.onstop = resolve
                    recorder.onerror = event => reject(event.error || new Error('The recorder failed'))
                })
                // The last of the sound is still on its way to the recorder.
                source.onended = () => setTimeout(() => { if (recorder.state !== 'inactive') recorder.stop() }, 250)
                if (recording.stopped) return
                recorder.start()
                // A moment later: a recorder drops what comes while it starts.
                source.start(context.currentTime + 0.2)
                await ended
                if (recording.stopped) return
                const bytes = new Uint8Array(await new Blob(chunks).arrayBuffer())
                if (!bytes.length) throw new Error('The recorder gave no sound')
                onDone(bytes, (recorder.mimeType || 'audio/webm').split(';')[0])
            }
            run().catch(error => onFailed(String(error))).finally(() => { if (recording.context) recording.context.close().catch(() => {}) })
            return recording
        })()""",
    )

private fun stopRecordingSound(recording: JsSoundRecording): Unit =
    js(
        """{
            recording.stopped = true
            if (recording.recorder && recording.recorder.state !== 'inactive') recording.recorder.stop()
            else if (recording.context) recording.context.close().catch(() => {})
        }""",
    )
