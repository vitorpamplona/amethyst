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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordCheck
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordRules
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetEditorViewModel
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_add_word
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_delete_explainer
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_delete_list
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_delete_title
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_hide_for_me_too
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_list_full
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_not_found
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_rename_or_edit_description
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_word_already_there
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_word_count
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_word_too_short
import com.vitorpamplona.amethyst.commons.resources.login_with_a_private_key_to_be_able_to_sign_events
import com.vitorpamplona.amethyst.commons.resources.more_options
import com.vitorpamplona.amethyst.commons.resources.quick_action_delete
import com.vitorpamplona.amethyst.commons.resources.read_only_user
import com.vitorpamplona.amethyst.commons.ui.components.AddButton
import com.vitorpamplona.amethyst.commons.ui.components.RemoveButton
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.rememberSafeImeInsets
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.ui.theme.HorzPadding
import com.vitorpamplona.amethyst.commons.ui.theme.StdPadding
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonColumn
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * The editor of one of the account's own sets: "Hide these for me too", its words with Remove, an
 * add field pinned above the keyboard, and an overflow menu. Each add and remove publishes at once.
 */
@Composable
fun MuteSetEditorScreen(
    dTag: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val viewModel: MuteSetEditorViewModel = rememberViewModel { MuteSetEditorViewModel(accountViewModel, dTag) }
    val set by viewModel.set.collectAsStateWithLifecycle()
    val isSubscribed by viewModel.isSubscribed.collectAsStateWithLifecycle()

    MuteSetEditor(
        set = set,
        isSubscribed = isSubscribed,
        isSwitching = viewModel.isSwitching,
        wordToAdd = viewModel.wordToAdd,
        onWordToAddChange = viewModel::onWordToAddChange,
        refusal = viewModel.refusal,
        canAdd = viewModel.canAdd,
        canSign = accountViewModel.isWriteable(),
        onReadOnly = { accountViewModel.toastManager.toast(Res.string.read_only_user, Res.string.login_with_a_private_key_to_be_able_to_sign_events) },
        onAdd = viewModel::addWord,
        onRemove = viewModel::removeWord,
        onSubscribedChange = viewModel::setSubscribed,
        onRename = { nav.nav(Route.MuteSetMetadataEdit(dTag)) },
        onDelete = { viewModel.delete(onDeleted = nav::popBack) },
        nav = nav,
    )
}

/**
 * The editor, from plain data. A null [set] is one the account's sets do not hold (deleted
 * elsewhere, or not loaded yet): the screen says so and offers nothing to change. When [canSign]
 * is false, every action that would sign calls [onReadOnly] instead.
 */
@Composable
fun MuteSetEditor(
    set: OwnedMuteSet?,
    isSubscribed: Boolean,
    isSwitching: Boolean,
    wordToAdd: String,
    onWordToAddChange: (String) -> Unit,
    refusal: MuteSetWordCheck.Refused?,
    canAdd: Boolean,
    canSign: Boolean,
    onReadOnly: () -> Unit,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit,
    onSubscribedChange: (Boolean) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    nav: INav,
) {
    var confirmingDelete by remember { mutableStateOf(false) }

    fun signing(action: () -> Unit) = if (canSign) action() else onReadOnly()

    Scaffold(
        topBar = {
            TopBarWithBackButton(
                caption = muteSetTitle(set?.title),
                nav = nav,
                actions = {
                    if (set != null) {
                        MuteSetEditorMenu(
                            onRename = onRename,
                            onDelete = { signing { confirmingDelete = true } },
                        )
                    }
                },
            )
        },
        bottomBar = {
            if (set != null) {
                Surface(
                    tonalElevation = 3.dp,
                    // A union rather than imePaddingSafe(), as Hidden Words does: see SafeImeInsets.
                    modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(rememberSafeImeInsets())),
                ) {
                    AddWordField(
                        wordToAdd = wordToAdd,
                        onWordToAddChange = onWordToAddChange,
                        refusal = refusal,
                        canAdd = canAdd,
                        onAdd = { signing(onAdd) },
                    )
                }
            }
        },
    ) { padding ->
        if (set == null) {
            MuteSetNotFound(Modifier.padding(padding))
        } else {
            MuteSetWords(
                set = set,
                isSubscribed = isSubscribed,
                isSwitching = isSwitching,
                onSubscribedChange = { subscribed -> signing { onSubscribedChange(subscribed) } },
                onRemove = { word -> signing { onRemove(word) } },
                modifier = Modifier.padding(padding),
            )
        }
    }

    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text(stringRes(Res.string.hidden_words_lists_delete_title)) },
            text = { Text(stringRes(Res.string.hidden_words_lists_delete_explainer)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingDelete = false
                        onDelete()
                    },
                ) {
                    Text(stringRes(Res.string.quick_action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) { Text(stringRes(Res.string.cancel)) }
            },
        )
    }
}

/** The editor's overflow menu. Entries that act on the list go here, one [DropdownMenuItem] each. */
@Composable
private fun MuteSetEditorMenu(
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }

    IconButton(onClick = { open = true }) {
        Icon(symbol = MaterialSymbols.MoreVert, contentDescription = stringRes(Res.string.more_options), modifier = Modifier.size(22.dp))
    }

    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        DropdownMenuItem(
            text = { Text(stringRes(Res.string.hidden_words_lists_rename_or_edit_description)) },
            onClick = {
                open = false
                onRename()
            },
        )
        DropdownMenuItem(
            text = { Text(stringRes(Res.string.hidden_words_lists_delete_list), color = MaterialTheme.colorScheme.error) },
            onClick = {
                open = false
                onDelete()
            },
        )
    }
}

