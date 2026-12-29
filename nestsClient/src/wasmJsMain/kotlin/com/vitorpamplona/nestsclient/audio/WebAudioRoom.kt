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

import com.vitorpamplona.nestsclient.JsSamples
import com.vitorpamplona.nestsclient.toJsSamples
import com.vitorpamplona.nestsclient.toShortArray
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.js

/**
 * What a room plays through: one Web Audio context at 48 kHz for all its speakers, each with a
 * queue of its own on the audio thread (`nest-audio-worklet.js`, a file of the site: the page's
 * Content-Security-Policy runs no other script).
 *
 * A browser lets a page make sound only once the user touched it, so [open] is called from the
 * click that joins the room. A context the browser holds back, or stops for a phone call, starts
 * again on the next touch or when the page is shown.
 */
class BrowserRoomAudio(
    private val workletUrl: String = DEFAULT_WORKLET_URL,
) {
    private var output: JsOutput? = null

    fun open() {
        if (output == null) output = openOutput(workletUrl) { Log.w(TAG) { "No sound: $it" } }
    }

    fun close() {
        output?.let(::closeOutput)
        output = null
    }

    fun player(
        channelCount: Int = AudioFormat.DEFAULT_CHANNELS,
        sampleRate: Int = AudioFormat.SAMPLE_RATE_HZ,
    ): AudioPlayer = WebAudioPlayer(channelCount, sampleRate) { output }

    /** [onLost] is called when no microphone could be opened, or the one in use went away and no other took over. */
    fun microphone(onLost: (reason: String) -> Unit): AudioCapture = WebAudioCapture(workletUrl, onLost)

    companion object {
        private const val TAG = "BrowserRoomAudio"
        const val DEFAULT_WORKLET_URL = "nest-audio-worklet.js"
    }
}

/** Whether this browser can play a room: an audio thread of the page's own, over https or on localhost. */
fun hasAudioWorklet(): Boolean = js("typeof globalThis.AudioContext === 'function' && typeof globalThis.AudioWorkletNode === 'function' && globalThis.isSecureContext === true")

fun hasMicrophoneAccess(): Boolean = js("!!(globalThis.navigator.mediaDevices && globalThis.navigator.mediaDevices.getUserMedia)")

private class WebAudioPlayer(
    private val channelCount: Int,
    private val sampleRate: Int,
    private val output: () -> JsOutput?,
) : AudioPlayer {
    private var player: JsPlayer? = null
    private var volume = 1.0f
    private var muted = false

    /** Wakes [enqueue] when the audio thread has played something. */
    private val played = Channel<Unit>(Channel.CONFLATED)

    override fun start() {
        val current = output() ?: throw AudioException(AudioException.Kind.DeviceUnavailable, "The room's audio is closed")
        player = createPlayer(current, channelCount) { val _ = played.trySend(Unit) }
        applyGain()
    }

    override fun beginPlayback() {
        player?.let(::beginPlaying)
    }

    override suspend fun enqueue(pcm: ShortArray) {
        val current = player ?: return
        if (pcm.isEmpty()) return
        while (queuedFrames(current) >= MAX_QUEUED_FRAMES) {
            if (!isOutputRunning(current)) {
                // Held back by the browser, nothing drains the queue: the room goes on, unheard, instead of piling up.
                clearPlayer(current)
                break
            }
            // A burst after a stall: what is oldest goes, or the room would stay that much behind.
            trimPlayer(current, KEPT_FRAMES)
            // Suspended while it waited: this frame is late by now anyway.
            withTimeoutOrNull(DRAIN_TIMEOUT_MS) { played.receive() } ?: return
        }
        enqueueSamples(current, resampleLinear(pcm, channelCount, sampleRate, AudioFormat.SAMPLE_RATE_HZ).toJsSamples())
    }

    override fun setMuted(muted: Boolean) {
        this.muted = muted
        applyGain()
    }

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
        applyGain()
    }

    private fun applyGain() {
        player?.let { setGain(it, if (muted) 0.0 else volume.toDouble()) }
    }

    override fun stop() {
        player?.let(::stopPlayer)
        player = null
    }

    private companion object {
        /** 400 ms: the room's 200 ms pre-roll and as much again for a late group, without a growing delay. */
        const val MAX_QUEUED_FRAMES = AudioFormat.SAMPLE_RATE_HZ * 2 / 5
        const val KEPT_FRAMES = AudioFormat.SAMPLE_RATE_HZ / 5
        const val DRAIN_TIMEOUT_MS = 1_000L
    }
}

