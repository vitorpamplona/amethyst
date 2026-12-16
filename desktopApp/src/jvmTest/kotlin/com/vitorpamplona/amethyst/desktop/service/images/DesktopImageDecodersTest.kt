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
import com.vitorpamplona.amethyst.commons.service.image.AnimationDecoder
import com.vitorpamplona.amethyst.commons.service.image.ImageSignatures
import com.vitorpamplona.amethyst.commons.service.image.PixelDecoder
import com.vitorpamplona.amethyst.commons.service.image.PlatformPixelDecoder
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
 * The desktop's decoders for what Skia can't read, against small files: a lossless 16x8 picture,
 * red on the left half and blue on the right, as a JPEG XL bare codestream and container (libjxl's
 * `cjxl`) and as an AVIF (`avifenc --lossless`), and lossy gradients of 4096 (JPEG XL) and 2048
 * (AVIF) pixels square. And an animation cjxl made from a GIF of red for 0.1 s, green for 0.2 and
 * blue for 0.3: five frames of 100 ms (red, green, green, blue, blue), two of them a 1x1 patch over
 * the frame before, then a 1x1 layer of 0 ms, which libjxl shows as a sixth frame since a file's
 * last frame always shows. Each decoder runs only where the system has it.
 */
class DesktopImageDecodersTest {
    private fun bytes(name: String) = javaClass.getResourceAsStream("/images/$name")!!.use { it.readBytes() }

    private fun macImageIo(): PixelDecoder {
        assumeTrue("ImageIO is macOS only", PlatformInfo.isMacOS)
        return MacImageIoDecoder.load()
    }

    private fun libJxl(): PixelDecoder {
        val decoder = runCatching { LibJxlDecoder.load() }.getOrNull()
        assumeTrue("No libjxl installed", decoder != null)
        return decoder!!
    }

    private fun libJxlAnimations(): AnimationDecoder = libJxl() as LibJxlDecoder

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
        decoder: PixelDecoder,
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
    fun imageIoDecodesAvif() = assertRedLeftBlueRight(macImageIo(), "red-blue-16x8.avif")

    @Test
    fun libJxlDecodesTheBareCodestream() = assertRedLeftBlueRight(libJxl(), "red-blue-16x8.jxl")

    @Test
    fun libJxlDecodesTheContainer() = assertRedLeftBlueRight(libJxl(), "red-blue-16x8-container.jxl")

    /**
     * A lossy file in Display P3: libjxl hands it over in sRGB, as the picture is drawn. The green
     * stored as P3 (61, 190, 90) is sRGB (0, 193, 75), djxl's own conversion.
     */
    @Test
    fun libJxlConvertsAWideGamutFileToSrgb() {
        val pixels = assertNotNull(libJxl().decode(bytes("green-p3-lossy.jxl")))
        val i = 0
        val actual = (0 until 3).map { pixels.rgba[i + it].toInt() and 0xFF }
        assertTrue(actual.zip(listOf(0, 193, 75)).all { (a, e) -> abs(a - e) <= 2 }, "pixel is $actual, expected sRGB [0, 193, 75]")
    }

    @Test
    fun bothRejectATruncatedPng() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        if (PlatformInfo.isMacOS) assertNull(MacImageIoDecoder.load().decode(png))
        runCatching { LibJxlDecoder.load() }.getOrNull()?.let { assertNull(it.decode(png)) }
    }

    private fun decodeThroughCoil(
        factory: PlatformPixelDecoder.Factory,
        name: String,
        size: Int,
    ) = runBlocking {
        val file = File.createTempFile("image", ".bin").apply { writeBytes(bytes(name)) }
        try {
            val loader =
                ImageLoader
                    .Builder(PlatformContext.INSTANCE)
                    .components { add(factory) }
                    .memoryCache(null)
                    .diskCache(null)
                    .build()
            val result =
                loader.execute(
                    ImageRequest
                        .Builder(PlatformContext.INSTANCE)
                        .data(file)
                        .size(size, size)
                        .build(),
                )
            assertTrue(result is SuccessResult, "got $result")
            assertEquals(size, result.image.width)
            assertEquals(size, result.image.height)
        } finally {
            file.delete()
        }
    }

    @Test
    fun coilDecodesJxlAtTheSizeAsked() {
        val decoder = DesktopImageDecoders.jxl
        assumeTrue("No JPEG XL decoder on this system", decoder != null)
        decodeThroughCoil(PlatformPixelDecoder.Factory(ImageSignatures::isJxl) { decoder }, "gradient-4096.jxl", 512)
    }

    @Test
    fun coilDecodesAvifAtTheSizeAsked() {
        val decoder = DesktopImageDecoders.avif
        assumeTrue("No AVIF decoder on this system", decoder != null)
        decodeThroughCoil(PlatformPixelDecoder.Factory(ImageSignatures::isAvif) { decoder }, "gradient-2048.avif", 512)
    }

    @Test
    fun libJxlDecodesTheLargeGradient() {
        val pixels = assertNotNull(libJxl().decode(bytes("gradient-4096.jxl")))
        assertEquals(4096, pixels.width)
        assertEquals(4096, pixels.height)
    }

    private val red = listOf(255, 0, 0, 255)
    private val green = listOf(0, 255, 0, 255)
    private val blue = listOf(0, 0, 255, 255)

    private fun assertPlaysRedGreenBlue(file: String) {
        val frames = assertNotNull(libJxlAnimations().open(bytes(file)))
        frames.use {
            assertEquals(16, it.width)
            assertEquals(8, it.height)
            assertEquals(6, it.frameCount)
            assertEquals(listOf(100, 100, 100, 100, 100, 0), (0 until 6).map(it::durationMs))
            val expected = listOf(red, green, green, blue, blue, blue)
            for (frame in 0 until 6) {
                val pixels = assertNotNull(it.frame(frame), "frame $frame")
                // The corner the 1x1 patches touch, and the opposite one.
                assertRgba(pixels, 15, 7, expected[frame])
                assertRgba(pixels, 0, 0, expected[frame])
            }
            // Loops back to the start, then jumps ahead.
            assertRgba(assertNotNull(it.frame(0)), 15, 7, red)
            assertRgba(assertNotNull(it.frame(3)), 15, 7, blue)
            assertRgba(assertNotNull(it.frame(4)), 15, 7, blue)
            assertRgba(assertNotNull(it.frame(1)), 15, 7, green)
            assertNull(it.frame(6))
        }
    }

    @Test
    fun libJxlPlaysAnAnimation() = assertPlaysRedGreenBlue("red-green-blue-animation.jxl")

    @Test
    fun libJxlPlaysAnAnimationInAContainer() = assertPlaysRedGreenBlue("red-green-blue-animation-container.jxl")

    @Test
    fun libJxlLeavesAStillToTheStillDecoder() {
        assertNull(libJxlAnimations().open(bytes("red-blue-16x8.jxl")))
        assertNull(libJxlAnimations().open(bytes("red-blue-16x8.avif")))
    }
}
