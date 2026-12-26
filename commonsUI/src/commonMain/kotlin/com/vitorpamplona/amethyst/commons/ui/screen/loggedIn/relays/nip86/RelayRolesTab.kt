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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.nip86

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nip43RelayMembers.ui.RelayRoleChip
import com.vitorpamplona.amethyst.commons.relays.nip86.RelayManagementViewModel
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.concord_role_editor_delete
import com.vitorpamplona.amethyst.commons.resources.concord_role_editor_edit
import com.vitorpamplona.amethyst.commons.resources.concord_role_editor_name
import com.vitorpamplona.amethyst.commons.resources.concord_role_editor_new
import com.vitorpamplona.amethyst.commons.resources.concord_role_editor_title
import com.vitorpamplona.amethyst.commons.resources.description
import com.vitorpamplona.amethyst.commons.resources.relay_group_assign_role
import com.vitorpamplona.amethyst.commons.resources.relay_management_cancel
import com.vitorpamplona.amethyst.commons.resources.relay_management_confirm
import com.vitorpamplona.amethyst.commons.resources.relay_management_delete_role_message
import com.vitorpamplona.amethyst.commons.resources.relay_management_no_roles
import com.vitorpamplona.amethyst.commons.resources.relay_management_remove
import com.vitorpamplona.amethyst.commons.resources.relay_management_role_color
import com.vitorpamplona.amethyst.commons.resources.relay_management_role_order
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldSpacing
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormSwitchRow
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.note.ClickableUserPicture
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip43RelayMembers.roles.RelayRole
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Method

/** The relay's NIP-43 roles, who holds each, and NIP-86's calls to change both. */
@Composable
internal fun RelayRolesTab(
    viewModel: RelayManagementViewModel,
    supportedMethods: List<String>,
    accountViewModel: AccountViewModel,
) {
    val roster by viewModel.roster.collectAsState()
    val roles =
        remember(roster) {
            // A role a member holds without a published definition still shows, by its id.
            val undefined =
                roster.members
                    .flatMap { it.roles }
                    .distinct()
                    .filter { it !in roster.roles }
            (roster.roles.values + undefined.map { RelayRole(it) })
                .sortedWith(compareBy({ it.order ?: Int.MAX_VALUE }, { it.label ?: it.id }))
        }

    val holders = remember(roster, roles) { roles.associate { it.id to roster.membersWith(it.id) } }

    var editing by remember { mutableStateOf<RelayRole?>(null) }
    var creating by remember { mutableStateOf(false) }
    var assigning by remember { mutableStateOf<RelayRole?>(null) }
    var deleting by remember { mutableStateOf<RelayRole?>(null) }

    LazyColumn(
        contentPadding = PaddingValues(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            SectionHeaderWithAdd(
                stringRes(Res.string.concord_role_editor_title),
                showAdd = supportedMethods.contains(Nip86Method.CREATE_ROLE),
                onAdd = { creating = true },
            )
        }

        if (roles.isEmpty()) {
            item { EmptyListMessage(stringRes(Res.string.relay_management_no_roles)) }
        } else {
            roles.forEach { role ->
                item(key = "role:${role.id}", contentType = "role") {
                    RoleCard(
                        role = role,
                        onEdit = { editing = role }.takeIf { supportedMethods.contains(Nip86Method.EDIT_ROLE) },
                        onDelete = { deleting = role }.takeIf { supportedMethods.contains(Nip86Method.DELETE_ROLE) },
                        onAssign = { assigning = role }.takeIf { supportedMethods.contains(Nip86Method.ASSIGN_ROLE) },
                    )
                }
                // Each its own row: a relay's member role may be held by thousands.
                items(holders[role.id].orEmpty(), key = { "member:${role.id}:$it" }, contentType = { "member" }) { member ->
                    RoleMember(
                        member = member,
                        onUnassign = { viewModel.unassignRole(member, role.id) }.takeIf { supportedMethods.contains(Nip86Method.UNASSIGN_ROLE) },
                        accountViewModel = accountViewModel,
                    )
                }
            }
        }
    }

    if (creating) {
        RoleDialog(
            title = stringRes(Res.string.concord_role_editor_new),
            role = remember { RelayRole(RandomInstance.randomChars(8)) },
            onConfirm = {
                viewModel.createRole(it)
                creating = false
            },
            onDismiss = { creating = false },
        )
    }

    editing?.let { role ->
        RoleDialog(
            title = stringRes(Res.string.concord_role_editor_edit),
            role = role,
            onConfirm = {
                viewModel.editRole(it)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }

    assigning?.let { role ->
        UserSearchDialog(
            title = stringRes(Res.string.relay_group_assign_role, role.label ?: role.id),
            onConfirm = { user, _ ->
                viewModel.assignRole(user.pubkeyHex, role.id)
                assigning = null
            },
            onDismiss = { assigning = null },
            accountViewModel = accountViewModel,
            askReason = false,
        )
    }

    deleting?.let { role ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringRes(Res.string.concord_role_editor_delete)) },
            text = { Text(stringRes(Res.string.relay_management_delete_role_message, role.label ?: role.id)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteRole(role.id)
                        deleting = null
                    },
                ) {
                    Text(stringRes(Res.string.concord_role_editor_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringRes(Res.string.relay_management_cancel))
                }
            },
        )
    }
}

