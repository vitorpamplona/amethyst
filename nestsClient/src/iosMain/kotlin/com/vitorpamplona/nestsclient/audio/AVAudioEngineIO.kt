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
package com.vitorpamplona.nestsclient.audio

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.get
import kotlinx.cinterop.pointed
import kotlinx.cinterop.set
import kotlinx.cinterop.value
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import platform.AVFAudio.AVAudioConverter
import platform.AVFAudio.AVAudioConverterInputStatus_HaveData
import platform.AVFAudio.AVAudioConverterInputStatus_NoDataNow
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioFormat
import platform.AVFAudio.AVAudioPCMBuffer
import platform.AVFAudio.AVAudioPCMFormatInt16
import platform.AVFAudio.AVAudioPlayerNode
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionAllowBluetooth
import platform.AVFAudio.AVAudioSessionCategoryOptionDefaultToSpeaker
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionModeVoiceChat
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.setActive
import kotlin.concurrent.AtomicInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * The audio session a room needs: playback and recording at once, voice-chat processing (echo
 * cancellation), the speaker rather than the earpiece, Bluetooth headsets allowed. The `audio`
 * background mode in Info.plist keeps a room playing with the screen off or the app in the
 * background, for as long as the session is active.
 */
@OptIn(ExperimentalForeignApi::class)
object RoomAudioSession {
    /** Sets the room's category and activates the session. False when iOS refused (a call holds it). */
    fun activate(): Boolean {
        val session = AVAudioSession.sharedInstance()
        session.setCategory(
            AVAudioSessionCategoryPlayAndRecord,
            mode = AVAudioSessionModeVoiceChat,
            options = AVAudioSessionCategoryOptionDefaultToSpeaker or AVAudioSessionCategoryOptionAllowBluetooth,
            error = null,
        )
        return session.setActive(true, error = null)
    }

    /** Releases the session once the room is gone, so the music the room paused may resume. */
    fun deactivate() {
        AVAudioSession.sharedInstance().setActive(false, withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, error = null)
    }
}

internal fun activateRoomAudioSession() = RoomAudioSession.activate()

/**
 * The microphone on AVAudioEngine, the iOS counterpart of AudioRecordCapture: the input node's
 * native format converted to 48 kHz 16-bit [channelCount]-channel PCM and cut into 20 ms frames.
 * iOS asks for the microphone the first time (NSMicrophoneUsageDescription).
 *
 * iOS stops the engine on an interruption (a phone call, Siri) and on a route change (a headset
 * plugged in or out, which can also change the input format). [readFrame] notices the silence
 * and starts the engine again, with a new tap for the new format, once iOS lets it.
 */
