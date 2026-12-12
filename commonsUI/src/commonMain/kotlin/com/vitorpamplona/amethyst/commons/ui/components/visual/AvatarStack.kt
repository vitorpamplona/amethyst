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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vitorpamplona.amethyst.commons.util.showCount

/**
 * Who, as faces instead of a count: up to [max] overlapping avatars drawn by [face], then "+N" for
 * the rest of [total]. With [dimmed] the faces are washed out and crossed: the people a rule takes
 * away ("hide these"), not the ones it adds. Generic over the item so a screen can pass users,
 * hex keys or its own records.
 */
@Composable
fun <T> AvatarStack(
    items: List<T>,
    modifier: Modifier = Modifier,
    total: Int = items.size,
    size: Dp = 24.dp,
    max: Int = 5,
    dimmed: Boolean = false,
    ring: Color = MaterialTheme.colorScheme.surface,
    contentDescription: String? = null,
    face: @Composable (T) -> Unit,
) {
    if (total <= 0) return
    val shown = items.take(max)
    val rest = total - shown.size
    Row(
        modifier = modifier.then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        // Each face tucks under the one before it by about a third of its size.
        horizontalArrangement = Arrangement.spacedBy(-(size * 0.3f)),
    ) {
        shown.forEachIndexed { index, item ->
            key(index) {
                Box(
                    Modifier
                        .size(size)
                        .clip(CircleShape)
                        .border(1.5.dp, ring, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    face(item)
                    if (dimmed) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)))
                        Box(
                            Modifier
                                .size(size, 2.dp)
                                .background(VisualTone.BAD.color()),
                        )
                    }
                }
            }
        }
        if (rest > 0) {
            Box(
                modifier =
                    Modifier
                        .height(size)
                        .widthIn(min = size)
                        .clip(RoundedCornerShape(size / 2))
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .border(1.5.dp, ring, RoundedCornerShape(size / 2))
                        .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "+" + showCount(rest),
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                )
            }
        }
    }
}