/**
 * The microphone as 20 ms frames of 48 kHz mono, cut on the audio thread, with the browser's echo
 * cancellation, noise suppression and gain control. It opens a moment after [start], once the
 * browser has it; frames wait until then.
 */
private class WebAudioCapture(
    private val workletUrl: String,
    private val onLost: (String) -> Unit,
) : AudioCapture {
    // The reader is behind by at most a second, then old frames go.
    private val frames = Channel<ShortArray>(capacity = 50, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private var input: JsAny? = null

    override fun start() {
        if (!hasMicrophoneAccess()) throw AudioException(AudioException.Kind.DeviceUnavailable, "This browser gives the page no microphone")
        input =
            openMicrophone(
                workletUrl,
                AudioFormat.FRAME_SIZE_SAMPLES,
                onFrame = { val _ = frames.trySend(it.toShortArray()) },
                onLost = { reason ->
                    Log.w("WebAudioCapture") { "The microphone is gone: $reason" }
                    stop()
                    onLost(reason)
                },
            )
    }

    override suspend fun readFrame(): ShortArray? = frames.receiveCatching().getOrNull()

    override fun stop() {
        input?.let(::closeMicrophone)
        input = null
        val _ = frames.close()
    }
}

private external interface JsOutput : JsAny

private external interface JsPlayer : JsAny

// `resume` is asked for on every touch and whenever the page shows: it is free when already running,
// and refused (quietly) when the browser wants a touch first.
private fun openOutput(
    workletUrl: String,
    onError: (String) -> Unit,
): JsOutput =
    js(
        """(() => {
            const output = { context: new AudioContext({ sampleRate: 48000, latencyHint: 'interactive' }), closed: false, wake: null, ready: null }
            output.wake = () => {
                if (!output.closed && output.context.state !== 'running') output.context.resume().catch(() => {})
            }
            document.addEventListener('pointerdown', output.wake, true)
            document.addEventListener('keydown', output.wake, true)
            document.addEventListener('visibilitychange', output.wake)
            output.context.addEventListener('statechange', output.wake)
            output.wake()
            output.ready = output.context.audioWorklet.addModule(workletUrl)
            output.ready.catch(error => { if (!output.closed) onError(String(error)) })
            return output
        })()""",
    )

private fun closeOutput(output: JsOutput): Unit =
    js(
        """{
            output.closed = true
            document.removeEventListener('pointerdown', output.wake, true)
            document.removeEventListener('keydown', output.wake, true)
            document.removeEventListener('visibilitychange', output.wake)
            output.context.removeEventListener('statechange', output.wake)
            output.context.close().catch(() => {})
        }""",
    )

// The worklet's module may still load: until then what the player is told waits in `pending`.
private fun createPlayer(
    output: JsOutput,
    channels: Int,
    onPlayed: () -> Unit,
): JsPlayer =
    js(
        """(() => {
            const gain = output.context.createGain()
            gain.connect(output.context.destination)
            const player = { output: output, gain: gain, node: null, pending: [], queued: 0, channels: channels, stopped: false }
            output.ready.then(() => {
                if (player.stopped || output.closed) return
                const node = new AudioWorkletNode(output.context, 'nest-player', {
                    numberOfInputs: 0, numberOfOutputs: 1, outputChannelCount: [channels], processorOptions: { channels: channels }
                })
                node.port.onmessage = event => {
                    player.queued = Math.max(0, player.queued - event.data)
                    onPlayed()
                }
                node.connect(gain)
                player.node = node
                player.pending.forEach(message => node.port.postMessage(message))
                player.pending = []
            }).catch(() => {})
            return player
        })()""",
    )

private fun beginPlaying(player: JsPlayer): Unit = js("{ if (player.node) player.node.port.postMessage('play'); else player.pending.push('play'); }")

private fun enqueueSamples(
    player: JsPlayer,
    pcm: JsSamples,
): Unit =
    js(
        """{
            player.queued += pcm.length / player.channels
            if (player.node) player.node.port.postMessage(pcm, [pcm.buffer])
            else player.pending.push(pcm)
        }""",
    )

private fun clearPlayer(player: JsPlayer): Unit =
    js(
        """{
            player.queued = 0
            if (player.node) player.node.port.postMessage('clear')
            else player.pending = player.pending.filter(message => typeof message === 'string')
        }""",
    )

private fun trimPlayer(
    player: JsPlayer,
    keep: Int,
): Unit = js("{ if (player.node) player.node.port.postMessage({ keep: keep }); }")

private fun queuedFrames(player: JsPlayer): Int = js("player.queued")

private fun isOutputRunning(player: JsPlayer): Boolean = js("player.output.context.state === 'running'")

// A short ramp: a gain that jumps clicks.
private fun setGain(
    player: JsPlayer,
    value: Double,
): Unit = js("{ player.gain.gain.setTargetAtTime(value, player.output.context.currentTime, 0.01); }")

private fun stopPlayer(player: JsPlayer): Unit =
    js(
        """{
            player.stopped = true
            player.pending = []
            if (player.node) {
                player.node.port.postMessage('stop')
                player.node.port.onmessage = null
                player.node.disconnect()
            }
            player.gain.disconnect()
        }""",
    )

/**
 * Opens the microphone into a context of its own: Firefox joins a microphone only to a context at
 * the device's rate, so where 48 kHz is refused the worklet converts instead. When the device goes
 * away (a headset out) the browser's next default takes over.
 */
private fun openMicrophone(
    workletUrl: String,
    frameSamples: Int,
    onFrame: (JsSamples) -> Unit,
    onLost: (String) -> Unit,
): JsAny =
    js(
        """(() => {
            const input = { closed: false, stream: null, context: null, release: null, wake: null }
            input.release = () => {
                if (input.stream) input.stream.getTracks().forEach(track => { track.onended = null; track.stop() })
                if (input.context) input.context.close().catch(() => {})
                input.stream = null
                input.context = null
            }
            input.wake = () => {
                if (input.context && input.context.state !== 'running') input.context.resume().catch(() => {})
            }
            document.addEventListener('visibilitychange', input.wake)
            document.addEventListener('pointerdown', input.wake, true)
            const lost = error => {
                if (input.closed) return
                input.release()
                onLost(error && error.name ? error.name + ': ' + error.message : String(error))
            }
            const listen = async () => {
                const stream = await globalThis.navigator.mediaDevices.getUserMedia({
                    audio: { channelCount: { ideal: 1 }, echoCancellation: true, noiseSuppression: true, autoGainControl: true }
                })
                if (input.closed) return stream.getTracks().forEach(track => track.stop())
                input.stream = stream
                let context = new AudioContext({ sampleRate: 48000 })
                input.context = context
                let source
                try {
                    source = context.createMediaStreamSource(stream)
                } catch (error) {
                    context.close().catch(() => {})
                    context = new AudioContext()
                    input.context = context
                    source = context.createMediaStreamSource(stream)
                }
                await context.audioWorklet.addModule(workletUrl)
                if (input.closed || input.context !== context) return
                const node = new AudioWorkletNode(context, 'nest-microphone', {
                    numberOfInputs: 1, numberOfOutputs: 1, outputChannelCount: [1], processorOptions: { frameSamples: frameSamples }
                })
                node.port.onmessage = event => { if (!input.closed) onFrame(event.data) }
                source.connect(node)
                // Some browsers run a node only when it leads somewhere; it plays silence.
                node.connect(context.destination)
                input.wake()
                stream.getAudioTracks()[0].onended = () => {
                    if (input.closed) return
                    input.release()
                    listen().catch(lost)
                }
            }
            listen().catch(lost)
            return input
        })()""",
    )

private fun closeMicrophone(input: JsAny): Unit =
    js(
        """{
            input.closed = true
            document.removeEventListener('visibilitychange', input.wake)
            document.removeEventListener('pointerdown', input.wake, true)
            input.release()
        }""",
    )