@OptIn(ExperimentalForeignApi::class)
class AVAudioEngineCapture(
    private val channelCount: Int = AudioFormat.DEFAULT_CHANNELS,
) : AudioCapture {
    private val engine = AVAudioEngine()

    // The tap runs on an audio thread; the reader is behind by at most a second, then old frames go.
    private val frames = Channel<ShortArray>(capacity = 50, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val frameSamples = AudioFormat.FRAME_SIZE_SAMPLES * channelCount
    private var pending = ShortArray(0)
    private val target =
        AVAudioFormat(
            commonFormat = AVAudioPCMFormatInt16,
            sampleRate = AudioFormat.SAMPLE_RATE_HZ.toDouble(),
            channels = channelCount.toUInt(),
            interleaved = true,
        )

    private var stopped = false
    private var lastRestartAttempt: TimeMark? = null

    override fun start() {
        activateRoomAudioSession()
        installTapAndStart()
    }

    /** Taps the input node in its current format and starts the engine; throws when it can't. */
    private fun installTapAndStart() {
        val input = engine.inputNode
        val inputFormat = input.outputFormatForBus(0u)
        val converter =
            AVAudioConverter(fromFormat = inputFormat, toFormat = target)
                ?: throw AudioException(AudioException.Kind.DeviceUnavailable, "No converter from the microphone's format")
        pending = ShortArray(0)
        input.installTapOnBus(0u, bufferSize = TAP_BUFFER_FRAMES, format = inputFormat) { buffer, _ ->
            if (buffer != null) convertAndQueue(converter, buffer, inputFormat.sampleRate)
        }
        engine.prepare()
        if (!engine.startAndReturnError(null)) {
            input.removeTapOnBus(0u)
            throw AudioException(AudioException.Kind.DeviceUnavailable, "The microphone could not start (permission denied, or in use)")
        }
    }

    private fun convertAndQueue(
        converter: AVAudioConverter,
        buffer: AVAudioPCMBuffer,
        inputRate: Double,
    ) {
        val capacity = (buffer.frameLength.toDouble() * AudioFormat.SAMPLE_RATE_HZ / inputRate).toUInt() + 32u
        val out = AVAudioPCMBuffer(pCMFormat = target, frameCapacity = capacity) ?: return
        var supplied = false
        converter.convertToBuffer(out, error = null) { _, status ->
            if (supplied) {
                status!!.pointed.value = AVAudioConverterInputStatus_NoDataNow
                null
            } else {
                supplied = true
                status!!.pointed.value = AVAudioConverterInputStatus_HaveData
                buffer
            }
        }
        val samples = out.frameLength.toInt() * channelCount
        val data = out.int16ChannelData?.get(0) ?: return
        val chunk = ShortArray(samples) { data[it] }
        pending += chunk
        while (pending.size >= frameSamples) {
            frames.trySend(pending.copyOf(frameSamples))
            pending = pending.copyOfRange(frameSamples, pending.size)
        }
    }

    override suspend fun readFrame(): ShortArray? {
        while (true) {
            val next = withTimeoutOrNull(RESTART_CHECK_MS) { frames.receiveCatching() }
            if (next != null) return next.getOrNull()
            if (stopped) return null
            restartIfStopped()
        }
    }

    /** A second without a frame and a stopped engine: iOS stopped it. Starts it again, at most twice a second. */
    private fun restartIfStopped() {
        if (engine.isRunning()) return
        val last = lastRestartAttempt
        if (last != null && last.elapsedNow() < RESTART_RETRY) return
        lastRestartAttempt = TimeSource.Monotonic.markNow()
        engine.inputNode.removeTapOnBus(0u)
        if (!activateRoomAudioSession()) return
        try {
            installTapAndStart()
        } catch (_: AudioException) {
            // Still interrupted (the call goes on): the next silent second tries again.
        }
    }

    override fun stop() {
        stopped = true
        engine.inputNode.removeTapOnBus(0u)
        engine.stop()
        frames.close()
    }

    private companion object {
        const val TAP_BUFFER_FRAMES: UInt = 4_800u
        const val RESTART_CHECK_MS = 1_000L
        val RESTART_RETRY = 500.milliseconds
    }
}

/**
 * The speaker on AVAudioEngine, the iOS counterpart of AudioTrackPlayer: decoded frames scheduled
 * on a player node, at most [MAX_QUEUED_BUFFERS] ahead (enqueue waits past that, as a full
 * AudioTrack blocks), playing from [beginPlayback] so the jitter buffer primes first.
 *
 * iOS stops the engine on an interruption (a phone call, Siri) and on a route change (headphones
 * out). While it is stopped the frames are dropped, as a muted track would play them, and the
 * engine is started again as soon as iOS lets it, so the room comes back after the call.
 */
@OptIn(ExperimentalForeignApi::class)
class AVAudioEnginePlayer(
    private val channelCount: Int = AudioFormat.DEFAULT_CHANNELS,
    sampleRate: Int = AudioFormat.SAMPLE_RATE_HZ,
) : AudioPlayer {
    private val engine = AVAudioEngine()
    private val player = AVAudioPlayerNode()
    private val format =
        AVAudioFormat(standardFormatWithSampleRate = sampleRate.toDouble(), channels = channelCount.toUInt())
            ?: throw AudioException(AudioException.Kind.DeviceUnavailable, "No playback format for $sampleRate Hz")
    private val queued = AtomicInt(0)

    // Buffers scheduled before a restart may never report back; their callbacks are ignored.
    private val generation = AtomicInt(0)
    private var volume = 1.0f
    private var muted = false
    private var playbackBegun = false
    private var stopped = false
    private var lastRestartAttempt: TimeMark? = null

    override fun start() {
        activateRoomAudioSession()
        engine.attachNode(player)
        engine.connect(player, to = engine.mainMixerNode, format = format)
        engine.prepare()
        if (!engine.startAndReturnError(null)) {
            throw AudioException(AudioException.Kind.PlaybackFailed, "The audio engine could not start")
        }
    }

    override fun beginPlayback() {
        playbackBegun = true
        if (!player.isPlaying()) player.play()
    }

    override suspend fun enqueue(pcm: ShortArray) {
        if (pcm.isEmpty()) return
        if (!ensureRunning()) return
        val frames = pcm.size / channelCount
        val buffer = AVAudioPCMBuffer(pCMFormat = format, frameCapacity = frames.toUInt()) ?: return
        buffer.frameLength = frames.toUInt()
        val channels = buffer.floatChannelData ?: return
        for (channel in 0 until channelCount) {
            val samples = channels[channel] ?: continue
            for (i in 0 until frames) samples[i] = pcm[i * channelCount + channel] / 32768f
        }
        while (queued.value >= MAX_QUEUED_BUFFERS) {
            delay(QUEUE_POLL_MS)
            if (!engine.isRunning()) return
        }
        val scheduledIn = generation.value
        queued.incrementAndGet()
        player.scheduleBuffer(buffer) { if (generation.value == scheduledIn) queued.decrementAndGet() }
    }

    /**
     * Whether the engine is running, starting it again (at most twice a second) when iOS stopped
     * it. The restart drops what was queued before, which the stop already silenced.
     */
    private fun ensureRunning(): Boolean {
        if (stopped) return false
        if (engine.isRunning()) {
            if (playbackBegun && !player.isPlaying()) player.play()
            return true
        }
        val last = lastRestartAttempt
        if (last != null && last.elapsedNow() < RESTART_RETRY) return false
        lastRestartAttempt = TimeSource.Monotonic.markNow()
        if (!activateRoomAudioSession()) return false
        player.stop()
        generation.incrementAndGet()
        queued.value = 0
        engine.prepare()
        if (!engine.startAndReturnError(null)) return false
        player.volume = if (muted) 0f else volume
        if (playbackBegun) player.play()
        return true
    }

    override fun setMuted(muted: Boolean) {
        this.muted = muted
        player.volume = if (muted) 0f else volume
    }

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
        if (!muted) player.volume = this.volume
    }

    override fun stop() {
        stopped = true
        player.stop()
        engine.stop()
    }

    private companion object {
        /** 10 frames, 200 ms: enough to ride out a late packet without growing the delay. */
        const val MAX_QUEUED_BUFFERS = 10
        const val QUEUE_POLL_MS = 5L
        val RESTART_RETRY = 500.milliseconds
    }
}
