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
package com.vitorpamplona.amethyst.commons.ui.note.creators.contentWarning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add_sensitive_content_description_placeholder
import com.vitorpamplona.amethyst.commons.resources.composer_content_warning_spoiler
import com.vitorpamplona.amethyst.commons.resources.nudity
import com.vitorpamplona.amethyst.commons.resources.violence
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceRow
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileSpacing
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * The content warning option's tiles: a few common reasons to pick from, and the reason readers
 * see before the post opens. No header: [ContentWarningOptionCard] gives it one.
 */
@Composable
fun ContentSensitivityExplainer(
    description: String,
    onDescriptionChange: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ComposerTileSpacing)) {
        val reasons =
            listOf(
                stringRes(Res.string.nudity),
                stringRes(Res.string.violence),
                stringRes(Res.string.composer_content_warning_spoiler),
            )

        ComposerChoiceRow {
            reasons.forEach { reason ->
                val selected = description.trim().equals(reason, ignoreCase = true)
                ComposerChoiceTile(
                    title = reason,
                    selected = selected,
                    onClick = { onDescriptionChange(if (selected) "" else reason) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        ComposerTextTile(
            value = description,
            onValueChange = onDescriptionChange,
            placeholder = stringRes(Res.string.add_sensitive_content_description_placeholder),
        )
    }
}
