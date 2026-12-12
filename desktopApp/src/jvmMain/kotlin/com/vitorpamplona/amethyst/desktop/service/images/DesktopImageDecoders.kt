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
package com.vitorpamplona.amethyst.desktop.service.images

import com.vitorpamplona.amethyst.commons.service.image.ImageSignatures
import com.vitorpamplona.amethyst.commons.service.image.PixelDecoder
import com.vitorpamplona.amethyst.commons.service.image.PlatformAnimationDecoders
import com.vitorpamplona.amethyst.desktop.platform.PlatformInfo
import com.vitorpamplona.quartz.utils.Log

/**
 * The decoders this computer has for what Skia can't read, tried in order. The desktop ships none
 * of its own, so where none exists a file fails as any unreadable image does.
 *
 * - JPEG XL: a system libjxl (most Linux desktops have one; Homebrew's on a Mac), then macOS's
 *   ImageIO (macOS 14+). libjxl first: on its thread pool it decoded a 1538x2175 photo in 20-28 ms
 *   on an M-series Mac, where ImageIO took 44-70 ms.
 * - AVIF: macOS's ImageIO (macOS 13+). Linux and Windows have no AVIF decoder here.
 * - Animated JPEG XL: libjxl, for the animated-image player ([installAnimationDecoders]). Without
 *   it an animation shows its first frame.
 *
 * Each list loads at its first file, on the thread Coil asks from (never the main one).
 */
internal object DesktopImageDecoders {
    private const val TAG = "DesktopImageDecoders"

    private val macImageIo: PixelDecoder? by lazy {
        if (PlatformInfo.isMacOS) loadOrNull("ImageIO") { MacImageIoDecoder.load() } else null
    }

    private val libJxl: LibJxlDecoder? by lazy { loadOrNull("libjxl") { LibJxlDecoder.load() } }

    val jxl: PixelDecoder? by lazy { firstThatDecodes(listOfNotNull(libJxl, macImageIo)) }

    val avif: PixelDecoder? by lazy { macImageIo }

    private val animationDecoders by lazy {
        PlatformAnimationDecoders.install(ImageSignatures::isJxl) { libJxl }
    }

    /** Hands the animated-image player the decoders above that play animations; once, however often it's called. */
    fun installAnimationDecoders() = animationDecoders

    private fun firstThatDecodes(decoders: List<PixelDecoder>): PixelDecoder? =
        when (decoders.size) {
            0 -> null
            1 -> decoders.single()
            else -> PixelDecoder { bytes -> decoders.firstNotNullOfOrNull { it.decode(bytes) } }
        }

    private fun <T : PixelDecoder> loadOrNull(
        name: String,
        load: () -> T,
    ): T? =
        try {
            load().also { Log.d(TAG) { "Decoding through $name" } }
        } catch (e: Throwable) {
            // UnsatisfiedLinkError is an Error: a missing library must not take the image loader down.
            Log.d(TAG) { "No $name: ${e.message}" }
            null
        }
}
