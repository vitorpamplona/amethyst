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
package com.vitorpamplona.amethyst.commons.ui.note.creators.pow

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.pow_difficulty_explainer
import com.vitorpamplona.amethyst.commons.resources.pow_difficulty_off
import com.vitorpamplona.amethyst.commons.resources.pow_option_bits
import com.vitorpamplona.amethyst.commons.resources.pow_option_default_off
import com.vitorpamplona.amethyst.commons.resources.pow_option_default_on
import com.vitorpamplona.amethyst.commons.resources.pow_option_off
import com.vitorpamplona.amethyst.commons.resources.pow_settings_title
import com.vitorpamplona.amethyst.commons.service.pow.PoWEstimator
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceRow
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionCard
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.pow.deviceHashesPerSecond
import com.vitorpamplona.amethyst.commons.ui.pow.formatApproxDuration
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * The proof-of-work option's card: the NIP-13 difficulty this post is mined at, for this post
 * only, as choice tiles (Default, Off, 16, 20, 24, 28 bits), each with what it would take on this
 * device. [onSelect] takes null to follow the account default, 0 to not mine, or a difficulty.
 */
@Composable
fun PowOptionCard(
    effectiveDifficulty: Int?,
    defaultDifficulty: Int?,
    isOverridden: Boolean,
    onSelect: (Int?) -> Unit,
    onRemove: () -> Unit,
) {
    val isActive = effectiveDifficulty != null && effectiveDifficulty > 0
    val hasDefault = defaultDifficulty != null && defaultDifficulty > 0

    // Benchmarked on first use (~250 ms, cached after): each choice shows what it would cost on THIS device.
    val hashRate by produceState<Double?>(initialValue = null) { value = deviceHashesPerSecond() }

    @Composable
    fun eta(difficulty: Int): String? = hashRate?.let { formatApproxDuration(PoWEstimator.estimateSeconds(difficulty, it)) }

    val summary =
        if (isActive) {
            val bits = pluralStringRes(Res.plurals.pow_option_bits, effectiveDifficulty, effectiveDifficulty)
            eta(effectiveDifficulty)?.let { "$bits · ≈ $it" } ?: bits
        } else {
            stringRes(Res.string.pow_option_off)
        }

    ComposerOptionCard(
        icon = MaterialSymbols.Manufacturing,
        title = stringRes(Res.string.pow_settings_title),
        summary = summary,
        info = stringRes(Res.string.pow_difficulty_explainer),
        onRemove = onRemove,
    ) {
        ComposerChoiceRow {
            ComposerChoiceTile(
                title =
                    if (hasDefault) {
                        pluralStringRes(Res.plurals.pow_option_default_on, defaultDifficulty, defaultDifficulty)
                    } else {
                        stringRes(Res.string.pow_option_default_off)
                    },
                subDetail = if (hasDefault) eta(defaultDifficulty) else null,
                selected = !isOverridden,
                onClick = { onSelect(null) },
                modifier = Modifier.weight(1f),
            )
            ComposerChoiceTile(
                title = stringRes(Res.string.pow_difficulty_off),
                selected = isOverridden && !isActive,
                onClick = { onSelect(0) },
                modifier = Modifier.weight(1f),
            )
            PowPresetTile(POW_PRESETS[0], isOverridden && effectiveDifficulty == POW_PRESETS[0], eta(POW_PRESETS[0]), onSelect)
        }
        ComposerChoiceRow {
            POW_PRESETS.drop(1).forEach { preset ->
                PowPresetTile(preset, isOverridden && effectiveDifficulty == preset, eta(preset), onSelect)
            }
        }
    }
}

@Composable
private fun RowScope.PowPresetTile(
    difficulty: Int,
    selected: Boolean,
    eta: String?,
    onSelect: (Int?) -> Unit,
) {
    ComposerChoiceTile(
        title = pluralStringRes(Res.plurals.pow_option_bits, difficulty, difficulty),
        subDetail = eta,
        selected = selected,
        onClick = { onSelect(difficulty) },
        modifier = Modifier.weight(1f),
    )
}
