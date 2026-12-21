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
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.AccentColorType
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_LEVEL_COLORS
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_LINE_GAP_DP
import com.vitorpamplona.amethyst.commons.model.MAX_THREAD_LINE_GAP_DP
import com.vitorpamplona.amethyst.commons.model.ThreadLevelColor
import com.vitorpamplona.amethyst.commons.ui.screen.DisplaySettings
import com.vitorpamplona.amethyst.commons.ui.screen.LocalDisplaySettings
import com.vitorpamplona.amethyst.commons.ui.screen.rememberReplyLevelStyle
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.ui.theme.DarkColorPalette
import com.vitorpamplona.amethyst.commons.ui.theme.LightColorPalette
import com.vitorpamplona.amethyst.commons.ui.theme.amethystDarkColors
import com.vitorpamplona.amethyst.commons.ui.theme.lessImportantLink
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.amethyst.commons.ui.theme.replyLevelStyle
import kotlinx.collections.immutable.toImmutableList
import org.jetbrains.skia.Bitmap
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class DrawReplyLevelTest {
    private val defaultPalette = DEFAULT_THREAD_LEVEL_COLORS.toImmutableList()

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

    private fun renderBitmap(
        width: Int = 100,
        height: Int = 20,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        content: @Composable () -> Unit,
    ): Bitmap {
        val scene =
            ImageComposeScene(width = width, height = height, density = Density(1f)) {
                CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                    content()
                }
            }
        return try {
            val image = scene.render(0)
            Bitmap().apply {
                allocPixels(image.imageInfo)
                assertTrue(image.readPixels(this))
            }
        } finally {
            scene.close()
        }
    }

    @Test
    fun coloredBarsCycleSevenDistinctColorsAcrossThemes() {
        val step = 2 + DEFAULT_THREAD_LINE_GAP_DP
        listOf(true, false).forEach { isDark ->
            val scheme = if (isDark) DarkColorPalette else LightColorPalette
            val bg = scheme.background
            val style = scheme.replyLevelStyle(colorsEnabled = true, gapDp = DEFAULT_THREAD_LINE_GAP_DP, levelColors = defaultPalette)

            assertEquals(7, style.colors.size)
            assertEquals(7, style.colors.toSet().size)

            val bitmap =
                renderBitmap {
                    AmethystPreviewTheme(dark = isDark) {
                        Box(Modifier.size(100.dp, 20.dp).background(bg).drawReplyLevel(level = 8, style = style))
                    }
                }
            val rendered = (0 until 7).map { i -> bitmap.getColor(2 + i * step, 10) }
            assertEquals(7, rendered.toSet().size)
            rendered.forEachIndexed { i, actual ->
                assertColorClose(style.colors[i].compositeOver(bg).toArgb(), actual)
            }
            // Level 8 repeats bar 0 identically; slot 9 stays background.
            assertEquals(rendered[0], bitmap.getColor(2 + 7 * step, 10))
            assertEquals(bg.toArgb(), bitmap.getColor(2 + 8 * step, 10))
        }
    }

    @Test
    fun focusedColoredRowDimsAncestorsAndKeepsFocusedBarOpaque() {
        val scheme = DarkColorPalette
        val bg = scheme.background
        val step = 2 + DEFAULT_THREAD_LINE_GAP_DP
        val style = scheme.replyLevelStyle(colorsEnabled = true, gapDp = DEFAULT_THREAD_LINE_GAP_DP, levelColors = defaultPalette)

        val bitmap =
            renderBitmap {
                AmethystPreviewTheme(dark = true) {
                    Box(
                        Modifier
                            .size(100.dp, 20.dp)
                            .background(bg)
                            .drawReplyLevel(level = mutableIntStateOf(3), style = style, isFocused = true),
                    )
                }
            }
        assertColorClose(
            style.colors[0]
                .copy(alpha = style.colors[0].alpha * 0.45f)
                .compositeOver(bg)
                .toArgb(),
            bitmap.getColor(2, 10),
        )
        assertColorClose(
            style.colors[1]
                .copy(alpha = style.colors[1].alpha * 0.45f)
                .compositeOver(bg)
                .toArgb(),
            bitmap.getColor(2 + step, 10),
        )
        assertColorClose(
            style.colors[2]
                .copy(alpha = 1f)
                .compositeOver(bg)
                .toArgb(),
            bitmap.getColor(2 + 2 * step, 10),
        )
    }

    @Test
    fun deepThreadsRespect72DpWidthBudgetAtDefaultAndMaxGap() {
        val scheme = DarkColorPalette
        val bg = scheme.background

        // At gap=3 (step=5dp): (72 - 2) / 5 = 14 bars fit inside the 72dp budget.
        val defaultStyle = scheme.replyLevelStyle(colorsEnabled = true, gapDp = DEFAULT_THREAD_LINE_GAP_DP, levelColors = defaultPalette)
        val defaultBitmap =
            renderBitmap(width = 120) {
                AmethystPreviewTheme(dark = true) {
                    Box(Modifier.size(120.dp, 20.dp).background(bg).drawReplyLevel(level = 30, style = defaultStyle))
                }
            }
        assertColorClose(defaultStyle.colors[13 % 7].compositeOver(bg).toArgb(), defaultBitmap.getColor(2 + 13 * 5, 10))
        assertEquals(bg.toArgb(), defaultBitmap.getColor(2 + 14 * 5, 10))

        // At gap=8 (step=10dp): (72 - 2) / 10 = 7 bars fit inside the same 72dp budget.
        val wideStyle = scheme.replyLevelStyle(colorsEnabled = true, gapDp = MAX_THREAD_LINE_GAP_DP, levelColors = defaultPalette)
        val wideBitmap =
            renderBitmap(width = 120) {
                AmethystPreviewTheme(dark = true) {
                    Box(Modifier.size(120.dp, 20.dp).background(bg).drawReplyLevel(level = 30, style = wideStyle))
                }
            }
        assertColorClose(wideStyle.colors[6].compositeOver(bg).toArgb(), wideBitmap.getColor(2 + 6 * 10, 10))
        assertEquals(bg.toArgb(), wideBitmap.getColor(2 + 7 * 10, 10))
    }

    @Test
    fun rtlLayoutDrawsBarsFromRightEdge() {
        val scheme = DarkColorPalette
        val bg = scheme.background
        val step = 2 + DEFAULT_THREAD_LINE_GAP_DP
        val style = scheme.replyLevelStyle(colorsEnabled = true, gapDp = DEFAULT_THREAD_LINE_GAP_DP, levelColors = defaultPalette)

        val bitmap =
            renderBitmap(width = 100, layoutDirection = LayoutDirection.Rtl) {
                AmethystPreviewTheme(dark = true) {
                    Box(Modifier.size(100.dp, 20.dp).background(bg).drawReplyLevel(level = 3, style = style))
                }
            }
        assertColorClose(style.colors[0].compositeOver(bg).toArgb(), bitmap.getColor(100 - 2, 10))
        assertColorClose(style.colors[1].compositeOver(bg).toArgb(), bitmap.getColor(100 - (2 + step), 10))
        assertColorClose(style.colors[2].compositeOver(bg).toArgb(), bitmap.getColor(100 - (2 + 2 * step), 10))
        assertEquals(bg.toArgb(), bitmap.getColor(100 - (2 + 3 * step), 10))
    }

    @Test
    fun customPaletteAndGapPositionBarsCorrectly() {
        val scheme = DarkColorPalette
        val bg = scheme.background
        val customGap = 6 // step = 2dp stroke + 6dp gap = 8dp
        val step = 2 + customGap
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
        val style = scheme.replyLevelStyle(colorsEnabled = true, gapDp = customGap, levelColors = customOrder)

        val bitmap =
            renderBitmap {
                AmethystPreviewTheme(dark = true) {
                    Box(Modifier.size(100.dp, 20.dp).background(bg).drawReplyLevel(level = 3, style = style))
                }
            }
        assertColorClose(style.colors[0].compositeOver(bg).toArgb(), bitmap.getColor(2, 10))
        assertColorClose(style.colors[1].compositeOver(bg).toArgb(), bitmap.getColor(2 + step, 10))
        assertColorClose(style.colors[2].compositeOver(bg).toArgb(), bitmap.getColor(2 + 2 * step, 10))
        assertEquals(bg.toArgb(), bitmap.getColor(2 + 5, 10))
    }

    @Test
    fun monochromeModeUpdatesFocusedBarWhenAccentChanges() {
        val purpleScheme = amethystDarkColors(AccentColorType.PURPLE)
        val redScheme = amethystDarkColors(AccentColorType.RED)
        val bg = purpleScheme.background
        val step = 2 + DEFAULT_THREAD_LINE_GAP_DP
        val accentState = mutableStateOf(AccentColorType.PURPLE)
        val scene =
            ImageComposeScene(width = 100, height = 20, density = Density(1f)) {
                val activeScheme = if (accentState.value == AccentColorType.PURPLE) purpleScheme else redScheme
                MaterialTheme(colorScheme = activeScheme) {
                    CompositionLocalProvider(LocalDisplaySettings provides DisplaySettings(threadColorsEnabled = false)) {
                        val style = rememberReplyLevelStyle()
                        Box(
                            Modifier
                                .size(100.dp, 20.dp)
                                .background(Color(bg.value))
                                .drawReplyLevel(level = 2, style = style, isFocused = true),
                        )
                    }
                }
            }
        try {
            val firstPixels = scene.render(0).peekPixels() ?: error("no pixels")
            assertColorClose(purpleScheme.placeholderText.compositeOver(bg).toArgb(), firstPixels.getColor(2, 10))
            val firstFocused = firstPixels.getColor(2 + step, 10)
            assertColorClose(purpleScheme.lessImportantLink.compositeOver(bg).toArgb(), firstFocused)

            accentState.value = AccentColorType.RED
            Snapshot.sendApplyNotifications()
            val secondPixels = scene.render(16_000_000L).peekPixels() ?: error("no pixels")
            val secondFocused = secondPixels.getColor(2 + step, 10)
            assertNotEquals(firstFocused, secondFocused)
            assertColorClose(redScheme.lessImportantLink.compositeOver(bg).toArgb(), secondFocused)
        } finally {
            scene.close()
        }
    }
}
