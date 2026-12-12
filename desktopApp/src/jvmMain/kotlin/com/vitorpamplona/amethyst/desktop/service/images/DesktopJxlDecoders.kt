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

import com.vitorpamplona.amethyst.commons.service.image.JxlPixelDecoder
import com.vitorpamplona.amethyst.commons.service.image.RgbaPixels
import com.vitorpamplona.amethyst.desktop.platform.PlatformInfo
import com.vitorpamplona.quartz.utils.Log

/**
 * The JPEG XL decoders this computer has, tried in order: macOS's ImageIO (macOS 14+), then a
 * system libjxl. The desktop ships no decoder of its own, so where neither exists (Windows, a Linux
 * without libjxl) this is null and a `.jxl` fails as any unreadable image does.
 */
internal object DesktopJxlDecoders {
    private const val TAG = "DesktopJxlDecoders"

    val available: JxlPixelDecoder? by lazy {
        val decoders =
            listOfNotNull(
                if (PlatformInfo.isMacOS) loadOrNull("ImageIO") { MacImageIoJxlDecoder.load() } else null,
                loadOrNull("libjxl") { LibJxlDecoder.load() },
            )
        when (decoders.size) {
            0 -> null
            1 -> decoders.single()
            else -> FirstThatDecodes(decoders)
        }
    }

    private fun loadOrNull(
        name: String,
        load: () -> JxlPixelDecoder,
    ): JxlPixelDecoder? =
        try {
            load().also { Log.d(TAG) { "JPEG XL through $name" } }
        } catch (e: Throwable) {
            // UnsatisfiedLinkError is an Error: a missing library must not take the image loader down.
            Log.d(TAG) { "No JPEG XL through $name: ${e.message}" }
            null
        }

    private class FirstThatDecodes(
        private val decoders: List<JxlPixelDecoder>,
    ) : JxlPixelDecoder {
        override fun decode(bytes: ByteArray): RgbaPixels? = decoders.firstNotNullOfOrNull { it.decode(bytes) }
    }
}
