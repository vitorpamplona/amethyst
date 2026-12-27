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
package com.vitorpamplona.amethyst.commons.ui.note.creators.zapraiser

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.composer.IZapRaiser
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.sats
import com.vitorpamplona.amethyst.commons.resources.zapraiser
import com.vitorpamplona.amethyst.commons.resources.zapraiser_helper
import com.vitorpamplona.amethyst.commons.resources.zapraiser_summary_goal
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceRow
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.formatGrouped

/** The goals offered as one-tap presets, in sats. */
private val ZapRaiserPresets = listOf(1_000L, 10_000L, 21_000L, 100_000L)

/** "Goal: 21,000 sats" once a goal is set, what the goal does before. */
@Composable
fun zapRaiserSummary(model: IZapRaiser): String {
    val amount = model.zapRaiserAmount.value
    return if (amount != null && amount > 0) {
        stringRes(Res.string.zapraiser_summary_goal, formatGrouped(amount))
    } else {
        stringRes(Res.string.zapraiser_helper)
    }
}

/** The goal in sats: typed, or one of the presets. */
@Composable
fun ZapRaiserTiles(model: IZapRaiser) {
    val amount = model.zapRaiserAmount.value
    ComposerTextTile(
        value = amount?.toString() ?: "",
        onValueChange = { text ->
            val digits = text.filter { it.isDigit() }
            if (digits.isEmpty()) {
                model.updateZapRaiserAmount(null)
            } else {
                digits.toLongOrNull()?.let { model.updateZapRaiserAmount(it) }
            }
        },
        placeholder = "21000",
        prose = false,
        leadingIcon = MaterialSymbols.Flag,
        suffix = stringRes(Res.string.sats),
        keyboardOptions = KeyboardOptions.Default.copy(keyboardType = KeyboardType.Number),
    )
    ComposerChoiceRow {
        ZapRaiserPresets.forEach { preset ->
            ComposerChoiceTile(
                title = compactSats(preset),
                selected = amount == preset,
                onClick = { model.updateZapRaiserAmount(preset) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** 1000 -> "1k", 21000 -> "21k": the presets are round thousands. */
private fun compactSats(sats: Long): String = if (sats % 1_000 == 0L) "${sats / 1_000}k" else sats.toString()
