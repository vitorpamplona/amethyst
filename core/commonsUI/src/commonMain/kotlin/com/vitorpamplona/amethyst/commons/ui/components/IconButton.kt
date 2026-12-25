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
package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.isSpecified
import com.vitorpamplona.amethyst.commons.icons.symbols.ButtonIconFit
import com.vitorpamplona.amethyst.commons.icons.symbols.LocalButtonIconFit
import androidx.compose.material3.IconButton as MaterialIconButton

/**
 * How big an [IconButton] is, touch target included, where no call site sets it. Material's is a
 * 40 dp circle in a 48 dp target, sized for a finger; a platform with a mouse provides a smaller
 * one. Unspecified keeps Material's.
 */
val LocalIconButtonSize = staticCompositionLocalOf { Dp.Unspecified }

/**
 * The icon size inside an [IconButton] of [LocalIconButtonSize]: see [ButtonIconFit].
 * Material's 24 dp icon is drawn for its 40 dp button and crowds a smaller one.
 */
val LocalIconButtonIconSize = staticCompositionLocalOf { Dp.Unspecified }

/**
 * Material's [MaterialIconButton], at [LocalIconButtonSize] when one is provided. Material fixes
 * its size with no way to change it for a whole app, so the shared UI calls this one instead. A
 * size in [modifier] still wins: it comes first.
 */
@Composable
fun IconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = IconButtonDefaults.standardShape,
    content: @Composable () -> Unit,
) {
    val size = LocalIconButtonSize.current
    if (size.isSpecified) {
        // Its touch target too, or Material would still pad it to 48 dp. Only here: a text field
        // lays out its icon slots and text from that minimum, so it keeps the app's.
        val iconSize = LocalIconButtonIconSize.current
        val fit = remember(size, iconSize) { if (iconSize.isSpecified) ButtonIconFit(size, iconSize) else null }
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides size) {
            MaterialIconButton(onClick, modifier.size(size), enabled, colors, interactionSource, shape) {
                CompositionLocalProvider(LocalButtonIconFit provides fit, content = content)
            }
        }
    } else {
        MaterialIconButton(onClick, modifier, enabled, colors, interactionSource, shape, content)
    }
}
