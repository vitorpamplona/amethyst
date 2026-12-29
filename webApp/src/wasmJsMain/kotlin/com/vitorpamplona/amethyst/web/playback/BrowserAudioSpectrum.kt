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

import com.vitorpamplona.amethyst.commons.audio.PcmSpectrumAnalyzer
import com.vitorpamplona.amethyst.commons.audio.Spectrum
import com.vitorpamplona.amethyst.commons.audio.delayedByLatency
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.wasm.ExperimentalWasmInterop
import kotlin.wasm.unsafe.UnsafeWasmMemoryApi
import kotlin.wasm.unsafe.WebAssembly
import kotlin.wasm.unsafe.wasmMemory
import kotlin.wasm.unsafe.withScopedMemoryAllocator

/**
 * What a player of [WebPlayerPool] sounds like now, for the audio visualizer: the web's side of
 * `PlaybackPlatform.rememberAudioSpectrum`. Web Audio hands over the samples, and the shared
 * [PcmSpectrumAnalyzer] turns them into bars, one [Spectrum] per 1024 samples as on Android.
 *
 * The browser lets a page read only its own media and that of servers that allow it ([askToRead]).
 * Tapping anything else would silence it for good, so that is left alone and has no spectrum.
 */
internal object BrowserAudioSpectrum {
    private const val TAG = "BrowserAudioSpectrum"

    // How often a player is looked for, or whether it plays yet.
    private const val WATCH_MS = 250L

    // About half of one 1024-sample frame at 48 kHz.
    private const val DRAIN_MS = 10L

    /** The spectrum of [mediaId]'s player while it plays, held back until the speaker has caught up. */
    fun spectrumFor(mediaId: String): Flow<Spectrum> =
        flow {
            val analyzer = PcmSpectrumAnalyzer()
            val mono = FloatArray(analyzer.fftSize)
            var tap: AudioTap? = null
            var tapped: MediaElement? = null
            try {
                while (true) {
                    val media = WebPlayerPool.find(mediaId)?.player?.element
                    // A finished track doesn't come back: played again, the element has a new one.
                    if (tap != null && (media != tapped || hasTapEnded(tap))) {
                        removeTap(tap)
                        tap = null
                    }
                    if (media == null || media.paused) {
                        tap?.let(::skipTap)
                        delay(WATCH_MS)
                        continue
                    }
                    if (tap == null) {
                        tap = tapMedia(media) { Log.d(TAG) { "No spectrum for $mediaId: $it" } }
                        tapped = media
                        if (tap == null) {
                            delay(WATCH_MS)
                            continue
                        }
                    }
                    val duration = analyzer.frameDurationNanos(tapSampleRate(tap))
                    while (readTap(tap, mono)) emit(analyzer.analyze(mono, duration))
                    delay(DRAIN_MS)
                }
            } finally {
                tap?.let(::removeTap)
            }
        }.delayedByLatency { (outputLatencySeconds() * 1_000_000_000).toLong() }

    /** Fills [mono] with the next samples, or returns false when that many haven't sounded yet. */
    private fun readTap(
        tap: AudioTap,
        mono: FloatArray,
    ): Boolean =
        withScopedMemoryAllocator { allocator ->
            val buffer = allocator.allocate(mono.size * 4)
            val isRead = nextSamples(tap, wasmMemory, buffer.address.toDouble(), mono.size)
            if (isRead) {
                for (i in mono.indices) mono[i] = Float.fromBits((buffer + i * 4).loadInt())
            }
            isRead
        }
}

private external interface AudioTap : JsAny

/**
 * Listens in on [media], or returns null when it can't yet, or may not.
 *
 * Chromium copies the sound with `captureStream()`, which leaves the playing alone. The other browsers can
 * only lead it through an audio graph, for as long as the element lives. That graph is silent while its
 * context sleeps, so it is made only once the context runs, and a context that has one is woken whenever
 * the system stops it. (Firefox's `mozCaptureStream` silences the element, so it isn't used.)
 */
