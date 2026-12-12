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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.kind_card_private_pill
import com.vitorpamplona.amethyst.commons.resources.visual_explain
import com.vitorpamplona.amethyst.commons.resources.visual_read_only
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.components.InformationDialog
import com.vitorpamplona.amethyst.commons.ui.components.toasts.ToastSeverity
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText

/** One effect of an action, as a glyph and a few words; [struck] for what the action takes away. */
@Immutable
data class Consequence(
    val symbol: MaterialSymbol,
    val label: String,
    val tone: VisualTone = VisualTone.NEUTRAL,
    val struck: Boolean = false,
)

/**
 * What an action does, as a row of chips ("can't post", "won't read new messages", "keys rotate")
 * in place of a paragraph per action. Keep the one sentence that says it can't be undone; drop the
 * rest.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConsequenceRow(
    items: List<Consequence>,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items.forEach { TonedPill(symbol = it.symbol, label = it.label, tone = it.tone, struck = it.struck) }
    }
}

/**
 * How many of something you have against the range that works ("2 of 1–3"): one pip per slot up to
 * [max], filled for [count]. Green inside the range, amber outside it, red at zero when [min] > 0.
 * Replaces "Insert between 1–3 relays" in every relay section.
 */
@Composable
fun CountMeter(
    count: Int,
    min: Int,
    max: Int,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val tone =
        when {
            count == 0 && min > 0 -> VisualTone.BAD
            count < min || count > max -> VisualTone.WARN
            else -> VisualTone.GOOD
        }
    val color = tone.color()
    val empty = MaterialTheme.colorScheme.placeholderText
    val slots = maxOf(max, count)
    Row(
        modifier = modifier.then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        repeat(slots) { i ->
            val filled = i < count
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .then(if (filled) Modifier.background(if (i >= max) VisualTone.WARN.color() else color) else Modifier.border(1.dp, empty, CircleShape)),
            )
        }
        Text(
            text = "$count",
            style = MaterialTheme.typography.labelSmall,
            color = color,
        )
    }
}

/**
 * The small (i) that carries an explanation the screen no longer prints. On a desktop window it
 * shows [text] on hover; on every screen a tap opens it in a dialog, so phones (where tooltips don't
 * open) still reach it.
 */
@Composable
fun ExplainButton(
    title: String,
    text: String,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    val description = stringRes(Res.string.visual_explain)
    HoverTooltip(text = text) {
        Box(
            modifier =
                modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .semantics { contentDescription = description }
                    .clickable { open = true },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                symbol = MaterialSymbols.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.placeholderText,
                modifier = Modifier.size(18.dp),
            )
        }
    }
    if (open) {
        InformationDialog(title = title, textContent = text, severity = ToastSeverity.INFO, onDismiss = { open = false })
    }
}

/** "Read-only": the persistent mark of an account logged in with a public key, instead of a toast after every tap. */
@Composable
fun ReadOnlyPill(modifier: Modifier = Modifier) {
    TonedPill(symbol = MaterialSymbols.VisibilityOff, label = stringRes(Res.string.visual_read_only), tone = VisualTone.WARN, modifier = modifier)
}

/** The same mark as a disc for an avatar corner. */
@Composable
fun ReadOnlyBadge(
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    GlyphDisc(symbol = MaterialSymbols.VisibilityOff, tone = VisualTone.WARN, contentDescription = stringRes(Res.string.visual_read_only), modifier = modifier, size = size)
}

/**
 * Sealed entries in a public list: a lock, "Private" and, when known, how many ("+3"). One mark for
 * private members, private relays, private emoji and private designations, which each had their own
 * sentence.
 */
@Composable
fun PrivateCountChip(
    count: Int?,
    modifier: Modifier = Modifier,
) {
    val word = stringRes(Res.string.kind_card_private_pill)
    TonedPill(
        symbol = MaterialSymbols.Lock,
        label = if (count != null && count > 0) "$word +$count" else word,
        tone = VisualTone.NEUTRAL,
        modifier = modifier,
    )
}
