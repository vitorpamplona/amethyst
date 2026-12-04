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

import coil3.PlatformContext
import coil3.decode.ImageSource
import coil3.request.Options
import coil3.size.Precision
import coil3.size.Size
import com.vitorpamplona.amethyst.commons.ui.components.animated.GifPlayer
import kotlinx.coroutines.test.runTest
import okio.Buffer
import okio.FileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.measureTime

/**
 * Tiny files that declare enormous pictures: a 36-byte WebP of 16383 x 16383 (a gigabyte of
 * pixels), an 85-byte GIF and a 107 KB PNG of 30000 x 30000. Every Skia decode path (desktop and
 * iOS) reads the header first and refuses them before allocating anything.
 */
class SkiaDecodeBombTest {
    private fun bomb(name: String): ByteArray = checkNotNull(javaClass.getResourceAsStream("/bombs/$name")).use { it.readBytes() }

    private fun source(bytes: ByteArray) = ImageSource(Buffer().write(bytes), FileSystem.SYSTEM)

    private val options =
        Options(
            context = PlatformContext.INSTANCE,
            size = Size(100, 100),
            precision = Precision.INEXACT,
        )

    @Test
    fun webpBombIsRefusedByTheStillDecoder() =
        runTest {
            val took =
                measureTime {
                    val e = assertFailsWith<ImageTooLargeException> { SkiaDownsamplingDecoder(source(bomb("webp-16383.webp")), options).decode() }
                    assertEquals(16383, e.width)
                }
            // Refused from the header: no gigabyte decode happened first.
            assertTrue(took.inWholeSeconds < 5, "took $took")
        }

    @Test
    fun pngBombIsRefusedByTheStillDecoder() =
        runTest {
            assertFailsWith<ImageTooLargeException> { SkiaDownsamplingDecoder(source(bomb("png-30000.png")), options).decode() }
        }

    @Test
    fun gifBombIsRefusedByTheGifDecoder() =
        runTest {
            assertFailsWith<ImageTooLargeException> { SkiaGifDecoder(source(bomb("gif-30000.gif")), options).decode() }
        }

    @Test
    fun gifBombIsRefusedByThePlayer() {
        assertFailsWith<ImageTooLargeException> { GifPlayer(bomb("gif-30000.gif")) }
    }

    @Test
    fun ordinaryPicturesStillDecode() {
        checkDecodable(8000, 6000)
        assertFailsWith<ImageTooLargeException> { checkDecodable(8000, 7000) }
        assertFailsWith<ImageTooLargeException> { checkDecodable(5000, 5000, MAX_ANIMATION_PIXELS) }
    }
}
