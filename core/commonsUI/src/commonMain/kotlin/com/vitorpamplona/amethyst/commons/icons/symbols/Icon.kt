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

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.material3.Icon as Material3Icon

/**
 * How icons fit an icon button smaller than Material's: inside a button no larger than [button],
 * an icon is [icon] where its call site sets no size, and never larger. Sizes picked for
 * Material's 40 dp button (22, 24, 28 dp) crowd a smaller one. A button a call site made larger
 * (a video's play button, a call's controls) is left alone, so is its icon.
 */
@Immutable
class ButtonIconFit(
    val button: Dp,
    val icon: Dp,
) {
    /** Before the call site's modifier: caps whatever size it sets. */
    val cap: Modifier =
        Modifier.layout { measurable, constraints ->
            val buttonPx = button.roundToPx()
            val iconPx = icon.roundToPx()
            val inDefaultButton = constraints.maxWidth <= buttonPx && constraints.maxHeight <= buttonPx
            val inner =
                if (inDefaultButton) {
                    Constraints(
                        minWidth = minOf(constraints.minWidth, iconPx),
                        maxWidth = minOf(constraints.maxWidth, iconPx),
                        minHeight = minOf(constraints.minHeight, iconPx),
                        maxHeight = minOf(constraints.maxHeight, iconPx),
                    )
                } else {
                    constraints
                }
            val placeable = measurable.measure(inner)
            val width = constraints.constrainWidth(placeable.width)
            val height = constraints.constrainHeight(placeable.height)
            layout(width, height) { placeable.place((width - placeable.width) / 2, (height - placeable.height) / 2) }
        }

    /** After the call site's modifier: the size an icon takes when the call site sets none. */
    val default: Modifier =
        Modifier.layout { measurable, constraints ->
            val buttonPx = button.roundToPx()
            val inDefaultButton = constraints.hasBoundedWidth && constraints.maxWidth <= buttonPx
            val inner = if (inDefaultButton) constraints.constrain(Constraints.fixed(icon.roundToPx(), icon.roundToPx())) else constraints
            val placeable = measurable.measure(inner)
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
}

/**
 * Provided by [com.vitorpamplona.amethyst.commons.ui.components.IconButton] to its content when
 * the platform sizes buttons smaller than Material's; null leaves icons as their call sites size
 * them.
 */
val LocalButtonIconFit = staticCompositionLocalOf<ButtonIconFit?> { null }

/** [modifier] fitted to [LocalButtonIconFit]. */
@Composable
internal fun fitButtonIcon(modifier: Modifier): Modifier {
    val fit = LocalButtonIconFit.current ?: return modifier
    return fit.cap.then(modifier).then(fit.default)
}

@Composable
fun Icon(
    symbol: MaterialSymbol,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    filled: Boolean = false,
) {
    Material3Icon(
        painter = rememberMaterialSymbolPainter(symbol, tint, filled = filled),
        contentDescription = contentDescription,
        modifier = fitButtonIcon(modifier),
        // Tint is already baked into the painter draw; pass Unspecified so Material3 doesn't
        // double-tint via a ColorFilter.
        tint = Color.Unspecified,
    )
}

/**
 * Material's icon from a vector, fitted to [LocalButtonIconFit] like the glyph icons are. The
 * shared UI imports this one, not Material's, so its icons fit a desktop button too.
 */
@Composable
fun Icon(
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) = Material3Icon(imageVector, contentDescription, fitButtonIcon(modifier), tint)

/** Material's icon from a [Painter], fitted to [LocalButtonIconFit]: see the vector one. */
@Composable
fun Icon(
    painter: Painter,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) = Material3Icon(painter, contentDescription, fitButtonIcon(modifier), tint)

/** Material's icon from a bitmap, fitted to [LocalButtonIconFit]: see the vector one. */
@Composable
fun Icon(
    bitmap: ImageBitmap,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) = Material3Icon(bitmap, contentDescription, fitButtonIcon(modifier), tint)
