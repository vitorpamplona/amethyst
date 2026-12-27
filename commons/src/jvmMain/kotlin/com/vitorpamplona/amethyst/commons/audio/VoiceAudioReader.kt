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

import com.vitorpamplona.amethyst.commons.service.upload.AmethystTempDir
import com.vitorpamplona.amethyst.commons.service.upload.video.FfmpegLocator
import com.vitorpamplona.amethyst.commons.service.upload.video.FfmpegProcesses
import com.vitorpamplona.quartz.utils.Log
import java.io.BufferedInputStream
import java.io.File
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.ceil

/** The length and waveform of a voice message file that was not recorded by the app. */
class VoiceAudio(
    val durationSeconds: Int,
    val waveform: List<Float>,
)

/**
 * Reads a sound file as the app's recorder describes one: its seconds, and its peak level every
 * [SAMPLE_MS], at most [MAX_VOICE_WAVEFORM_POINTS] of them. WAV is read by the JVM; any other format is
 * decoded with ffmpeg when it is installed.
 */
object VoiceAudioReader {
    /** The recorder's amplitude is a 16-bit peak, read about this often. */
    private const val SAMPLE_MS = 100

    private const val TAG = "VoiceAudioReader"
    private const val STALL_TIMEOUT_MS = 30_000L
    private const val DECODED_RATE = 16_000

    /** Null when the file is not sound this machine can decode. */
    suspend fun read(
        file: File,
        ffmpeg: String? = FfmpegLocator.default.ffmpeg,
    ): VoiceAudio? {
        readPcm(file)?.let { return it }
        val binary = ffmpeg ?: return null
        val decoded = AmethystTempDir.createTempFile("amethyst_voice_", ".wav")
        try {
            val command = listOf(binary, "-v", "error", "-y", "-i", file.absolutePath, "-vn", "-ac", "1", "-ar", DECODED_RATE.toString(), "-c:a", "pcm_s16le", "-progress", "pipe:1", decoded.absolutePath)
            val _ = FfmpegProcesses.captureStdout(command, STALL_TIMEOUT_MS, TAG, "ffmpeg on ${file.name}") ?: return null
            return readPcm(decoded)
        } finally {
            if (!decoded.delete() && decoded.exists()) Log.w(TAG) { "could not delete $decoded" }
        }
    }

    private fun readPcm(file: File): VoiceAudio? =
        try {
            AudioSystem.getAudioInputStream(BufferedInputStream(file.inputStream())).use(::describe)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG) { "${file.name} is no PCM file: ${e.message}" }
            null
        }

    private fun describe(source: AudioInputStream): VoiceAudio? {
        val rate = source.format.sampleRate
        val channels = source.format.channels
        if (rate <= 0 || channels <= 0) return null
        val pcm = AudioFormat(AudioFormat.Encoding.PCM_SIGNED, rate, 16, channels, channels * 2, rate, false)
        val input = if (source.format.matches(pcm)) source else AudioSystem.getAudioInputStream(pcm, source)

        val samplesPerPeak = (rate * channels * SAMPLE_MS / 1000).toInt().coerceAtLeast(1)
        val peaks = ArrayList<Float>()
        val buffer = ByteArray(channels * 2 * 4096)
        var samples = 0L
        var peak = 0
        var inPeak = 0
        while (true) {
            val read = input.readNBytes(buffer, 0, buffer.size)
            for (i in 0 until read - 1 step 2) {
                val sample = ((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF))
                peak = maxOf(peak, abs(sample))
                samples++
                if (++inPeak == samplesPerPeak) {
                    peaks.add(peak.toFloat())
                    peak = 0
                    inPeak = 0
                }
            }
            if (read < buffer.size) break
        }
        if (samples == 0L) return null
        if (inPeak > 0) peaks.add(peak.toFloat())
        return VoiceAudio(ceil(samples / (rate * channels).toDouble()).toInt(), peaks.downsampledWaveform())
    }
}
