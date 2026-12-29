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

import kotlinx.coroutines.test.runTest
import java.io.ByteArrayInputStream
import java.io.File
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceAudioReaderTest {
    private fun temp(suffix: String) = File.createTempFile("voice", suffix).apply { deleteOnExit() }

    /** Two seconds of 16-bit stereo: silence, then full scale. */
    private fun wav(): File {
        val rate = 8_000
        val frames = rate * 2
        val pcm = ByteArray(frames * 4)
        for (frame in frames / 2 until frames) {
            for (channel in 0..1) {
                pcm[frame * 4 + channel * 2] = 0xFF.toByte()
                pcm[frame * 4 + channel * 2 + 1] = 0x7F
            }
        }
        val file = temp(".wav")
        AudioSystem.write(AudioInputStream(ByteArrayInputStream(pcm), AudioFormat(rate.toFloat(), 16, 2, true, false), frames.toLong()), AudioFileFormat.Type.WAVE, file)
        return file
    }

    @Test
    fun aWavGivesItsLengthAndPeaks() =
        runTest {
            val audio = assertNotNull(VoiceAudioReader.read(wav(), ffmpeg = null))
            assertEquals(2, audio.durationSeconds)
            assertEquals(20, audio.waveform.size)
            assertTrue(audio.waveform.take(10).all { it == 0f }, audio.waveform.toString())
            assertTrue(audio.waveform.drop(10).all { it == 32767f }, audio.waveform.toString())
        }

    @Test
    fun whatNothingCanDecodeIsNull() =
        runTest {
            val text = temp(".mp3").apply { writeText("not a sound") }
            assertNull(VoiceAudioReader.read(text, ffmpeg = null))
        }
}
