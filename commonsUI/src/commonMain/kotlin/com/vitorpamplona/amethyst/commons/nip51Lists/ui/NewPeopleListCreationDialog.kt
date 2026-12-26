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
package com.vitorpamplona.amethyst.commons.nip51Lists.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.follow_set_copy_action_btn_label
import com.vitorpamplona.amethyst.commons.resources.follow_set_copy_desc_label
import com.vitorpamplona.amethyst.commons.resources.follow_set_copy_name_label
import com.vitorpamplona.amethyst.commons.resources.follow_set_creation_action_btn_label
import com.vitorpamplona.amethyst.commons.resources.follow_set_creation_desc_label
import com.vitorpamplona.amethyst.commons.resources.follow_set_creation_dialog_title
import com.vitorpamplona.amethyst.commons.resources.follow_set_creation_name_label
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldSpacing
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.stringRes
import org.jetbrains.compose.resources.StringResource

@Composable
fun NewPeopleListCreationDialog(
    title: StringResource = Res.string.follow_set_creation_dialog_title,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit,
    onCreateList: (name: String, description: String?) -> Unit,
) {
    val newListName = remember { mutableStateOf("") }
    val newListDescription = remember { mutableStateOf<String?>(null) }

    AlertDialog(
        modifier = modifier,
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text(text = stringRes(title)) },
        text = {
            Column(
                modifier = Modifier.keyboardVerticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(FormFieldSpacing),
            ) {
                LabeledField(Res.string.follow_set_creation_name_label) {
                    FormTextField(
                        value = newListName.value,
                        onValueChange = { newListName.value = it },
                        keyboardOptions =
                            KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Next,
                            ),
                    )
                }
                LabeledField(Res.string.follow_set_creation_desc_label) {
                    FormProseField(
                        value = newListDescription.value ?: "",
                        onValueChange = { newListDescription.value = it },
                        minLines = 2,
                        maxLines = 4,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onCreateList(newListName.value, newListDescription.value)
                    onDismiss()
                },
            ) {
                Text(stringRes(Res.string.follow_set_creation_action_btn_label))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringRes(Res.string.cancel))
            }
        },
    )
}

/**
 * Copies a list (people or bookmarks) under a new name and description. Each field shows what
 * the copy keeps when it is left untouched: [currentName] and [currentDescription].
 */
@Composable
internal fun CloneListDialog(
    title: StringResource,
    currentName: String,
    currentDescription: String?,
    newName: String?,
    newDescription: String?,
    onNameChange: (String?) -> Unit,
    onDescriptionChange: (String?) -> Unit,
    onClone: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text(text = stringRes(title)) },
        text = {
            Column(
                modifier = Modifier.keyboardVerticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(FormFieldSpacing),
            ) {
                LabeledField(Res.string.follow_set_copy_name_label) {
                    FormTextField(
                        value = newName ?: "",
                        onValueChange = onNameChange,
                        placeholder = currentName.ifBlank { null },
                        keyboardOptions =
                            KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Next,
                            ),
                    )
                }
                LabeledField(Res.string.follow_set_copy_desc_label) {
                    FormProseField(
                        value = newDescription ?: "",
                        onValueChange = onDescriptionChange,
                        placeholder = currentDescription?.ifBlank { null },
                        minLines = 2,
                        maxLines = 4,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onClone()
                    onDismiss()
                },
            ) {
                Text(stringRes(Res.string.follow_set_copy_action_btn_label))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringRes(Res.string.cancel))
            }
        },
    )
}
