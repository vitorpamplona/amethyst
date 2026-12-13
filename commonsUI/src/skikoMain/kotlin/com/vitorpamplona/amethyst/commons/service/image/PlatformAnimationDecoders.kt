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
package com.vitorpamplona.amethyst.commons.service.image

import kotlin.concurrent.Volatile

/**
 * An animation a platform decoder opened: [frameCount] frames of [width] x [height], each shown
 * for [durationMs]. Frames are asked for in order, back to 0 after the last, from one thread at a
 * time (never the main one), and the player closes it when it stops.
 */
interface AnimationFrames : AutoCloseable {
    val width: Int
    val height: Int
    val frameCount: Int

    fun durationMs(frame: Int): Int

    /** The whole picture at [frame], composited over the frames before it, upright and in sRGB; null when the file breaks there. */
    fun frame(index: Int): RgbaPixels?
}

/** Opens the animation in a file, or null when it can't read it. */
fun interface AnimationDecoder {
    fun open(bytes: ByteArray): AnimationFrames?
}

/**
 * The animation decoders the platform has for formats Skia's codec can't play (JPEG XL), which the
 * animated-image player tries before Skia. A shim installs them at startup; [decoder] is asked for
 * at the first file [matches] takes, off the main thread, so a native library loads only when needed.
 */
object PlatformAnimationDecoders {
    private class Entry(
        val matches: (ByteArray) -> Boolean,
        val decoder: () -> AnimationDecoder?,
    )

    @Volatile
    private var entries: List<Entry> = emptyList()

    fun install(
        matches: (ByteArray) -> Boolean,
        decoder: () -> AnimationDecoder?,
    ) {
        entries = entries + Entry(matches, decoder)
    }

    /**
     * True when a decoder for [bytes]' format is installed and loads (a desktop without libjxl
     * has none), so a file nothing here can play stays a still. Loads it at the first match: call
     * off the main thread.
     */
    fun handles(bytes: ByteArray): Boolean = entries.any { it.matches(bytes) && it.decoder() != null }

    /** The animation in [bytes], by the first installed decoder for its format; null if none reads it. */
    fun open(bytes: ByteArray): AnimationFrames? =
        entries
            .firstOrNull { it.matches(bytes) }
            ?.decoder
            ?.invoke()
            ?.open(bytes)
}
