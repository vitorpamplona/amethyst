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

import androidx.compose.foundation.layout.size
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.ui.components.animated.AnimatedGifImage
import com.vitorpamplona.amethyst.commons.ui.components.animated.AnimatedImageFetcher
import org.jetbrains.skia.Bitmap
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The animated-image card on the desktop, with the app's own decoders installed: an animated JPEG
 * XL (red, green, then blue) plays through libjxl, every colour on screen in turn and back to red.
 */
class AnimatedJxlRenderTest {
    private val files =
        object : AnimatedImageFetcher {
            override fun readLocal(url: String): ByteArray? = File(url).takeIf { it.isFile }?.readBytes()

            override fun mayCacheOnDisk(url: String): Boolean = false

            override suspend fun download(url: String): ByteArray? = null
        }

    @Test
    fun anAnimatedJxlPlaysInTheCard() {
        assumeTrue("No libjxl installed", runCatching { LibJxlDecoder.load() }.isSuccess)
        DesktopImageDecoders.installAnimationDecoders()

        val file = File.createTempFile("animation", ".jxl").apply { deleteOnExit() }
        file.writeBytes(assertNotNull(javaClass.getResourceAsStream("/images/red-green-blue-animation.jxl")).use { it.readBytes() })

        val scene =
            ImageComposeScene(16, 8, Density(1f)) {
                AnimatedGifImage(url = file.path, local = true, fetcher = files, modifier = Modifier.size(16.dp, 8.dp))
            }
        // The colours seen, in order, each once per run of frames.
        val seen = mutableListOf<Int>()
        val deadline = System.currentTimeMillis() + 10_000
        while (seen.size < 4 && System.currentTimeMillis() < deadline) {
            val color = named(Bitmap.makeFromImage(scene.render(System.nanoTime())).getColor(0, 0))
            if (color != null && seen.lastOrNull() != color) seen += color
            Thread.sleep(10)
        }
        scene.close()
        assertEquals(listOf(RED, GREEN, BLUE, RED), seen)
    }

    /** Which of the three [argb] is, give or take the step libjxl's sRGB conversion rounds off (FE0000 for red). */
    private fun named(argb: Int): Int? =
        listOf(RED, GREEN, BLUE).firstOrNull { color ->
            listOf(24, 16, 8, 0).all { shift -> abs((color ushr shift and 0xFF) - (argb ushr shift and 0xFF)) <= 2 }
        }

    private companion object {
        const val RED = 0xFFFF0000.toInt()
        const val GREEN = 0xFF00FF00.toInt()
        const val BLUE = 0xFF0000FF.toInt()
    }
}
