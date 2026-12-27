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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.podcasts.authoring

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.podcasts.RecipientDraft
import com.vitorpamplona.amethyst.commons.podcasts.V4VSplitEditorState
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.podcast_value_add_address
import com.vitorpamplona.amethyst.commons.resources.podcast_value_editor_hint
import com.vitorpamplona.amethyst.commons.resources.podcast_value_fee
import com.vitorpamplona.amethyst.commons.resources.podcast_value_for_value
import com.vitorpamplona.amethyst.commons.resources.podcast_value_lnaddress_hint
import com.vitorpamplona.amethyst.commons.resources.podcast_value_node_pubkey_hint
import com.vitorpamplona.amethyst.commons.resources.podcast_value_recipient_name
import com.vitorpamplona.amethyst.commons.resources.podcast_value_remove_recipient
import com.vitorpamplona.amethyst.commons.resources.podcast_value_search_user_hint
import com.vitorpamplona.amethyst.commons.resources.podcast_value_split_percent
import com.vitorpamplona.amethyst.commons.resources.podcast_value_type_lnaddress
import com.vitorpamplona.amethyst.commons.resources.podcast_value_type_node
import com.vitorpamplona.amethyst.commons.resources.podcast_value_user_no_lnaddress
import com.vitorpamplona.amethyst.commons.resources.podcast_value_weight
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.note.BaseUserPicture
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.ShowUserSuggestionList
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.UserSuggestionState
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.Size40dp
import com.vitorpamplona.amethyst.commons.ui.theme.SuggestionListDefaultHeightPage
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * Editor for a Podcasting-2.0 value-for-value split, as a form section. Recipients are added the
 * Amethyst-native way — search for a Nostr user and they're rendered with avatar + name, their
 * lightning address resolved automatically — with a manual "add address" fallback for raw lightning
 * addresses or node keysend destinations. Each recipient is a tonal card showing its live share of
 * incoming sats as a percentage of the total weight. Drives a [V4VSplitEditorState]; the owning
 * composer reads [V4VSplitEditorState.toPodcastValue].
 */
