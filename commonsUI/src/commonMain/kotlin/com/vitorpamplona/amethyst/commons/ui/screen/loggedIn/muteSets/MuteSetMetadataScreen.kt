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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.muteSets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetFormOutcome
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetMetadataViewModel
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.create
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_copies_your_hidden_words
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_description_hint
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_description_optional
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_edit_list
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_name
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_new_list
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_public_notice
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_start_from_my_hidden_words
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldShape
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormSwitchRow
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ActionTopBar
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonColumn
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * Creates one of the account's mute sets when [dTag] is null, else renames that set and edits its
 * description. A created set replaces the form with its editor, so Back from there returns to the
 * hub rather than to an emptied form.
 */
@Composable
fun MuteSetMetadataScreen(
    dTag: String?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val viewModel: MuteSetMetadataViewModel = rememberViewModel { MuteSetMetadataViewModel(accountViewModel, dTag) }
    val wordsToCopy by viewModel.wordsToCopy.collectAsStateWithLifecycle()

    MuteSetForm(
        isNewList = viewModel.isNewList,
        name = viewModel.name,
        onNameChange = { viewModel.name = it },
        description = viewModel.description,
        onDescriptionChange = { viewModel.description = it },
        wordsToCopy = wordsToCopy.size,
        startFromHiddenWords = viewModel.startFromHiddenWords,
        onStartFromHiddenWordsChange = { viewModel.startFromHiddenWords = it },
        canSave = viewModel.canSave,
        isSaving = viewModel.isSaving,
        canSign = accountViewModel.isWriteable(),
        onReadOnly = accountViewModel::toastReadOnly,
        onCancel = nav::popBack,
        onSave = {
            viewModel.save { outcome ->
                when (outcome) {
                    is MuteSetFormOutcome.Created -> nav.popUpTo(Route.MuteSetEditor(outcome.identifier), Route.MuteSetMetadataEdit::class)
                    MuteSetFormOutcome.Saved -> nav.popBack()
                    MuteSetFormOutcome.NotSaved -> Unit
                }
            }
        },
    )
}

/**
 * The form, from plain data. [wordsToCopy] is how many of the account's own hidden words a new set
 * would start with; with none, "Start from my hidden words" is left out. When [canSign] is false,
 * Create or Save calls [onReadOnly] instead of [onSave].
 */
@Composable
fun MuteSetForm(
    isNewList: Boolean,
    name: String,
    onNameChange: (String) -> Unit,
    description: String,
    onDescriptionChange: (String) -> Unit,
    wordsToCopy: Int,
    startFromHiddenWords: Boolean,
    onStartFromHiddenWordsChange: (Boolean) -> Unit,
    canSave: Boolean,
    isSaving: Boolean,
    canSign: Boolean,
    onReadOnly: () -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    Scaffold(
        topBar = {
            ActionTopBar(
                postRes = if (isNewList) Res.string.create else Res.string.save,
                titleRes = if (isNewList) Res.string.hidden_words_lists_new_list else Res.string.hidden_words_lists_edit_list,
                isActive = { canSave },
                isBusy = { isSaving },
                onCancel = onCancel,
                onPost = { if (canSign) onSave() else onReadOnly() },
            )
        },
    ) { pad ->
        Surface(
            modifier =
                Modifier
                    .padding(pad)
                    .consumeWindowInsets(pad)
                    .imePaddingSafe(),
        ) {
            FormScreenColumn {
                FormSection {
                    if (isNewList) {
                        PublicListNotice(stringRes(Res.string.hidden_words_lists_public_notice))
                    }

                    LabeledField(Res.string.hidden_words_lists_name) {
                        FormTextField(
                            value = name,
                            onValueChange = onNameChange,
                            textStyle = contentDirection(),
                            keyboardOptions =
                                KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Sentences,
                                    imeAction = ImeAction.Next,
                                ),
                        )
                    }

                    LabeledField(
                        label = Res.string.hidden_words_lists_description_optional,
                        helper = stringRes(Res.string.hidden_words_lists_description_hint),
                    ) {
                        FormProseField(
                            value = description,
                            onValueChange = onDescriptionChange,
                            textStyle = contentDirection(),
                            minLines = 2,
                            maxLines = 6,
                        )
                    }
                }

                if (isNewList && wordsToCopy > 0) {
                    FormCard {
                        FormSwitchRow(
                            title = stringRes(Res.string.hidden_words_lists_start_from_my_hidden_words),
                            subtitle = pluralStringRes(Res.plurals.hidden_words_lists_copies_your_hidden_words, wordsToCopy, wordsToCopy),
                            icon = MaterialSymbols.ContentCopy,
                            checked = startFromHiddenWords,
                            onCheckedChange = onStartFromHiddenWordsChange,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun contentDirection() = MaterialTheme.typography.bodyLarge.merge(TextStyle(textDirection = TextDirection.Content))

/** A tonal note with a globe: lists are public, and subscribers get matching posts hidden. */
@Composable
private fun PublicListNotice(text: String) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(FormFieldShape)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            symbol = MaterialSymbols.Public,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MuteSetFormPreview(
    isNewList: Boolean = true,
    name: String = "",
    description: String = "",
    wordsToCopy: Int = 0,
    startFromHiddenWords: Boolean = false,
) {
    ThemeComparisonColumn {
        MuteSetForm(
            isNewList = isNewList,
            name = name,
            onNameChange = {},
            description = description,
            onDescriptionChange = {},
            wordsToCopy = wordsToCopy,
            startFromHiddenWords = startFromHiddenWords,
            onStartFromHiddenWordsChange = {},
            canSave = name.isNotBlank(),
            isSaving = false,
            canSign = true,
            onReadOnly = {},
            onCancel = {},
            onSave = {},
        )
    }
}

@Preview
@Composable
fun MuteSetFormEmptyPreview() {
    MuteSetFormPreview()
}

@Preview
@Composable
fun MuteSetFormStartFromHiddenWordsPreview() {
    MuteSetFormPreview(name = "Crypto giveaway spam", wordsToCopy = 18, startFromHiddenWords = true)
}

@Preview
@Composable
fun MuteSetFormRenamePreview() {
    MuteSetFormPreview(isNewList = false, name = "Crypto giveaway spam", description = "Fake airdrops and wallet drainers.")
}
