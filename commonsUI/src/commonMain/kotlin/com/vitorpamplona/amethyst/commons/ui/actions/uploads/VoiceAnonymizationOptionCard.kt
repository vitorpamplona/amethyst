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
package com.vitorpamplona.amethyst.commons.ui.actions.uploads

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.vitorpamplona.amethyst.commons.audio.VoicePreset
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.voice_anonymize_description
import com.vitorpamplona.amethyst.commons.resources.voice_anonymize_title
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceRow
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionCard
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * A voice message's anonymization as a composer option card: the pitch presets as choice tiles,
 * the one chosen in the summary. While a preset is being applied its tile spins and only None
 * (back to the original recording) stays enabled.
 */
@Composable
fun VoiceAnonymizationOptionCard(
    selectedPreset: VoicePreset,
    processingPreset: VoicePreset?,
    onPresetSelected: (VoicePreset) -> Unit,
) {
    val description = stringRes(Res.string.voice_anonymize_description)
    ComposerOptionCard(
        icon = MaterialSymbols.PersonOff,
        title = stringRes(Res.string.voice_anonymize_title),
        summary = if (selectedPreset == VoicePreset.NONE) description else stringRes(selectedPreset.labelRes),
        info = description,
    ) {
        ComposerChoiceRow {
            VoicePreset.entries.forEach { preset ->
                ComposerChoiceTile(
                    title = stringRes(preset.labelRes),
                    selected = preset == selectedPreset,
                    onClick = { onPresetSelected(preset) },
                    enabled = processingPreset == null || preset == VoicePreset.NONE,
                    busy = preset == processingPreset,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
