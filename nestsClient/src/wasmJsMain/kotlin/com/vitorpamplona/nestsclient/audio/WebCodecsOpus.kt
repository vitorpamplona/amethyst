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

package com.vitorpamplona.nestsclient.audio

import com.vitorpamplona.nestsclient.JsBytes
import com.vitorpamplona.nestsclient.JsSamples
import com.vitorpamplona.nestsclient.toByteArray
import com.vitorpamplona.nestsclient.toJsBytes
import com.vitorpamplona.nestsclient.toJsSamples
import com.vitorpamplona.nestsclient.toShortArray
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.js

// Opus through WebCodecs, the browser's own codec. It answers later, not from the call, so each call
// hands over its input and takes what earlier ones produced: one frame (20 ms) behind.

/** Opus decoder on WebCodecs' `AudioDecoder`, the web's counterpart of MediaCodecOpusDecoder. */
class WebCodecsOpusDecoder(
    private val channelCount: Int = AudioFormat.DEFAULT_CHANNELS,
    private val sampleRate: Int = AudioFormat.SAMPLE_RATE_HZ,
) : OpusDecoder {
    init {
        require(channelCount in 1..2) { "WebCodecsOpusDecoder supports mono (1) or stereo (2) only, got $channelCount" }
        require(sampleRate > 0) { "WebCodecsOpusDecoder sampleRate must be positive, got $sampleRate" }
    }

    // Always 48 kHz: Opus decodes at any of its rates whatever the publisher recorded at.
    private var decoder: JsCodec? = null
    private var released = false

    /** Queues [opusPacket] and returns what the packets before it decoded to, interleaved: often one frame, none for the first. */
    override fun decode(opusPacket: ByteArray): ShortArray {
        if (released || opusPacket.isEmpty()) return EMPTY
        val codec = decoder ?: createDecoder(channelCount).also { decoder = it }
        val error = codecError(codec)
        if (error != null) {
            // A decoder that failed is closed for good; the next packet gets a new one.
            closeCodec(codec)
            decoder = null
            throw AudioException(AudioException.Kind.DecoderError, "Opus decode failed: $error")
        }
        queuePacket(codec, opusPacket.toJsBytes())
        val pcm = takeSamples(codec)?.toShortArray() ?: return EMPTY
        return resampleLinear(pcm, channelCount, AudioFormat.SAMPLE_RATE_HZ, sampleRate)
    }

    override fun release() {
        released = true
        decoder?.let(::closeCodec)
        decoder = null
    }

    private companion object {
        val EMPTY = ShortArray(0)
    }
}

/** Opus encoder on WebCodecs' `AudioEncoder`, the web's counterpart of MediaCodecOpusEncoder (~32 kbit/s, 20 ms packets). */
class WebCodecsOpusEncoder(
    private val channelCount: Int = AudioFormat.DEFAULT_CHANNELS,
    private val targetBitrate: Int = DEFAULT_BITRATE_BPS,
) : OpusEncoder {
    init {
        require(channelCount in 1..2) { "WebCodecsOpusEncoder supports mono (1) or stereo (2) only, got $channelCount" }
    }

    private var encoder: JsCodec? = null
    private var released = false

    /** Queues one frame and returns the packet of an earlier one; empty while there is none yet. */
    override fun encode(pcm: ShortArray): ByteArray {
        if (released || pcm.isEmpty()) return EMPTY
        val codec = encoder ?: createEncoder(channelCount, targetBitrate).also { encoder = it }
        val error = codecError(codec)
        if (error != null) {
            closeCodec(codec)
            encoder = null
            throw AudioException(AudioException.Kind.EncoderError, "Opus encode failed: $error")
        }
        queueFrame(codec, pcm.toJsSamples(), channelCount)
        return takePacket(codec, MAX_WAITING_PACKETS)?.toByteArray() ?: EMPTY
    }

    override fun release() {
        released = true
        encoder?.let(::closeCodec)
        encoder = null
    }

    companion object {
        const val DEFAULT_BITRATE_BPS: Int = 32_000

        /** After a hiccup more packets wait than one: past 100 ms the oldest go, or the delay would stay for good. */
        private const val MAX_WAITING_PACKETS = 5

        private val EMPTY = ByteArray(0)
    }
}

