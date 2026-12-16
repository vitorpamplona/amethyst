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
package com.vitorpamplona.amethyst.commons.ui.components.animated

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.unit.IntSize
import com.vitorpamplona.amethyst.commons.service.image.AnimationFrames
import com.vitorpamplona.amethyst.commons.service.image.PlatformAnimationDecoders
import com.vitorpamplona.amethyst.commons.service.image.RgbaPixels
import org.jetbrains.skia.Bitmap
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The player on a platform's animation decoder (desktop JPEG XL), here a fake one for files that
 * start with [MAGIC]: two 4x2 frames, opaque red for 70 ms, then half-transparent green for 0 ms,
 * handed over unpremultiplied as libjxl gives them.
 */
class PlatformAnimationPlayerTest {
    private class FakeFrames : AnimationFrames {
        val asked = mutableListOf<Int>()
        var closed = false

        override val width = 4
        override val height = 2
        override val frameCount = 2

        override fun durationMs(frame: Int) = if (frame == 0) 70 else 0

        override fun frame(index: Int): RgbaPixels {
            asked += index
            val pixel = if (index == 0) byteArrayOf(-1, 0, 0, -1) else byteArrayOf(0, -1, 0, 128.toByte())
            return RgbaPixels(width, height, ByteArray(width * height * 4) { pixel[it % 4] }, premultiplied = false)
        }

        override fun close() {
            closed = true
        }
    }

    private companion object {
        val MAGIC = "FAKEANIM".encodeToByteArray()
        var opened: FakeFrames? = null

        init {
            PlatformAnimationDecoders.install({ it.size >= MAGIC.size && it.copyOf(MAGIC.size).contentEquals(MAGIC) }) {
                { bytes -> if (bytes.size > MAGIC.size) FakeFrames().also { opened = it } else null }
            }
        }
    }

    private fun assertArgb(
        expected: Long,
        actual: Int,
    ) {
        val e = expected.toInt()
        val near = listOf(24, 16, 8, 0).all { shift -> abs((e ushr shift and 0xFF) - (actual ushr shift and 0xFF)) <= 1 }
        assertTrue(near, "got ${actual.toUInt().toString(16)}, expected ${expected.toString(16)}")
    }

    private fun Bitmap.at00() = getColor(0, 0)

    @Test
    fun playsThePlatformsFramesInTheirOwnTime() {
        GifPlayer(MAGIC + 1).use { player ->
            val frames = assertNotNull(opened)
            assertEquals(4, player.width)
            assertEquals(2, player.height)
            assertEquals(2, player.frameCount)
            assertEquals(70, player.duration(0))
            // Raised to the player's floor, as a GIF's would be.
            assertEquals(20, player.duration(1))

            assertArgb(0xFFFF0000, player.decode(0).asSkiaBitmap().at00())
            // Premultiplied into the buffer, the same colour read back.
            assertArgb(0x8000FF00, player.decode(1).asSkiaBitmap().at00())
            assertArgb(0xFFFF0000, player.decode(0).asSkiaBitmap().at00())
            assertEquals(listOf(0, 1, 0), frames.asked)

            val scaled = player.decodeScaled(1, FramePlan(IntSize(8, 4)))
            assertEquals(IntSize(8, 4), IntSize(scaled.width, scaled.height))
            assertArgb(0x8000FF00, Bitmap.makeFromImage(scaled).at00())
        }
        assertTrue(assertNotNull(opened).closed, "the player closes the platform's decoder")
    }

    @Test
    fun aFormatWhoseDecoderDoesntLoadIsNotHandled() {
        val missing = "NOLIBANIM".encodeToByteArray()
        PlatformAnimationDecoders.install({ it.size >= missing.size && it.copyOf(missing.size).contentEquals(missing) }) { null }
        assertFalse(PlatformAnimationDecoders.handles(missing + 1))
        assertTrue(PlatformAnimationDecoders.handles(MAGIC + 1))
    }

    @Test
    fun aFileTheInstalledDecoderCantReadFailsInsteadOfGoingToSkia() {
        assertFailsWith<IllegalArgumentException> { GifPlayer(MAGIC) }
    }
}
