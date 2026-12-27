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
package com.vitorpamplona.amethyst.commons.ui.richtext

import androidx.collection.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLocaleList
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection

/** Width of a single space in [textStyle], used to space FlowRow words. */
@Composable
fun measureSpaceWidth(textStyle: TextStyle): Dp {
    val fontFamilyResolver = LocalFontFamilyResolver.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val localeList = LocalLocaleList.current
    return remember(fontFamilyResolver, density, layoutDirection, textStyle, localeList) {
        SpaceWidths.of(SpaceWidths.Key(textStyle, density, layoutDirection, localeList, fontFamilyResolver))
    }
}

/**
 * The spaces measured so far. Every paragraph of every post asks, nearly always for one of a few styles,
 * and finding out means laying out text.
 */
internal object SpaceWidths {
    data class Key(
        val style: TextStyle,
        val density: Density,
        val layoutDirection: LayoutDirection,
        val localeList: LocaleList,
        val fontFamilyResolver: FontFamily.Resolver,
    )

    private val widths = LruCache<Key, Dp>(16)

    fun of(key: Key): Dp = widths[key] ?: measure(key).also { widths.put(key, it) }

    private fun measure(key: Key): Dp {
        val widthPx =
            TextMeasurer(key.fontFamilyResolver, key.localeList, key.density, key.layoutDirection, 1)
                .measure(" ", key.style)
                .size
                .width
        return with(key.density) { widthPx.toDp() }
    }
}
