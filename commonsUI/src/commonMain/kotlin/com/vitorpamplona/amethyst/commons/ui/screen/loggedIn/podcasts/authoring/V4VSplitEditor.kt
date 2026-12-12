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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
import com.vitorpamplona.amethyst.commons.resources.podcast_value_lnaddress
import com.vitorpamplona.amethyst.commons.resources.podcast_value_lnaddress_hint
import com.vitorpamplona.amethyst.commons.resources.podcast_value_node_pubkey
import com.vitorpamplona.amethyst.commons.resources.podcast_value_node_pubkey_hint
import com.vitorpamplona.amethyst.commons.resources.podcast_value_recipient_name
import com.vitorpamplona.amethyst.commons.resources.podcast_value_remove_recipient
import com.vitorpamplona.amethyst.commons.resources.podcast_value_search_user
import com.vitorpamplona.amethyst.commons.resources.podcast_value_search_user_hint
import com.vitorpamplona.amethyst.commons.resources.podcast_value_split_percent
import com.vitorpamplona.amethyst.commons.resources.podcast_value_type_lnaddress
import com.vitorpamplona.amethyst.commons.resources.podcast_value_type_node
import com.vitorpamplona.amethyst.commons.resources.podcast_value_user_no_lnaddress
import com.vitorpamplona.amethyst.commons.resources.podcast_value_weight
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.note.BaseUserPicture
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.ShowUserSuggestionList
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.UserSuggestionState
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.backups.BarSegment
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.backups.SplitBar
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.BitcoinOrange
import com.vitorpamplona.amethyst.commons.ui.theme.Size40dp
import com.vitorpamplona.amethyst.commons.ui.theme.SuggestionListDefaultHeightPage
import com.vitorpamplona.amethyst.commons.ui.theme.allGoodColor
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * Editor for a Podcasting-2.0 value-for-value split. Recipients are added the Amethyst-native way —
 * search for a Nostr user and they're rendered with avatar + name, their lightning address resolved
 * automatically — with a manual "add address" fallback for raw lightning addresses or node keysend
 * destinations. Each recipient's share of incoming sats is shown live as a percentage of the total
 * weight. Drives a [V4VSplitEditorState]; the owning composer reads [V4VSplitEditorState.toPodcastValue].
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

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(
                symbol = MaterialSymbols.Bolt,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringRes(Res.string.podcast_value_for_value),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        if (state.recipients.isEmpty()) {
            Text(
                text = stringRes(Res.string.podcast_value_editor_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.grayText,
            )
        }

        val palette = splitPalette()
        if (state.recipients.isNotEmpty() && total > 0) {
            // The whole split at a glance: one segment per recipient, sized by its weight.
            SplitBar(
                segments =
                    state.recipients.mapIndexed { index, draft ->
                        BarSegment(draft.weightOrZero(), palette[index % palette.size])
                    },
            )
        }

        state.recipients.forEachIndexed { index, draft ->
            val color = palette[index % palette.size]
            if (draft.user.value != null) {
                UserRecipientCard(draft, total, color, accountViewModel, onRemove = { state.remove(draft) })
            } else {
                ManualRecipientCard(draft, total, color, onRemove = { state.remove(draft) })
            }
        }

        // Search a Nostr user to add (resolves their lightning address). Beautiful path.
        OutlinedTextField(
            value = search,
            onValueChange = { newValue ->
                search = newValue
                if (newValue.length > 2) userSuggestions.processCurrentWord(newValue) else userSuggestions.reset()
            },
            label = { Text(stringRes(Res.string.podcast_value_search_user)) },
            placeholder = { Text(stringRes(Res.string.podcast_value_search_user_hint)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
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
        TextButton(onClick = { state.addManual() }, modifier = Modifier.fillMaxWidth()) {
            Icon(symbol = MaterialSymbols.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text = stringRes(Res.string.podcast_value_add_address), modifier = Modifier.padding(start = 6.dp))
        }
    }
}

private fun RecipientDraft.weightOrZero(): Int =
    split.value
        .trim()
        .toIntOrNull()
        ?.coerceAtLeast(0) ?: 0

/** Segment colors of the split bar; each recipient card carries the matching dot. */
@Composable
private fun splitPalette(): List<Color> =
    listOf(
        MaterialTheme.colorScheme.primary,
        BitcoinOrange,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.allGoodColor,
        MaterialTheme.colorScheme.secondary,
    )

@Composable
private fun SplitDot(color: Color) {
    Box(
        Modifier
            .padding(end = 8.dp)
            .size(10.dp)
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
private fun RecipientShell(
    total: Int,
    draft: RecipientDraft,
    color: Color,
    onRemove: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    val weight = draft.weightOrZero()
    val percent = if (total > 0 && weight > 0) weight * 100 / total else 0

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SplitDot(color)
            content()
            Text(
                text = stringRes(Res.string.podcast_value_split_percent, percent),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = color,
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

        WeightAndFeeRow(draft, weight)
    }
}

@Composable
private fun UserRecipientCard(
    draft: RecipientDraft,
    total: Int,
    color: Color,
    accountViewModel: AccountViewModel,
    onRemove: () -> Unit,
) {
    val user = draft.user.value ?: return
    RecipientShell(total, draft, color, onRemove) {
        BaseUserPicture(user, Size40dp, accountViewModel = accountViewModel)
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            UsernameDisplay(user, accountViewModel = accountViewModel)
            val lud = user.lnAddress()
            Text(
                text = lud ?: stringRes(Res.string.podcast_value_user_no_lnaddress),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.grayText,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ManualRecipientCard(
    draft: RecipientDraft,
    total: Int,
    color: Color,
    onRemove: () -> Unit,
) {
    val isNode by draft.isNode

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val weight = draft.weightOrZero()
        val percent = if (total > 0 && weight > 0) weight * 100 / total else 0

        Row(verticalAlignment = Alignment.CenterVertically) {
            SplitDot(color)
            Text(
                text = stringRes(Res.string.podcast_value_split_percent, percent),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = color,
                modifier = Modifier.weight(1f),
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

        OutlinedTextField(
            value = draft.name.value,
            onValueChange = { draft.name.value = it },
            label = { Text(stringRes(Res.string.podcast_value_recipient_name)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !isNode,
                onClick = { draft.isNode.value = false },
                label = { Text(stringRes(Res.string.podcast_value_type_lnaddress)) },
            )
            FilterChip(
                selected = isNode,
                onClick = { draft.isNode.value = true },
                label = { Text(stringRes(Res.string.podcast_value_type_node)) },
            )
        }

        OutlinedTextField(
            value = draft.address.value,
            onValueChange = { draft.address.value = it },
            label = { Text(if (isNode) stringRes(Res.string.podcast_value_node_pubkey) else stringRes(Res.string.podcast_value_lnaddress)) },
            placeholder = {
                Text(if (isNode) stringRes(Res.string.podcast_value_node_pubkey_hint) else stringRes(Res.string.podcast_value_lnaddress_hint))
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            isError = draft.address.value.isBlank(),
        )

        WeightAndFeeRow(draft, weight)
    }
}

@Composable
private fun WeightAndFeeRow(
    draft: RecipientDraft,
    weight: Int,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = draft.split.value,
            onValueChange = { input -> draft.split.value = input.filter { it.isDigit() } },
            label = { Text(stringRes(Res.string.podcast_value_weight)) },
            modifier = Modifier.weight(1f),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = weight <= 0,
        )
        FilterChip(
            selected = draft.fee.value,
            onClick = { draft.fee.value = !draft.fee.value },
            label = { Text(stringRes(Res.string.podcast_value_fee)) },
        )
    }
}