private fun tapMedia(
    media: MediaElement,
    onRefused: (String) -> Unit,
): AudioTap? =
    js(
        """(() => {
            const source = media.currentSrc || media.src
            const isReadable = source.startsWith('blob:') || source.startsWith('data:')
                || new URL(source, location.href).origin === location.origin || media.crossOrigin !== null
            if (!isReadable || typeof AudioContext !== 'function' || media.readyState < 2) return null
            try {
                let shared = globalThis.amethystSpectrum
                if (!shared) {
                    shared = globalThis.amethystSpectrum = { context: new AudioContext(), taps: 0, leadsSound: false }
                    const wake = () => {
                        if (shared.leadsSound && shared.context.state !== 'running') shared.context.resume().catch(() => {})
                    }
                    shared.context.addEventListener('statechange', wake)
                    document.addEventListener('visibilitychange', wake)
                    document.addEventListener('pointerdown', wake, true)
                    document.addEventListener('play', wake, true)
                }
                const context = shared.context
                if (context.state !== 'running') {
                    // Refused until the user clicks somewhere: the next look finds it running.
                    context.resume().catch(() => {})
                    return null
                }
                let node = null
                let stream = null
                if (media.captureStream) {
                    stream = media.captureStream()
                    if (!stream.getAudioTracks().some(track => track.readyState === 'live')) return null
                    node = context.createMediaStreamSource(stream)
                } else {
                    if (!media.amethystSound) {
                        media.amethystSound = context.createMediaElementSource(media)
                        media.amethystSound.connect(context.destination)
                        shared.leadsSound = true
                    }
                    node = media.amethystSound
                }
                const analyser = context.createAnalyser()
                analyser.fftSize = 16384
                node.connect(analyser)
                shared.taps++
                return { shared: shared, context: context, node: node, stream: stream, analyser: analyser,
                    samples: new Float32Array(analyser.fftSize), read: Math.round(context.currentTime * context.sampleRate) }
            } catch (error) {
                onRefused(String(error))
                return null
            }
        })()""",
    )

private fun hasTapEnded(tap: AudioTap): Boolean = js("!!tap.stream && !tap.stream.getAudioTracks().some(track => track.readyState === 'live')")

private fun tapSampleRate(tap: AudioTap): Double = js("tap.context.sampleRate")

/** What sounded meanwhile isn't wanted. */
private fun skipTap(tap: AudioTap): Unit = js("{ tap.read = Math.round(tap.context.currentTime * tap.context.sampleRate); }")

/** Writes the [count] samples after the last ones to [address] as floats; false when there aren't as many yet. */
private fun nextSamples(
    tap: AudioTap,
    memory: WebAssembly.Memory,
    address: Double,
    count: Int,
): Boolean =
    js(
        """(() => {
            const now = Math.round(tap.context.currentTime * tap.context.sampleRate)
            // The tab slept: go on from what the analyser still has.
            if (now - tap.read > tap.samples.length) tap.read = now - count
            if (now - tap.read < count) return false
            tap.analyser.getFloatTimeDomainData(tap.samples)
            const from = tap.samples.length - (now - tap.read)
            new Float32Array(memory.buffer, address, count).set(tap.samples.subarray(from, from + count))
            tap.read += count
            return true
        })()""",
    )

private fun removeTap(tap: AudioTap): Unit =
    js(
        """{
            const shared = tap.shared
            shared.taps--
            try { tap.node.disconnect(tap.analyser) } catch (e) {}
            // The copies only: the element's own track is not ours to stop.
            if (tap.stream) tap.stream.getTracks().forEach(track => track.stop())
            if (!shared.taps && !shared.leadsSound) shared.context.suspend().catch(() => {})
        }""",
    )

private fun outputLatencySeconds(): Double =
    js(
        """(() => {
            const context = globalThis.amethystSpectrum && globalThis.amethystSpectrum.context
            return context ? context.outputLatency || context.baseLatency || 0 : 0
        })()""",
    )