/**
 * The switch, the count and the words, shown as the set holds them, including words another client
 * wrote that this one would refuse. A word repeated in the set is one row: Remove drops every copy.
 */
@Composable
private fun MuteSetWords(
    set: OwnedMuteSet,
    isSubscribed: Boolean,
    isSwitching: Boolean,
    onSubscribedChange: (Boolean) -> Unit,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val words = remember(set.words) { set.words.distinct() }

    LazyColumn(modifier = modifier.fillMaxSize()) {
        item(key = "hide-for-me-too") {
            MuteSetSwitchRow(
                title = stringRes(Res.string.hidden_words_lists_hide_for_me_too),
                checked = isSubscribed,
                enabled = !isSwitching,
                onCheckedChange = onSubscribedChange,
            )
            HorizontalDivider(thickness = DividerThickness)
        }
        item(key = "word-count") {
            SectionHeader(pluralStringRes(Res.plurals.hidden_words_lists_word_count, words.size, words.size))
        }
        items(words, key = { "word:$it" }) { word ->
            MuteSetWordRow(word, onRemove = { onRemove(word) })
            HorizontalDivider(thickness = DividerThickness)
        }
    }
}

@Composable
private fun MuteSetWordRow(
    word: String,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().then(StdPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(word, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        RemoveButton(onClick = onRemove)
    }
}

/** The add field: (+) and the keyboard's action both add. A refusal shows under it until the text changes. */
@Composable
private fun AddWordField(
    wordToAdd: String,
    onWordToAddChange: (String) -> Unit,
    refusal: MuteSetWordCheck.Refused?,
    canAdd: Boolean,
    onAdd: () -> Unit,
) {
    OutlinedTextField(
        value = wordToAdd,
        onValueChange = onWordToAddChange,
        label = { Text(stringRes(Res.string.hidden_words_lists_add_word)) },
        isError = refusal != null,
        supportingText = refusal?.let { { Text(refusalMessage(it)) } },
        modifier = Modifier.fillMaxWidth().padding(10.dp),
        keyboardOptions =
            KeyboardOptions(
                imeAction = ImeAction.Send,
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
            ),
        keyboardActions = KeyboardActions(onSend = { if (canAdd) onAdd() }),
        singleLine = true,
        trailingIcon = {
            AddButton(isActive = canAdd, modifier = HorzPadding, onClick = onAdd)
        },
    )
}

@Composable
private fun refusalMessage(refusal: MuteSetWordCheck.Refused): String =
    when (refusal) {
        MuteSetWordCheck.TooShort -> {
            pluralStringRes(Res.plurals.hidden_words_lists_word_too_short, MuteSetWordRules.MIN_WORD_LENGTH, MuteSetWordRules.MIN_WORD_LENGTH)
        }

        MuteSetWordCheck.AlreadyThere -> {
            stringRes(Res.string.hidden_words_lists_word_already_there)
        }

        MuteSetWordCheck.ListFull -> {
            val max = MuteSetWordRules.MAX_WORDS_PER_SET
            pluralStringRes(Res.plurals.hidden_words_lists_list_full, max, formatGrouped(max.toLong()))
        }
    }

@Composable
private fun MuteSetNotFound(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            text = stringRes(Res.string.hidden_words_lists_not_found),
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val previewSet =
    OwnedMuteSet(
        address = MuteSetEvent.createAddress("460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c", "giveaway"),
        title = "Crypto giveaway spam",
        description = null,
        words = listOf("claim-airdrop.xyz", "free-btc-giveaway.top", "Doubled-Your-BTC", "xy"),
        createdAt = TimeUtils.now() - 2 * TimeUtils.ONE_DAY,
    )

@Composable
private fun MuteSetEditorPreview(
    set: OwnedMuteSet? = previewSet,
    isSubscribed: Boolean = true,
    wordToAdd: String = "",
    refusal: MuteSetWordCheck.Refused? = null,
) {
    ThemeComparisonColumn {
        MuteSetEditor(
            set = set,
            isSubscribed = isSubscribed,
            isSwitching = false,
            wordToAdd = wordToAdd,
            onWordToAddChange = {},
            refusal = refusal,
            canAdd = wordToAdd.isNotBlank(),
            canSign = true,
            onReadOnly = {},
            onAdd = {},
            onRemove = {},
            onSubscribedChange = {},
            onRename = {},
            onDelete = {},
            nav = EmptyNav(),
        )
    }
}

@Preview
@Composable
fun MuteSetEditorSubscribedPreview() {
    MuteSetEditorPreview()
}

@Preview
@Composable
fun MuteSetEditorNotSubscribedPreview() {
    MuteSetEditorPreview(isSubscribed = false)
}

@Preview
@Composable
fun MuteSetEditorTooShortPreview() {
    MuteSetEditorPreview(wordToAdd = "ab", refusal = MuteSetWordCheck.TooShort)
}

@Preview
@Composable
fun MuteSetEditorAlreadyTherePreview() {
    MuteSetEditorPreview(wordToAdd = "Claim-Airdrop.xyz", refusal = MuteSetWordCheck.AlreadyThere)
}

@Preview
@Composable
fun MuteSetEditorListFullPreview() {
    MuteSetEditorPreview(wordToAdd = "one-too-many.example", refusal = MuteSetWordCheck.ListFull)
}

@Preview
@Composable
fun MuteSetEditorNotFoundPreview() {
    MuteSetEditorPreview(set = null)
}
