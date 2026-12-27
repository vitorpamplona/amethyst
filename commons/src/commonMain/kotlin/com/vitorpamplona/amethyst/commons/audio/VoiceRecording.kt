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
package com.vitorpamplona.amethyst.commons.audio

import kotlinx.coroutines.CoroutineScope
import okio.Path
import kotlin.math.abs

/**
 * The platform's microphone recorder behind the shared voice-message UI: one recording at a
 * time, reusable for the next one. Android records with `MediaRecorder`, iOS with
 * `AVAudioRecorder`, both as AAC; a browser with its own `MediaRecorder`, as AAC or Opus. All
 * sample the peak level for the waveform.
 */
interface VoiceRecorder {
    /**
     * Starts recording, sampling amplitudes in [scope] until [stop]. False when the microphone
     * could not be opened, and nothing is recording.
     */
    fun start(scope: CoroutineScope): Boolean

    /** As [start]. [onFailed] tells of a microphone that turns out not to open after this returned true (a browser). */
    fun start(
        scope: CoroutineScope,
        onFailed: () -> Unit,
    ): Boolean = start(scope)

    /**
     * Stops and returns the recording, or null when nothing was recording, it failed, or it was
     * under a second. Safe to call when not recording.
     */
    fun stop(): RecordingResult?

    /**
     * As [stop], for the user's stop: waits for the recording where the platform hands it over
     * later (a browser). There [stop] can only throw it away.
     */
    suspend fun finish(): RecordingResult? = stop()
}

/** A finished voice-message recording: the audio file, its type, and its waveform. */
class RecordingResult(
    val file: Path,
    val mimeType: String,
    val amplitudes: List<Float>,
    val duration: Int,
)

/**
 * A recording re-voiced for privacy.
 *
 * @property file The output audio file: AAC in an MP4 container, or Opus from a browser without an AAC encoder
 * @property waveform Amplitude data for waveform visualization (one value per second)
 * @property duration Audio duration in seconds
 * @property mimeType The type of [file] where it can differ from the recording's (a browser); null when it is the same
 */
data class AnonymizedResult(
    val file: Path,
    val waveform: List<Float>,
    val duration: Int,
    val mimeType: String? = null,
)

/** The loudest sample of every second of [pcm], on `MediaRecorder`'s scale: the waveform of re-voiced audio. */
fun waveformOfPcm(
    pcm: FloatArray,
    sampleRate: Int,
): List<Float> =
    (pcm.indices step sampleRate).map { from ->
        var peak = 0f
        for (i in from until minOf(from + sampleRate, pcm.size)) peak = maxOf(peak, abs(pcm[i]))
        peak * PCM_SCALE
    }

private const val PCM_SCALE = 32768f

/** The most amplitudes a recording reports: they travel inside events and `imeta` tags. */
const val MAX_VOICE_WAVEFORM_POINTS = 100

/**
 * Averages [this] down to at most [max] buckets, keeping the ends in place.
 *
 * Averaging rather than dropping samples: taking every Nth would let a single
 * loud frame stand for a whole bucket and make the bars flicker with the
 * sampling phase rather than with the sound.
 */
fun List<Float>.downsampledWaveform(max: Int = MAX_VOICE_WAVEFORM_POINTS): List<Float> {
    if (max <= 0 || size <= max) return this
    return List(max) { bucket ->
        val from = bucket * size / max
        val to = ((bucket + 1) * size / max).coerceAtLeast(from + 1)
        subList(from, to.coerceAtMost(size)).average().toFloat()
    }
}
