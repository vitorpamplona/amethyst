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
package com.vitorpamplona.amethyst.commons.nip32Labeling.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add_hashtag_label_confirm
import com.vitorpamplona.amethyst.commons.resources.add_hashtag_label_explainer
import com.vitorpamplona.amethyst.commons.resources.add_hashtag_label_field
import com.vitorpamplona.amethyst.commons.resources.add_hashtag_label_title
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldSpacing
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText

/**
 * Asks for a hashtag to label a post with (NIP-32, `#t` namespace). The typed text is
 * normalized the way hashtag feeds store tags: leading `#` and whitespace stripped,
 * lowercased. Confirm (or the keyboard's Done key) hands that value to [onConfirm] and closes
 * through [onDismiss].
 */
@Composable
fun HashtagLabelDialog(
    onConfirm: (hashtag: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var hashtag by remember { mutableStateOf("") }

    // Strip the leading '#', drop whitespace and lowercase so the stored label matches the
    // hashtag-feed convention. A blank result disables the confirm button.
    val sanitized =
        hashtag
            .trim()
            .removePrefix("#")
            .filterNot { it.isWhitespace() }
            .lowercase()

    val confirm: () -> Unit = {
        if (sanitized.isNotEmpty()) {
            onConfirm(sanitized)
            onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        // The field's fill is surfaceContainerHigh, so the dialog sits a step below it.
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        icon = { Icon(MaterialSymbols.Tag, contentDescription = null) },
        title = { Text(stringRes(Res.string.add_hashtag_label_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(FormFieldSpacing)) {
                // Labeling is public: keep the explanation visible, as one quiet line.
                Text(
                    text = stringRes(Res.string.add_hashtag_label_explainer),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.grayText,
                )
                val fieldDescription = stringRes(Res.string.add_hashtag_label_field)
                FormTextField(
                    value = hashtag,
                    onValueChange = { hashtag = it },
                    modifier = Modifier.semantics { contentDescription = fieldDescription },
                    placeholder = "nostr",
                    prefix = "#",
                    keyboardOptions =
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            imeAction = ImeAction.Done,
                        ),
                    keyboardActions = KeyboardActions(onDone = { confirm() }),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = sanitized.isNotEmpty(),
                onClick = confirm,
            ) {
                Text(stringRes(Res.string.add_hashtag_label_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringRes(Res.string.cancel))
            }
        },
    )
}
