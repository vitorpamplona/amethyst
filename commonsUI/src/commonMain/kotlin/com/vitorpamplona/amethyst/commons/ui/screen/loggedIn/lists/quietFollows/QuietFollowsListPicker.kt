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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.lists.quietFollows

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietDestination
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietFollowsUiState
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietFollowsViewModel
import com.vitorpamplona.amethyst.commons.model.nip51Lists.followSets.PeopleList
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.create
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_add_privately
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_add_privately_description
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_keep_following
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_keep_following_description
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_list_size
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_move_title
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_new_list
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_new_list_name
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_will_be_created
import com.vitorpamplona.amethyst.commons.ui.components.AdaptiveModal
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * Where Move sends people: the user's people lists, a new one, and the two choices that shape every
 * move (keep following, add privately). Picking a list closes the picker; the move itself stays on
 * the action bar's button so nothing is published by surprise.
 */
@Composable
fun QuietFollowsListPicker(
    state: QuietFollowsUiState,
    viewModel: QuietFollowsViewModel,
    onDismiss: () -> Unit,
) {
    val lists by viewModel.peopleLists.collectAsStateWithLifecycle()

    // A sheet on a phone, a dialog on a wide window.
    AdaptiveModal(onDismissRequest = onDismiss) { close ->
        ListPickerContent(
            selectedCount = state.selected.size,
            destination = state.destination,
            lists = lists,
            keepFollowing = state.keepFollowing,
            addPrivately = state.addPrivately,
            onChoose = {
                viewModel.setDestination(it)
                close()
            },
            onKeepFollowing = viewModel::setKeepFollowing,
            onAddPrivately = viewModel::setAddPrivately,
        )
    }
}

/** The picker's body, without the sheet or dialog around it, so it can be drawn on its own. */
@Composable
internal fun ListPickerContent(
    selectedCount: Int,
    destination: QuietDestination,
    lists: List<PeopleList>,
    keepFollowing: Boolean,
    addPrivately: Boolean,
    onChoose: (QuietDestination) -> Unit,
    onKeepFollowing: (Boolean) -> Unit,
    onAddPrivately: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(bottom = 16.dp)) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp)) {
            Text(
                pluralStringRes(Res.plurals.quiet_follows_move_title, selectedCount, selectedCount),
                style = MaterialTheme.typography.titleLarge,
            )
        }

        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            val pending = destination as? QuietDestination.NewList
            if (pending != null && lists.none { it.title.equals(pending.title, ignoreCase = true) }) {
                item(key = "pending") {
                    ListRow(
                        icon = MaterialSymbols.Groups,
                        title = pending.title,
                        subtitle = stringRes(Res.string.quiet_follows_will_be_created),
                        selected = true,
                        onClick = { onChoose(pending) },
                    )
                }
            }
            items(lists, key = { "list:${it.identifierTag}" }) { list ->
                val size = list.publicMembers.size + list.privateMembers.size
                ListRow(
                    icon = MaterialSymbols.Groups,
                    title = list.title,
                    subtitle = pluralStringRes(Res.plurals.quiet_follows_list_size, size, size),
                    selected = destination is QuietDestination.Existing && destination.dTag == list.identifierTag,
                    onClick = { onChoose(QuietDestination.Existing(list.identifierTag, list.title)) },
                )
            }
            item(key = "new") {
                NewListRow(onCreate = { onChoose(QuietDestination.NewList(it)) })
            }
        }

        Spacer(Modifier.height(12.dp))

        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            SwitchRow(
                stringRes(Res.string.quiet_follows_keep_following),
                stringRes(Res.string.quiet_follows_keep_following_description),
                keepFollowing,
                onKeepFollowing,
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            SwitchRow(
                stringRes(Res.string.quiet_follows_add_privately),
                stringRes(Res.string.quiet_follows_add_privately_description),
                addPrivately,
                onAddPrivately,
            )
        }
    }
}

@Composable
private fun ListRow(
    icon: MaterialSymbol,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ListTile(icon)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selected) {
            Icon(MaterialSymbols.Check, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ListTile(icon: MaterialSymbol) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

@Composable
private fun NewListRow(onCreate: (String) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }

    if (!editing) {
        Row(
            Modifier.fillMaxWidth().clickable { editing = true }.padding(horizontal = 24.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(MaterialSymbols.Add, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(16.dp))
            Text(stringRes(Res.string.quiet_follows_new_list), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        }
        return
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val submit = { if (name.isNotBlank()) onCreate(name.trim()) }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringRes(Res.string.quiet_follows_new_list_name)) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.weight(1f).focusRequester(focus),
        )
        FilledTonalButton(onClick = submit, enabled = name.isNotBlank()) {
            Text(stringRes(Res.string.create))
        }
    }
}

@Composable
private fun SwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(16.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}
