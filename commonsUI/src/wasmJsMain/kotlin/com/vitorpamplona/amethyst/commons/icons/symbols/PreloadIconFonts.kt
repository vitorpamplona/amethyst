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
package com.vitorpamplona.amethyst.commons.icons.symbols

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontWeight
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.amethyst_icons
import com.vitorpamplona.amethyst.commons.resources.material_symbols_outlined
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.preloadFont

/** The icon fonts for [LocalIconFontsReadAhead], or null while the browser downloads them. */
@OptIn(ExperimentalResourceApi::class)
@Composable
fun preloadIconFonts(): IconFonts? {
    val weight = MaterialSymbolsDefaults.WEIGHT
    val outlineAxes = remember { symbolAxes(weight, MaterialSymbolsDefaults.FILL) }
    val filledAxes = remember { symbolAxes(weight, MaterialSymbolsDefaults.FILL_ON) }
    val symbols by preloadFont(Res.font.material_symbols_outlined, FontWeight(weight), variationSettings = outlineAxes)
    val filled by preloadFont(Res.font.material_symbols_outlined, FontWeight(weight), variationSettings = filledAxes)
    val own by preloadFont(Res.font.amethyst_icons)
    val fonts = Triple(symbols, filled, own)
    return remember(fonts) {
        IconFonts(weight, fonts.first ?: return@remember null, fonts.second ?: return@remember null, fonts.third ?: return@remember null)
    }
}
