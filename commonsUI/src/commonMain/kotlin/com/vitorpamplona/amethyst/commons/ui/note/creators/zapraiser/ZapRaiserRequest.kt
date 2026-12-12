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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.hashtags.CustomHashTagIcons
import com.vitorpamplona.amethyst.commons.hashtags.Lightning
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.model.composer.IZapRaiser
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.sats_to_complete
import com.vitorpamplona.amethyst.commons.resources.zapraiser
import com.vitorpamplona.amethyst.commons.resources.zapraiser_explainer
import com.vitorpamplona.amethyst.commons.resources.zapraiser_target_amount_in_sats
import com.vitorpamplona.amethyst.commons.ui.note.creators.ComposerPanelHeader
import com.vitorpamplona.amethyst.commons.ui.note.creators.ReadersSee
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.Size20Modifier
import com.vitorpamplona.amethyst.commons.ui.theme.fundraiserProgressColor
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText

@Composable
fun ZapRaiserRequest(
    titleText: String? = null,
    model: IZapRaiser,
) {
    Column {
        ComposerPanelHeader(
            title = titleText ?: stringRes(Res.string.zapraiser),
            explanation = stringRes(Res.string.zapraiser_explainer),
            icon = {
                Icon(
                    imageVector = CustomHashTagIcons.Lightning,
                    null,
                    modifier = Size20Modifier,
                    tint = Color.Unspecified,
                )
            },
        )

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            label = { Text(text = stringRes(Res.string.zapraiser_target_amount_in_sats)) },
            modifier = Modifier.fillMaxWidth(),
            value =
                if (model.zapRaiserAmount.value != null) {
                    model.zapRaiserAmount.value.toString()
                } else {
                    ""
                },
            onValueChange = {
                val _ =
                    runCatching {
                        if (it.isEmpty()) {
                            model.updateZapRaiserAmount(null)
                        } else {
                            model.updateZapRaiserAmount(it.toLongOrNull())
                        }
                    }
            },
            placeholder = {
                Text(
                    text = "1000",
                    color = MaterialTheme.colorScheme.placeholderText,
                )
            },
            keyboardOptions =
                KeyboardOptions.Default.copy(
                    keyboardType = KeyboardType.Number,
                ),
            singleLine = true,
        )

        model.zapRaiserAmount.value?.let { target ->
            ReadersSee {
                // A fresh post starts at 0%: the bar and line the feed draws under a zapraiser.
                LinearProgressIndicator(
                    progress = { 0f },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                    color = MaterialTheme.colorScheme.fundraiserProgressColor,
                    gapSize = 0.dp,
                    strokeCap = StrokeCap.Square,
                    drawStopIndicator = {},
                )
                Text(
                    text = stringRes(Res.string.sats_to_complete, "0%", target.toString()),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                )
            }
        }
    }
}
