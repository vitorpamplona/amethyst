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
package com.vitorpamplona.amethyst.commons.ui.note.creators.aihelp

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.ai_tone_correct
import com.vitorpamplona.amethyst.commons.resources.ai_tone_elaborate
import com.vitorpamplona.amethyst.commons.resources.ai_tone_emojify
import com.vitorpamplona.amethyst.commons.resources.ai_tone_friendly
import com.vitorpamplona.amethyst.commons.resources.ai_tone_professional
import com.vitorpamplona.amethyst.commons.resources.ai_tone_rephrase
import com.vitorpamplona.amethyst.commons.resources.ai_tone_shorter
import com.vitorpamplona.amethyst.commons.resources.ai_writing_dismiss
import com.vitorpamplona.amethyst.commons.resources.ai_writing_use_this
import com.vitorpamplona.amethyst.commons.service.ai.WritingResult
import com.vitorpamplona.amethyst.commons.service.ai.WritingTone
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerButton
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerCardShape
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileShape
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileSpacing
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.composerCardColor
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.composerTileColor
import com.vitorpamplona.amethyst.commons.ui.stringRes
import kotlinx.collections.immutable.ImmutableMap

/**
 * The on-device writing assistant's suggestions, in the composer kit's language: the tones that
 * are ready as choice tiles, the selected one's text in a tile, and Use This / Dismiss under it.
 */
@Composable
fun AiWritingHelpPanel(
    isVisible: Boolean,
    readyResults: ImmutableMap<WritingTone, WritingResult>,
    selectedResult: WritingResult?,
    onToneSelected: (WritingTone) -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
) {
    AnimatedVisibility(
        visible = isVisible,
        enter = expandVertically(),
        exit = shrinkVertically(),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .clip(ComposerCardShape)
                    .background(composerCardColor())
                    .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(ComposerTileSpacing),
        ) {
            ToneChoiceRow(
                readyTones = readyResults.keys,
                selectedTone = selectedResult?.tone,
                onToneSelected = onToneSelected,
            )

            selectedResult?.let {
                AiResultPreview(
                    result = it,
                    onApply = onApply,
                    onDismiss = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun AiResultPreview(
    result: WritingResult,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
) {
    Text(
        text = result.transformedText,
        style = MaterialTheme.typography.bodyMedium,
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(ComposerTileShape)
                .background(composerTileColor())
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .heightIn(max = 150.dp)
                .keyboardVerticalScroll(rememberScrollState()),
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ComposerTileSpacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onDismiss) {
            Text(stringRes(Res.string.ai_writing_dismiss))
        }
        ComposerButton(
            text = stringRes(Res.string.ai_writing_use_this),
            icon = MaterialSymbols.Check,
            onClick = onApply,
            modifier = Modifier.weight(1f),
        )
    }
}

/** The tones whose suggestion is ready, one choice tile each; the row scrolls when they don't fit. */
@Composable
private fun ToneChoiceRow(
    readyTones: Set<WritingTone>,
    selectedTone: WritingTone?,
    onToneSelected: (WritingTone) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ComposerTileSpacing),
    ) {
        WritingTone.entries.forEach { tone ->
            if (tone in readyTones) {
                ComposerChoiceTile(
                    title = toneDisplayName(tone),
                    selected = tone == selectedTone,
                    onClick = { onToneSelected(tone) },
                    modifier = Modifier.widthIn(min = 88.dp),
                )
            }
        }
    }
}

@Composable
private fun toneDisplayName(tone: WritingTone): String =
    when (tone) {
        WritingTone.CORRECT -> stringRes(Res.string.ai_tone_correct)
        WritingTone.REPHRASE -> stringRes(Res.string.ai_tone_rephrase)
        WritingTone.SHORTER -> stringRes(Res.string.ai_tone_shorter)
        WritingTone.ELABORATE -> stringRes(Res.string.ai_tone_elaborate)
        WritingTone.FRIENDLY -> stringRes(Res.string.ai_tone_friendly)
        WritingTone.PROFESSIONAL -> stringRes(Res.string.ai_tone_professional)
        WritingTone.EMOJIFY -> stringRes(Res.string.ai_tone_emojify)
    }
