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
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AudioMp4Test {
    private val packets = List(5) { i -> ByteArray(10 + i) { (i * 16 + it).toByte() } }

    private suspend fun audioOnly(file: ByteArray) = probeMp4AudioOnly { offset, length -> file.copyOfRange(offset.toInt().coerceAtMost(file.size), (offset + length).toInt().coerceAtMost(file.size)) }

    private fun ByteArray.indexOf(text: String): Int {
        val wanted = text.encodeToByteArray()
        return (0..size - wanted.size).first { at -> wanted.indices.all { this[at + it] == wanted[it] } }
    }

    private fun ByteArray.int(at: Int): Int = (0 until 4).fold(0) { sum, i -> (sum shl 8) or (this[at + i].toInt() and 0xFF) }

    @Test
    fun isAnAudioFile() =
        runTest {
            assertEquals(true, audioOnly(audioMp4(Mp4AudioCodec.Opus(), 48_000, 4800, packets)))
            assertEquals(true, audioOnly(audioMp4(Mp4AudioCodec.Aac(byteArrayOf(0x11, 0x88.toByte())), 48_000, 5120, packets)))
        }

    @Test
    fun theIndexPointsAtTheSound() {
        val file = audioMp4(Mp4AudioCodec.Opus(), 48_000, 4800, packets)
        // stco: type, version and flags, one entry, then where the sound starts.
        val soundAt = file.int(file.indexOf("stco") + 12)
        assertContentEquals(packets.reduce { all, next -> all + next }, file.copyOfRange(soundAt, file.size))
        assertEquals("mdat", file.decodeToString(soundAt - 4, soundAt))
        assertEquals(file.size - soundAt + 8, file.int(soundAt - 8))
    }

    @Test
    fun pausingDoesNotChangeTheVoice() =
        runTest {
            val voice = FloatArray(48_000) { sin(2 * PI * 200 * it / 48_000).toFloat() }
            var pauses = 0
            assertContentEquals(PitchShifter().shift(voice, 1.3), PitchShifter().shiftPausing(voice, 1.3) { pauses++ })
            assertTrue(pauses > 40)
        }

    @Test
    fun theWaveformIsThePeakOfEachSecond() {
        val pcm =
            FloatArray(250) {
                if (it == 50) {
                    -0.5f
                } else if (it == 220) {
                    0.25f
                } else {
                    0f
                }
            }
        assertEquals(listOf(16384f, 0f, 8192f), waveformOfPcm(pcm, sampleRate = 100))
        assertEquals(emptyList(), waveformOfPcm(FloatArray(0), sampleRate = 100))
    }
}
