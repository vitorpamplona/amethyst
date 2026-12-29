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

/**
 * Interleaved [pcm] at [fromRate] Hz as [toRate] Hz, by linear interpolation: for the rare speaker
 * whose catalog names another rate than the device plays. Each call stands alone, so the few
 * samples at a frame's edge are held rather than joined to the next frame.
 */
internal fun resampleLinear(
    pcm: ShortArray,
    channels: Int,
    fromRate: Int,
    toRate: Int,
): ShortArray {
    if (fromRate == toRate || pcm.isEmpty()) return pcm
    val frames = pcm.size / channels
    val resultFrames = (frames.toLong() * toRate / fromRate).toInt()
    val result = ShortArray(resultFrames * channels)
    val step = fromRate.toDouble() / toRate
    for (frame in 0 until resultFrames) {
        val position = frame * step
        val left = position.toInt().coerceAtMost(frames - 1)
        val right = (left + 1).coerceAtMost(frames - 1)
        val share = position - left
        for (channel in 0 until channels) {
            val a = pcm[left * channels + channel]
            val b = pcm[right * channels + channel]
            result[frame * channels + channel] = (a + (b - a) * share).toInt().toShort()
        }
    }
    return result
}
