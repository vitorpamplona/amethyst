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

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetFormOutcome
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetMetadataViewModel
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.create
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_copies_your_hidden_words
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_description_optional
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_edit_list
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_name
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_new_list
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_public_notice
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_start_from_my_hidden_words
import com.vitorpamplona.amethyst.commons.resources.login_with_a_private_key_to_be_able_to_sign_events
import com.vitorpamplona.amethyst.commons.resources.read_only_user
import com.vitorpamplona.amethyst.commons.resources.save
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
        onReadOnly = { accountViewModel.toastManager.toast(Res.string.read_only_user, Res.string.login_with_a_private_key_to_be_able_to_sign_events) },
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
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(start = 10.dp, end = 10.dp, top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding())
                .consumeWindowInsets(pad)
                .imePaddingSafe(),
        ) {
            item(key = "name") {
                OutlinedTextField(
                    value = name,
                    onValueChange = onNameChange,
                    label = { Text(stringRes(Res.string.hidden_words_lists_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions.Default.copy(capitalization = KeyboardCapitalization.Sentences),
                    textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
            }
            item(key = "description") {
                OutlinedTextField(
                    value = description,
                    onValueChange = onDescriptionChange,
                    label = { Text(stringRes(Res.string.hidden_words_lists_description_optional)) },
                    minLines = 2,
                    keyboardOptions = KeyboardOptions.Default.copy(capitalization = KeyboardCapitalization.Sentences),
                    textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
            }
            if (isNewList && wordsToCopy > 0) {
                item(key = "start-from-hidden-words") {
                    MuteSetSwitchRow(
                        title = stringRes(Res.string.hidden_words_lists_start_from_my_hidden_words),
                        supporting = pluralStringRes(Res.plurals.hidden_words_lists_copies_your_hidden_words, wordsToCopy, wordsToCopy),
                        checked = startFromHiddenWords,
                        onCheckedChange = onStartFromHiddenWordsChange,
                    )
                }
            }
            if (isNewList) {
                item(key = "public-notice") {
                    Text(
                        text = stringRes(Res.string.hidden_words_lists_public_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp),
                    )
                }
            }
        }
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
