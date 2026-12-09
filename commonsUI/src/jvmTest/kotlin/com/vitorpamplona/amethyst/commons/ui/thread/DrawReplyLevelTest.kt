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
package com.vitorpamplona.amethyst.commons.ui.thread

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.ui.theme.DarkColorPalette
import com.vitorpamplona.amethyst.commons.ui.theme.LightColorPalette
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonRow
import com.vitorpamplona.amethyst.commons.ui.theme.replyLevelColors
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DrawReplyLevelTest {
    private fun assertColorClose(
        expectedArgb: Int,
        actualArgb: Int,
    ) {
        for (shift in intArrayOf(24, 16, 8, 0)) {
            val e = (expectedArgb ushr shift) and 0xFF
            val a = (actualArgb ushr shift) and 0xFF
            assertTrue(abs(e - a) <= 1, "channel shift=$shift expected=$e actual=$a")
        }
    }

    @Test
    fun paletteHasSevenDistinctColorsPerThemeAndWrapsAtEighthLevel() {
        val dark = DarkColorPalette.replyLevelColors
        val light = LightColorPalette.replyLevelColors
        assertEquals(7, dark.size)
        assertEquals(7, light.size)
        assertEquals(7, dark.toSet().size)
        assertEquals(7, light.toSet().size)

        listOf(true, false).forEach { isDark ->
            val scheme = if (isDark) DarkColorPalette else LightColorPalette
            val expected = scheme.replyLevelColors
            val bg = scheme.background
            val scene =
                ImageComposeScene(width = 100, height = 20, density = Density(1f)) {
                    AmethystPreviewTheme(dark = isDark) {
                        Box(
                            Modifier
                                .size(100.dp, 20.dp)
                                .background(bg)
                                .drawReplyLevel(level = 8, colors = MaterialTheme.colorScheme.replyLevelColors),
                        )
                    }
                }
            try {
                val pixels = scene.render(0).peekPixels() ?: error("no pixels")
                val rendered = (0 until 7).map { i -> pixels.getColor(2 + i * 3, 10) }
                assertEquals(7, rendered.toSet().size)
                rendered.forEachIndexed { i, actual ->
                    assertColorClose(expected[i].compositeOver(bg).toArgb(), actual)
                }
                // Level 8 repeats the 1st color identically, and level 9 does not exist.
                assertEquals(rendered[0], pixels.getColor(2 + 7 * 3, 10))
                assertEquals(bg.toArgb(), pixels.getColor(2 + 8 * 3, 10))
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun focusedInnermostBarUsesFullOpacityAndCapsDeepThreadsAndSupportsRtl() {
        val scheme = DarkColorPalette
        val bg = scheme.background
        val colors = scheme.replyLevelColors

        // Focused level 3 via State<Int>: bar 0 & 1 dimmed, bar 2 full opacity.
        val focusedScene =
            ImageComposeScene(width = 100, height = 20, density = Density(1f)) {
                AmethystPreviewTheme(dark = true) {
                    Box(
                        Modifier
                            .size(100.dp, 20.dp)
                            .background(bg)
                            .drawReplyLevel(
                                level = mutableIntStateOf(3),
                                colors = MaterialTheme.colorScheme.replyLevelColors,
                                isFocused = true,
                            ),
                    )
                }
            }
        try {
            val pixels = focusedScene.render(0).peekPixels() ?: error("no pixels")
            assertColorClose(colors[0].compositeOver(bg).toArgb(), pixels.getColor(2, 10))
            assertColorClose(colors[1].compositeOver(bg).toArgb(), pixels.getColor(5, 10))
            assertColorClose(colors[2].copy(alpha = 1f).compositeOver(bg).toArgb(), pixels.getColor(8, 10))
        } finally {
            focusedScene.close()
        }

        // Depth 30 caps at MAX_REPLY_LEVEL_BARS (21), and RTL draws from the right edge.
        val cappedRtlScene =
            ImageComposeScene(width = 100, height = 20, density = Density(1f)) {
                AmethystPreviewTheme(dark = true) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Box(
                            Modifier
                                .size(100.dp, 20.dp)
                                .background(bg)
                                .drawReplyLevel(
                                    level = 30,
                                    colors = MaterialTheme.colorScheme.replyLevelColors,
                                ),
                        )
                    }
                }
            }
        try {
            val pixels = cappedRtlScene.render(0).peekPixels() ?: error("no pixels")
            assertColorClose(colors[0].compositeOver(bg).toArgb(), pixels.getColor(100 - 2, 10))
            val lastCappedIdx = MAX_REPLY_LEVEL_BARS - 1
            assertColorClose(
                colors[lastCappedIdx % colors.size].compositeOver(bg).toArgb(),
                pixels.getColor(100 - (2 + lastCappedIdx * 3), 10),
            )
            assertEquals(bg.toArgb(), pixels.getColor(100 - (2 + MAX_REPLY_LEVEL_BARS * 3), 10))
        } finally {
            cappedRtlScene.close()
        }
    }

    @Test
    fun renderComparisonPreview() {
        val outDir = File("build/reply-levels").apply { mkdirs() }
        val scene =
            ImageComposeScene(width = 760, height = 420, density = Density(2f)) {
                ThemeComparisonRow {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        Column(Modifier.fillMaxWidth()) {
                            for (depth in 0..9) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(20.dp)
                                        .drawReplyLevel(
                                            level = depth,
                                            colors = MaterialTheme.colorScheme.replyLevelColors,
                                            isFocused = depth == 4,
                                        ).padding(horizontal = 8.dp),
                                ) {
                                    Text(
                                        text = if (depth == 4) "Depth $depth (focused)" else "Depth $depth",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        try {
            val image = scene.render(0)
            val png = image.encodeToData(EncodedImageFormat.PNG) ?: error("could not encode")
            File(outDir, "reply-levels.png").writeBytes(png.bytes)
        } finally {
            scene.close()
        }
    }
}
