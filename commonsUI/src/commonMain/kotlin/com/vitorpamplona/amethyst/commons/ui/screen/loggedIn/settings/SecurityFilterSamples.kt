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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.NoteLayoutType
import com.vitorpamplona.amethyst.commons.model.WarningType
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.drawer_settings_hidden
import com.vitorpamplona.amethyst.commons.ui.components.ContentWarningNote
import com.vitorpamplona.amethyst.commons.ui.components.visual.TonedPill
import com.vitorpamplona.amethyst.commons.ui.components.visual.VisualTone
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText

private val SampleShape = RoundedCornerShape(12.dp)

/** "→ Hidden": the end of every filter sample, the same chip wherever a filter removes a post. */
@Composable
private fun HiddenResult() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(
            symbol = MaterialSymbols.AutoMirrored.ArrowForward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.grayText,
            modifier = Modifier.size(14.dp),
        )
        TonedPill(symbol = MaterialSymbols.VisibilityOff, label = stringRes(Res.string.drawer_settings_hidden), tone = VisualTone.NEUTRAL)
    }
}

/**
 * What a post marked sensitive looks like under each choice: the real content-warning cover for
 * Warn, the post itself for Show, and a gap for Hide.
 */
@Composable
fun SensitiveContentSample(
    type: WarningType,
    modifier: Modifier = Modifier,
) {
    AnimatedContent(targetState = type, modifier = modifier.fillMaxWidth(), label = "sensitiveSample") { shown ->
        when (shown) {
            WarningType.WARN -> {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(SampleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, SampleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(vertical = 10.dp),
                ) {
                    ContentWarningNote(reason = null, onDismiss = {})
                }
            }

            WarningType.SHOW -> {
                NoteLayoutPreview(NoteLayoutType.AUTHOR_COLUMN)
            }

            WarningType.HIDE -> {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(72.dp)
                        .clip(SampleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), SampleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    TonedPill(symbol = MaterialSymbols.VisibilityOff, label = stringRes(Res.string.drawer_settings_hidden), tone = VisualTone.NEUTRAL)
                }
            }
        }
    }
}

/** A post with one tag past the limit, and what happens to it. Nothing at 0, where the filter is off. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HashtagLimitSample(limit: Int) {
    if (limit <= 0) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (limit <= 4) {
            repeat(limit) { TonedPill(symbol = MaterialSymbols.Tag, label = null, tone = VisualTone.NEUTRAL) }
        } else {
            TonedPill(symbol = MaterialSymbols.Tag, label = "×$limit", tone = VisualTone.NEUTRAL)
        }
        TonedPill(symbol = MaterialSymbols.Tag, label = "+1", tone = VisualTone.BAD)
        HiddenResult()
    }
}

/** A post, a stranger's reply landing within [seconds] of it, and the reply gone. Nothing when off. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReplyBotSample(seconds: Int) {
    if (seconds <= 0) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            symbol = MaterialSymbols.AutoMirrored.Article,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.grayText,
            modifier = Modifier.size(18.dp),
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "≤ $seconds s",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
            Box(
                Modifier
                    .width(36.dp)
                    .height(2.dp)
                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
            )
        }
        TonedPill(symbol = MaterialSymbols.Reply, label = null, tone = VisualTone.BAD, contentDescription = null)
        TonedPill(symbol = MaterialSymbols.PersonOff, label = null, tone = VisualTone.NEUTRAL, contentDescription = null)
        HiddenResult()
    }
}

/** The same post from a stranger five times over, and the copies gone. Dimmed while the filter is off. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RepeatSpamSample(on: Boolean) {
    FlowRow(
        modifier = Modifier.alpha(if (on) 1f else 0.45f),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        TonedPill(symbol = MaterialSymbols.PersonOff, label = null, tone = VisualTone.NEUTRAL, contentDescription = null)
        TonedPill(symbol = MaterialSymbols.ContentCopy, label = "×5", tone = VisualTone.WARN)
        HiddenResult()
    }
}
