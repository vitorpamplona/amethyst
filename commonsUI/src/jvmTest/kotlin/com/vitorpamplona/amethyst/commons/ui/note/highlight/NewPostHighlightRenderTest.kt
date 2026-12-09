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
package com.vitorpamplona.amethyst.commons.ui.note.highlight

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.AccentColorType
import com.vitorpamplona.amethyst.commons.ui.theme.amethystDarkColors
import com.vitorpamplona.amethyst.commons.ui.theme.amethystLightColors
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Renders the [HighlightStyle] prototypes. Set NEW_POST_HIGHLIGHT_RENDER_DIR to write the PNGs:
 * one light/dark pair per style, and one sheet per theme with every style side by side.
 */
class NewPostHighlightRenderTest {
    private val columnDp = 380
    private val heightDp = 760
    private val gapDp = 12
    private val density = 2f

    private fun render(
        name: String,
        columns: Int,
        content: @Composable () -> Unit,
    ): ByteArray {
        val widthDp = columns * columnDp + (columns - 1) * gapDp
        val scene =
            ImageComposeScene(
                width = (widthDp * density).toInt(),
                height = (heightDp * density).toInt(),
                density = Density(density),
                content = content,
            )
        return try {
            val png = scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes
            System.getenv("NEW_POST_HIGHLIGHT_RENDER_DIR")?.let { File(it, "$name.png").writeBytes(png) }
            png
        } finally {
            scene.close()
        }
    }

    @Composable
    private fun Themed(
        dark: Boolean,
        accent: AccentColorType,
        style: HighlightStyle,
    ) {
        MaterialTheme(colorScheme = if (dark) amethystDarkColors(accent) else amethystLightColors(accent)) {
            PrototypeFeed(style, Modifier.width(columnDp.dp).fillMaxSize())
        }
    }

    @Composable
    private fun Sheet(cells: List<@Composable () -> Unit>) {
        Row(Modifier.fillMaxSize().background(Color(0xFF808080))) {
            cells.forEachIndexed { i, cell ->
                if (i > 0) Spacer(Modifier.width(gapDp.dp))
                cell()
            }
        }
    }

    @Test
    fun rendersEveryStyle() {
        val styles = HighlightStyle.entries
        for (style in styles) {
            val png =
                render("style-${style.ordinal}-${style.name.lowercase()}", 2) {
                    Sheet(listOf({ Themed(false, AccentColorType.PURPLE, style) }, { Themed(true, AccentColorType.PURPLE, style) }))
                }
            assertTrue(png.size > 10_000, "$style rendered ${png.size} bytes")
        }
        for ((sheet, dark, accent) in listOf(
            Triple("sheet-light-purple", false, AccentColorType.PURPLE),
            Triple("sheet-dark-purple", true, AccentColorType.PURPLE),
            Triple("sheet-light-blue", false, AccentColorType.BLUE),
        )) {
            render(sheet, styles.size) { Sheet(styles.map { s -> { Themed(dark, accent, s) } }) }
        }
    }
}
