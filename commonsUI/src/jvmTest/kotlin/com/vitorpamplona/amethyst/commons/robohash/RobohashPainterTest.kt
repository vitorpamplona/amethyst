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
package com.vitorpamplona.amethyst.commons.robohash

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** [RobohashPainter] replaces Compose's vector painter, so a robot has to look the same through both. */
class RobohashPainterTest {
    private fun pixels(painter: @Composable (String) -> Painter): IntArray {
        val scene =
            ImageComposeScene(WIDTH, HEIGHT, Density(1.5f)) {
                Row {
                    robots.forEach { Image(painter(it), null, Modifier.size(if (it == robots.last()) 99.dp else 55.dp)) }
                }
            }
        return try {
            scene
                .render()
                .toComposeImageBitmap()
                .toPixelMap()
                .buffer
        } finally {
            scene.close()
        }
    }

    @Test
    fun aRobotLooksAsTheVectorPainterDrawsIt() {
        val compose = pixels { rememberVectorPainter(CachedRobohash.get(it, true)) }
        val ours = pixels { rememberRobohashPainter(it) }
        // Drawn from the shared bitmaps the second time.
        val again = pixels { rememberRobohashPainter(it) }

        assertTrue(compose.toSet().size > 100, "nothing was drawn")
        val off =
            compose.indices.maxOf { i ->
                (0..24 step 8).maxOf { abs((compose[i] ushr it and 0xff) - (ours[i] ushr it and 0xff)) }
            }
        // 82.5 px avatars land between pixels, where the two may round an edge differently by a shade.
        assertTrue(off <= 2, "a channel is off by $off")
        assertEquals(ours.toList(), again.toList())
    }

    private companion object {
        const val WIDTH = 1500
        const val HEIGHT = 160

        /** Bytes 6 to 10 pick the body, face, eyes, mouth and accessory: ten robots use every part. */
        val robots = List(10) { n -> "a1b2c3d4e5f6" + "0$n".repeat(5) + "00".repeat(21) }
    }
}
