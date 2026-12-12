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

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.vitorpamplona.amethyst.commons.service.image.JxlPixelDecoder
import com.vitorpamplona.amethyst.commons.service.image.PlatformJxlDecoder
import com.vitorpamplona.amethyst.commons.service.image.RgbaPixels
import com.vitorpamplona.amethyst.desktop.platform.PlatformInfo
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The desktop's JPEG XL decoders against small files made with libjxl's `cjxl`: a lossless 16x8
 * picture, red on the left half and blue on the right, as a bare codestream and in the container,
 * and a 4096x4096 lossy gradient. Each decoder runs only where the system has it.
 */
class DesktopJxlDecodersTest {
    private fun bytes(name: String) = javaClass.getResourceAsStream("/jxl/$name")!!.use { it.readBytes() }

    private fun macImageIo(): JxlPixelDecoder {
        assumeTrue("ImageIO is macOS only", PlatformInfo.isMacOS)
        return MacImageIoJxlDecoder.load()
    }

    private fun libJxl(): JxlPixelDecoder {
        val decoder = runCatching { LibJxlDecoder.load() }.getOrNull()
        assumeTrue("No libjxl installed", decoder != null)
        return decoder!!
    }

    private fun assertRgba(
        pixels: RgbaPixels,
        x: Int,
        y: Int,
        expected: List<Int>,
    ) {
        val i = (y * pixels.width + x) * 4
        val actual = (0 until 4).map { pixels.rgba[i + it].toInt() and 0xFF }
        assertTrue(actual.zip(expected).all { (a, e) -> abs(a - e) <= 1 }, "pixel ($x, $y) is $actual, expected $expected")
    }

    private fun assertRedLeftBlueRight(
        decoder: JxlPixelDecoder,
        file: String,
    ) {
        val pixels = assertNotNull(decoder.decode(bytes(file)))
        assertEquals(16, pixels.width)
        assertEquals(8, pixels.height)
        assertRgba(pixels, 0, 0, listOf(255, 0, 0, 255))
        assertRgba(pixels, 7, 7, listOf(255, 0, 0, 255))
        assertRgba(pixels, 8, 0, listOf(0, 0, 255, 255))
        assertRgba(pixels, 15, 7, listOf(0, 0, 255, 255))
    }

    @Test
    fun imageIoDecodesTheBareCodestream() = assertRedLeftBlueRight(macImageIo(), "red-blue-16x8.jxl")

    @Test
    fun imageIoDecodesTheContainer() = assertRedLeftBlueRight(macImageIo(), "red-blue-16x8-container.jxl")

    @Test
    fun libJxlDecodesTheBareCodestream() = assertRedLeftBlueRight(libJxl(), "red-blue-16x8.jxl")

    @Test
    fun libJxlDecodesTheContainer() = assertRedLeftBlueRight(libJxl(), "red-blue-16x8-container.jxl")

    @Test
    fun bothRejectWhatIsNotJpegXl() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        if (PlatformInfo.isMacOS) assertNull(MacImageIoJxlDecoder.load().decode(png))
        runCatching { LibJxlDecoder.load() }.getOrNull()?.let { assertNull(it.decode(png)) }
    }

    @Test
    fun coilDecodesThroughItAtTheSizeAsked() =
        runBlocking {
            val decoder = DesktopJxlDecoders.available
            assumeTrue("No JPEG XL decoder on this system", decoder != null)
            val file = File.createTempFile("gradient", ".bin").apply { writeBytes(bytes("gradient-4096.jxl")) }
            try {
                val loader =
                    ImageLoader
                        .Builder(PlatformContext.INSTANCE)
                        .components { add(PlatformJxlDecoder.Factory { decoder }) }
                        .memoryCache(null)
                        .diskCache(null)
                        .build()
                val result =
                    loader.execute(
                        ImageRequest
                            .Builder(PlatformContext.INSTANCE)
                            .data(file)
                            .size(512, 512)
                            .build(),
                    )
                assertTrue(result is SuccessResult, "got $result")
                assertEquals(512, result.image.width)
                assertEquals(512, result.image.height)
            } finally {
                file.delete()
            }
        }
}