/** Whether this browser decodes Opus with WebCodecs, which rooms are played with. */
fun hasWebCodecsDecoder(): Boolean = js("typeof globalThis.AudioDecoder === 'function' && typeof globalThis.EncodedAudioChunk === 'function'")

/** Whether it encodes it too, which speaking needs. */
fun hasWebCodecsEncoder(): Boolean = js("typeof globalThis.AudioEncoder === 'function' && typeof globalThis.AudioData === 'function'")

/** A WebCodecs codec, its error once it failed, and what it produced that nobody took yet. */
private external interface JsCodec : JsAny

// Its output is read as `f32-planar`, the one layout every browser must offer.
private fun createDecoder(channels: Int): JsCodec =
    js(
        """(() => {
            const state = { codec: null, error: null, ready: [], timestamp: 0 }
            try {
                state.codec = new AudioDecoder({
                    output: data => {
                        try {
                            const frames = data.numberOfFrames
                            const pcm = new Int16Array(frames * channels)
                            const plane = new Float32Array(frames)
                            for (let channel = 0; channel < channels; channel++) {
                                data.copyTo(plane, { planeIndex: Math.min(channel, data.numberOfChannels - 1), format: 'f32-planar' })
                                for (let i = 0; i < frames; i++) {
                                    pcm[i * channels + channel] = Math.max(-32768, Math.min(32767, Math.round(plane[i] * 32768)))
                                }
                            }
                            state.ready.push(pcm)
                        } finally {
                            data.close()
                        }
                    },
                    error: error => { state.error = String(error) }
                })
                state.codec.configure({ codec: 'opus', sampleRate: 48000, numberOfChannels: channels })
            } catch (error) {
                state.error = String(error)
            }
            return state
        })()""",
    )

// Every Opus packet stands on its own for WebCodecs, hence `key`.
private fun queuePacket(
    state: JsCodec,
    packet: JsBytes,
): Unit =
    js(
        """{
            try {
                state.codec.decode(new EncodedAudioChunk({ type: 'key', timestamp: state.timestamp, data: packet }))
                state.timestamp += 20000
            } catch (error) {
                state.error = String(error)
            }
        }""",
    )

private fun takeSamples(state: JsCodec): JsSamples? =
    js(
        """(() => {
            const ready = state.ready
            if (ready.length === 0) return null
            state.ready = []
            if (ready.length === 1) return ready[0]
            const all = new Int16Array(ready.reduce((size, pcm) => size + pcm.length, 0))
            let offset = 0
            for (const pcm of ready) {
                all.set(pcm, offset)
                offset += pcm.length
            }
            return all
        })()""",
    )

private fun createEncoder(
    channels: Int,
    bitrate: Int,
): JsCodec =
    js(
        """(() => {
            const state = { codec: null, error: null, ready: [], timestamp: 0 }
            try {
                state.codec = new AudioEncoder({
                    output: chunk => {
                        const packet = new Uint8Array(chunk.byteLength)
                        chunk.copyTo(packet)
                        state.ready.push(packet)
                    },
                    error: error => { state.error = String(error) }
                })
                state.codec.configure({
                    codec: 'opus',
                    sampleRate: 48000,
                    numberOfChannels: channels,
                    bitrate: bitrate,
                    opus: { application: 'voip', signal: 'voice', frameDuration: 20000 }
                })
            } catch (error) {
                state.error = String(error)
            }
            return state
        })()""",
    )

private fun queueFrame(
    state: JsCodec,
    pcm: JsSamples,
    channels: Int,
): Unit =
    js(
        """{
            try {
                const frames = pcm.length / channels
                const data = new AudioData({ format: 's16', sampleRate: 48000, numberOfFrames: frames, numberOfChannels: channels, timestamp: state.timestamp, data: pcm })
                state.timestamp += Math.round(frames * 1000000 / 48000)
                state.codec.encode(data)
                data.close()
            } catch (error) {
                state.error = String(error)
            }
        }""",
    )

private fun takePacket(
    state: JsCodec,
    maxWaiting: Int,
): JsBytes? =
    js(
        """(() => {
            while (state.ready.length > maxWaiting) state.ready.shift()
            return state.ready.shift() || null
        })()""",
    )

private fun codecError(state: JsCodec): String? = js("state.error")

private fun closeCodec(state: JsCodec): Unit = js("{ try { if (state.codec && state.codec.state !== 'closed') state.codec.close() } catch (e) {} state.ready = []; }")