@Composable
fun V4VSplitEditor(
    state: V4VSplitEditorState,
    accountViewModel: AccountViewModel,
) {
    val total = state.totalSplit()
    val userSuggestions =
        remember { UserSuggestionState(accountViewModel.account, accountViewModel.nip05ClientBuilder()) }
    var search by remember { mutableStateOf("") }

    FormSection(
        title = stringRes(Res.string.podcast_value_for_value),
        subtitle = if (state.recipients.isEmpty()) stringRes(Res.string.podcast_value_editor_hint) else null,
    ) {
        state.recipients.forEach { draft ->
            if (draft.user.value != null) {
                UserRecipientCard(draft, total, accountViewModel, onRemove = { state.remove(draft) })
            } else {
                ManualRecipientCard(draft, total, onRemove = { state.remove(draft) })
            }
        }

        // Search a Nostr user to add (resolves their lightning address). The main path.
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FormTextField(
                value = search,
                onValueChange = { newValue ->
                    search = newValue
                    if (newValue.length > 2) userSuggestions.processCurrentWord(newValue) else userSuggestions.reset()
                },
                placeholder = stringRes(Res.string.podcast_value_search_user_hint),
                leadingIcon = MaterialSymbols.PersonAdd,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
            )

            if (search.length > 2) {
                ShowUserSuggestionList(
                    userSuggestions = userSuggestions,
                    onSelect = { user ->
                        val added = state.addUser(user)
                        if (!added) {
                            accountViewModel.toastManager.toast(
                                Res.string.podcast_value_for_value,
                                Res.string.podcast_value_user_no_lnaddress,
                            )
                        }
                        search = ""
                        userSuggestions.reset()
                    },
                    accountViewModel = accountViewModel,
                    modifier = SuggestionListDefaultHeightPage,
                )
            }

            // Fallback for raw destinations (a node pubkey for keysend, or a non-Nostr lightning address).
            TextButton(onClick = { state.addManual() }) {
                Icon(symbol = MaterialSymbols.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(text = stringRes(Res.string.podcast_value_add_address), modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}

private fun sharePercent(
    draft: RecipientDraft,
    total: Int,
): Pair<Int, Int> {
    val weight =
        draft.split.value
            .trim()
            .toIntOrNull() ?: 0
    val percent = if (total > 0 && weight > 0) weight * 100 / total else 0
    return weight to percent
}

/** A recipient's tonal card: [header] (who), then its share, a remove button and the weight / fee row. */
@Composable
private fun RecipientCard(
    draft: RecipientDraft,
    total: Int,
    onRemove: () -> Unit,
    header: @Composable RowScope.() -> Unit,
    body: @Composable () -> Unit = {},
) {
    val (weight, percent) = sharePercent(draft, total)
    FormCard {
        Column(
            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                header()
                Text(
                    text = stringRes(Res.string.podcast_value_split_percent, percent),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                IconButton(onClick = onRemove) {
                    Icon(
                        symbol = MaterialSymbols.Delete,
                        contentDescription = stringRes(Res.string.podcast_value_remove_recipient),
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                body()
                WeightAndFeeRow(draft, weight)
            }
        }
    }
}

@Composable
private fun UserRecipientCard(
    draft: RecipientDraft,
    total: Int,
    accountViewModel: AccountViewModel,
    onRemove: () -> Unit,
) {
    val user = draft.user.value ?: return
    RecipientCard(draft, total, onRemove, header = {
        BaseUserPicture(user, Size40dp, accountViewModel = accountViewModel)
        Column(modifier = Modifier.weight(1f)) {
            UsernameDisplay(user, accountViewModel = accountViewModel)
            val lud = user.lnAddress()
            Text(
                text = lud ?: stringRes(Res.string.podcast_value_user_no_lnaddress),
                style = MaterialTheme.typography.labelSmall,
                color = if (lud == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.grayText,
                maxLines = 1,
            )
        }
    })
}

@Composable
private fun ManualRecipientCard(
    draft: RecipientDraft,
    total: Int,
    onRemove: () -> Unit,
) {
    val isNode by draft.isNode

    RecipientCard(draft, total, onRemove, header = {
        // Lightning address vs node keysend: the type picks which address the field below takes.
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !isNode,
                onClick = { draft.isNode.value = false },
                label = { Text(stringRes(Res.string.podcast_value_type_lnaddress)) },
                shape = RoundedCornerShape(50),
            )
            FilterChip(
                selected = isNode,
                onClick = { draft.isNode.value = true },
                label = { Text(stringRes(Res.string.podcast_value_type_node)) },
                shape = RoundedCornerShape(50),
            )
        }
    }) {
        FormTextField(
            value = draft.address.value,
            onValueChange = { draft.address.value = it },
            placeholder = stringRes(if (isNode) Res.string.podcast_value_node_pubkey_hint else Res.string.podcast_value_lnaddress_hint),
            leadingIcon = if (isNode) MaterialSymbols.Dns else MaterialSymbols.Bolt,
            isError = draft.address.value.isBlank(),
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = if (isNode) KeyboardType.Ascii else KeyboardType.Email,
                ),
        )

        FormTextField(
            value = draft.name.value,
            onValueChange = { draft.name.value = it },
            placeholder = stringRes(Res.string.podcast_value_recipient_name),
            leadingIcon = MaterialSymbols.Person,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        )
    }
}

@Composable
private fun WeightAndFeeRow(
    draft: RecipientDraft,
    weight: Int,
) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LabeledField(Res.string.podcast_value_weight, modifier = Modifier.weight(1f)) {
            FormTextField(
                value = draft.split.value,
                onValueChange = { input -> draft.split.value = input.filter { it.isDigit() } },
                placeholder = "50",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = weight <= 0,
            )
        }
        FilterChip(
            selected = draft.fee.value,
            onClick = { draft.fee.value = !draft.fee.value },
            label = { Text(stringRes(Res.string.podcast_value_fee)) },
            leadingIcon = if (draft.fee.value) ({ Icon(MaterialSymbols.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }) else null,
            shape = RoundedCornerShape(50),
            modifier = Modifier.padding(bottom = 12.dp),
        )
    }
}