@Composable
private fun RoleCard(
    role: RelayRole,
    onEdit: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onAssign: (() -> Unit)?,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 8.dp).fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f)) { RelayRoleChip(role) }
                onAssign?.let {
                    IconButton(onClick = it) {
                        Icon(
                            MaterialSymbols.PersonAdd,
                            contentDescription = stringRes(Res.string.relay_group_assign_role, role.label ?: role.id),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                onEdit?.let {
                    IconButton(onClick = it) {
                        Icon(
                            MaterialSymbols.Edit,
                            contentDescription = stringRes(Res.string.concord_role_editor_edit),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                onDelete?.let {
                    IconButton(onClick = it) {
                        Icon(
                            MaterialSymbols.Delete,
                            contentDescription = stringRes(Res.string.concord_role_editor_delete),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            role.description?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 12.dp))
            }
        }
    }
}

@Composable
private fun RoleMember(
    member: HexKey,
    onUnassign: (() -> Unit)?,
    accountViewModel: AccountViewModel,
) {
    val user = remember(member) { accountViewModel.account.cache.getOrCreateUser(member) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ClickableUserPicture(user, 30.dp, accountViewModel = accountViewModel, onClick = null)
        Row(Modifier.weight(1f)) { UsernameDisplay(user, accountViewModel = accountViewModel) }
        onUnassign?.let {
            IconButton(onClick = it) {
                Icon(
                    MaterialSymbols.Close,
                    contentDescription = stringRes(Res.string.relay_management_remove),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/** Edits [role]'s words, hue and place in the list. Its id stays: that is what members hold. */
@Composable
private fun RoleDialog(
    title: String,
    role: RelayRole,
    onConfirm: (RelayRole) -> Unit,
    onDismiss: () -> Unit,
) {
    var label by remember { mutableStateOf(role.label ?: "") }
    var description by remember { mutableStateOf(role.description ?: "") }
    var hue by remember { mutableStateOf(role.color) }
    var order by remember { mutableStateOf(role.order?.toString() ?: "") }

    val edited =
        RelayRole(
            id = role.id,
            label = label.trim().ifEmpty { null },
            description = description.trim().ifEmpty { null },
            color = hue,
            order = order.toIntOrNull(),
        )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text(title) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(FormFieldSpacing),
                modifier = Modifier.keyboardVerticalScroll(rememberScrollState()),
            ) {
                // A live preview of the chip members will wear.
                if (edited.label != null) RelayRoleChip(edited)
                LabeledField(Res.string.concord_role_editor_name) {
                    FormProseField(
                        value = label,
                        onValueChange = { label = it },
                        minLines = 1,
                        maxLines = 1,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    )
                }
                LabeledField(Res.string.description) {
                    FormProseField(
                        value = description,
                        onValueChange = { description = it },
                        minLines = 2,
                        maxLines = 5,
                    )
                }
                FormCard {
                    FormSwitchRow(
                        title = stringRes(Res.string.relay_management_role_color),
                        checked = hue != null,
                        onCheckedChange = { hue = if (it) RelayRole.MIN_HUE else null },
                    )
                    hue?.let {
                        // Deprecated: the SliderState overload holds the value differently: not a drop-in.
                        @Suppress("DEPRECATION")
                        Slider(
                            value = it.toFloat(),
                            onValueChange = { value -> hue = value.toInt() },
                            valueRange = RelayRole.MIN_HUE.toFloat()..RelayRole.MAX_HUE.toFloat(),
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                        )
                    }
                }
                LabeledField(Res.string.relay_management_role_order, isError = order.isNotEmpty() && edited.order == null) {
                    FormTextField(
                        value = order,
                        onValueChange = { typed -> order = typed.filter { it.isDigit() || it == '-' } },
                        leadingIcon = MaterialSymbols.FormatListNumbered,
                        placeholder = "1",
                        isError = order.isNotEmpty() && edited.order == null,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(edited) },
                enabled = edited.label != null && (order.isEmpty() || edited.order != null),
            ) {
                Text(stringRes(Res.string.relay_management_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringRes(Res.string.relay_management_cancel))
            }
        },
    )
}
