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
package com.vitorpamplona.amethyst.commons.ui.components.visual

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.ui.theme.allGoodColor
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.ui.theme.warningColor

/**
 * The five meanings a state glyph can carry. Every visual in this package tints through a tone, so
 * "good", "needs a look" and "broke" are the same colour on a relay, a payment, a member or a step.
 */
enum class VisualTone { NEUTRAL, ACCENT, GOOD, WARN, BAD }

@Composable
@ReadOnlyComposable
fun VisualTone.color(): Color =
    when (this) {
        VisualTone.NEUTRAL -> MaterialTheme.colorScheme.grayText
        VisualTone.ACCENT -> MaterialTheme.colorScheme.primary
        VisualTone.GOOD -> MaterialTheme.colorScheme.allGoodColor
        VisualTone.WARN -> MaterialTheme.colorScheme.warningColor
        VisualTone.BAD -> MaterialTheme.colorScheme.error
    }

private val TonedPillShape = RoundedCornerShape(8.dp)

/**
 * A soft pill: [symbol] and an optional short [label] in the [tone]'s colour on a faint wash of it.
 * The shared "state chip" for fitness checks, access levels, roles and outcomes. With no label it
 * is a glyph-only chip, and [contentDescription] names it for screen readers.
 */
@Composable
fun TonedPill(
    symbol: MaterialSymbol,
    label: String?,
    tone: VisualTone,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    struck: Boolean = false,
    filled: Boolean = false,
) {
    val color = tone.color()
    Row(
        modifier =
            modifier
                .clip(TonedPillShape)
                .background(color.copy(alpha = 0.14f))
                .padding(horizontal = if (label == null) 4.dp else 8.dp, vertical = 2.dp)
                .then(if (label == null && contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            symbol = symbol,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = color,
            filled = filled,
        )
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = color,
                maxLines = 1,
                textDecoration = if (struck) TextDecoration.LineThrough else null,
            )
        }
    }
}

/**
 * A glyph on a tinted disc: the badge that sits on an avatar corner (roles, read-only, a missing
 * key) or leads a row. [size] is the disc; the glyph is drawn a little smaller.
 */
@Composable
fun GlyphDisc(
    symbol: MaterialSymbol,
    tone: VisualTone,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    solid: Boolean = true,
) {
    val color = tone.color()
    Box(
        modifier =
            modifier
                .size(size)
                .clip(CircleShape)
                .background(if (solid) color else color.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            symbol = symbol,
            contentDescription = contentDescription,
            tint = if (solid) MaterialTheme.colorScheme.surface else color,
            modifier = Modifier.size(size * 0.72f),
            filled = solid,
        )
    }
}

/** A glyph followed by a short text in one colour: the inline "icon + word" that replaces a sentence. */
@Composable
fun GlyphLabel(
    symbol: MaterialSymbol,
    text: String,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.grayText,
    filled: Boolean = false,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(symbol = symbol, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp), filled = filled)
        Text(text = text, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1)
    }
}
