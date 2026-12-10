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
import com.vitorpamplona.amethyst.commons.model.MAX_THREAD_LINE_GAP_DP
import com.vitorpamplona.amethyst.commons.model.MIN_THREAD_LINE_GAP_DP
import com.vitorpamplona.amethyst.commons.model.ThreadLevelColor
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.ui.theme.DarkColorPalette
import com.vitorpamplona.amethyst.commons.ui.theme.LightColorPalette
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonRow
import com.vitorpamplona.amethyst.commons.ui.theme.lessImportantLink
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.amethyst.commons.ui.theme.replyLevelColors
import com.vitorpamplona.amethyst.commons.ui.theme.replyLevelStyle
import kotlinx.collections.immutable.toImmutableList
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
                val rendered = (0 until 7).map { i -> pixels.getColor(2 + i * REPLY_BAR_STEP_DP, 10) }
                assertEquals(7, rendered.toSet().size)
                rendered.forEachIndexed { i, actual ->
                    assertColorClose(expected[i].compositeOver(bg).toArgb(), actual)
                }
                // Level 8 repeats the 1st color identically, and level 9 does not exist.
                assertEquals(rendered[0], pixels.getColor(2 + 7 * REPLY_BAR_STEP_DP, 10))
                assertEquals(bg.toArgb(), pixels.getColor(2 + 8 * REPLY_BAR_STEP_DP, 10))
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
            assertColorClose(colors[1].compositeOver(bg).toArgb(), pixels.getColor(2 + REPLY_BAR_STEP_DP, 10))
            assertColorClose(colors[2].copy(alpha = 1f).compositeOver(bg).toArgb(), pixels.getColor(2 + 2 * REPLY_BAR_STEP_DP, 10))
        } finally {
            focusedScene.close()
        }

        // Depth 30 caps at MAX_REPLY_LEVEL_BARS (14), and RTL draws from the right edge.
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
                pixels.getColor(100 - (2 + lastCappedIdx * REPLY_BAR_STEP_DP), 10),
            )
            assertEquals(bg.toArgb(), pixels.getColor(100 - (2 + MAX_REPLY_LEVEL_BARS * REPLY_BAR_STEP_DP), 10))
        } finally {
            cappedRtlScene.close()
        }
    }

    @Test
    fun customGapMonochromeAndCustomColorsAreApplied() {
        val scheme = DarkColorPalette
        val bg = scheme.background
        val customGap = 6 // step = 2dp stroke + 6dp gap = 8dp
        val customOrder =
            listOf(
                ThreadLevelColor.RED,
                ThreadLevelColor.CYAN,
                ThreadLevelColor.GRAY,
                ThreadLevelColor.PINK,
                ThreadLevelColor.GREEN,
                ThreadLevelColor.BLUE,
                ThreadLevelColor.PURPLE,
            ).toImmutableList()

        // Custom colors + custom gap (also validates clamp at max gap).
        val coloredStyle = scheme.replyLevelStyle(colorsEnabled = true, gapDp = customGap, levelColors = customOrder)
        val coloredScene =
            ImageComposeScene(width = 100, height = 20, density = Density(1f)) {
                AmethystPreviewTheme(dark = true) {
                    Box(
                        Modifier
                            .size(100.dp, 20.dp)
                            .background(bg)
                            .drawReplyLevel(level = mutableIntStateOf(3), style = coloredStyle),
                    )
                }
            }
        try {
            val pixels = coloredScene.render(0).peekPixels() ?: error("no pixels")
            val step = 2 + customGap
            assertColorClose(coloredStyle.colors[0].compositeOver(bg).toArgb(), pixels.getColor(2, 10))
            assertColorClose(coloredStyle.colors[1].compositeOver(bg).toArgb(), pixels.getColor(2 + step, 10))
            assertColorClose(coloredStyle.colors[2].compositeOver(bg).toArgb(), pixels.getColor(2 + 2 * step, 10))
            // Mid-gap pixel stays background.
            assertEquals(bg.toArgb(), pixels.getColor(2 + 5, 10))
        } finally {
            coloredScene.close()
        }

        // Monochrome mode uses placeholderText + lessImportantLink on focused innermost bar.
        val monoStyle = scheme.replyLevelStyle(colorsEnabled = false, gapDp = MIN_THREAD_LINE_GAP_DP - 5, levelColors = customOrder)
        val monoScene =
            ImageComposeScene(width = 100, height = 20, density = Density(1f)) {
                AmethystPreviewTheme(dark = true) {
                    Box(
                        Modifier
                            .size(100.dp, 20.dp)
                            .background(bg)
                            .drawReplyLevel(level = mutableIntStateOf(2), style = monoStyle, isFocused = true),
                    )
                }
            }
        try {
            val pixels = monoScene.render(0).peekPixels() ?: error("no pixels")
            val clampedStep = 2 + MIN_THREAD_LINE_GAP_DP
            assertColorClose(scheme.placeholderText.compositeOver(bg).toArgb(), pixels.getColor(2, 10))
            assertColorClose(scheme.lessImportantLink.compositeOver(bg).toArgb(), pixels.getColor(2 + clampedStep, 10))
        } finally {
            monoScene.close()
        }

        // Clamped max check compiles and respects MAX_THREAD_LINE_GAP_DP.
        val overMaxStyle = scheme.replyLevelStyle(colorsEnabled = true, gapDp = MAX_THREAD_LINE_GAP_DP + 10, levelColors = customOrder)
        val overMaxScene =
            ImageComposeScene(width = 100, height = 20, density = Density(1f)) {
                AmethystPreviewTheme(dark = true) {
                    Box(
                        Modifier
                            .size(100.dp, 20.dp)
                            .background(bg)
                            .drawReplyLevel(level = mutableIntStateOf(2), style = overMaxStyle),
                    )
                }
            }
        try {
            val pixels = overMaxScene.render(0).peekPixels() ?: error("no pixels")
            val maxStep = 2 + MAX_THREAD_LINE_GAP_DP
            assertColorClose(overMaxStyle.colors[1].compositeOver(bg).toArgb(), pixels.getColor(2 + maxStep, 10))
        } finally {
            overMaxScene.close()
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
