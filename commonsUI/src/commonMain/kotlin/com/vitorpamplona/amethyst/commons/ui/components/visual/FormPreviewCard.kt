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
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.ui.theme.grayText

private val PreviewShape = RoundedCornerShape(24.dp)
private val TileShape = RoundedCornerShape(14.dp)

/**
 * "What you'll publish": a live card at the top of a creation form that shows the thing being
 * made the way others will see it, and fills in as the form does. It takes the place of the help
 * line under each field ("pick a square image to be the face of your badge"): the image lands in
 * the card's [leading] slot, the name in its title, and an empty field shows as a grey stand-in.
 *
 * The frame is the new-repository card's: a soft accent gradient with a hairline border.
 * [title] blank shows [placeholder] in grey. [content] carries the form's own extras (chips,
 * counts, a member row).
 */
@Composable
fun FormPreviewCard(
    title: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    description: String? = null,
    leading: @Composable () -> Unit,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(PreviewShape)
                .background(Brush.linearGradient(listOf(colors.primary.copy(alpha = 0.22f), colors.secondary.copy(alpha = 0.06f))))
                .border(1.dp, colors.primary.copy(alpha = 0.30f), PreviewShape)
                .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            leading()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val untitled = title.isBlank()
                Text(
                    text = if (untitled) placeholder else title.trim(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (untitled) colors.grayText else colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.grayText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (!description.isNullOrBlank()) {
            Text(
                text = description.trim(),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        content?.invoke(this)
    }
}

/**
 * The preview's default face: [symbol] on a rounded accent tile, or [image] in its place once the
 * form has one (a badge, a pack cover, a list banner).
 */
@Composable
fun FormPreviewTile(
    symbol: MaterialSymbol,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    image: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier =
            modifier
                .size(size)
                .clip(TileShape)
                .background(colors.primary.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            image()
        } else {
            Icon(symbol = symbol, contentDescription = null, tint = colors.primary, modifier = Modifier.size(size * 0.5f))
        }
    }
}
