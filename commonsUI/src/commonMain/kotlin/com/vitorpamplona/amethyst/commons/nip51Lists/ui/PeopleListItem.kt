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

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.nip51Lists.followSets.PeopleList
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.follow_set_copy_action_btn_label
import com.vitorpamplona.amethyst.commons.resources.follow_set_copy_desc_label
import com.vitorpamplona.amethyst.commons.resources.follow_set_copy_dialog_title
import com.vitorpamplona.amethyst.commons.resources.follow_set_copy_indicator_description
import com.vitorpamplona.amethyst.commons.resources.follow_set_copy_name_label
import com.vitorpamplona.amethyst.commons.resources.follow_set_current_desc_label
import com.vitorpamplona.amethyst.commons.resources.follow_set_desc_modify_btn_label
import com.vitorpamplona.amethyst.commons.resources.follow_set_desc_modify_label
import com.vitorpamplona.amethyst.commons.resources.follow_set_edit_list_metadata
import com.vitorpamplona.amethyst.commons.resources.follow_set_empty_desc_label
import com.vitorpamplona.amethyst.commons.resources.follow_set_empty_label2
import com.vitorpamplona.amethyst.commons.resources.follow_set_icon_description
import com.vitorpamplona.amethyst.commons.resources.follow_set_rename_btn_label
import com.vitorpamplona.amethyst.commons.resources.follow_set_rename_dialog_indicator_first_part
import com.vitorpamplona.amethyst.commons.resources.follow_set_rename_dialog_indicator_second_part
import com.vitorpamplona.amethyst.commons.resources.list_management_dialog_title
import com.vitorpamplona.amethyst.commons.resources.nip51_bookmark_count_people
import com.vitorpamplona.amethyst.commons.resources.quick_action_delete
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_private
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_public
import com.vitorpamplona.amethyst.commons.resources.rename
import com.vitorpamplona.amethyst.commons.ui.components.ClickableBox
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionDialog
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionRow
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionSection
import com.vitorpamplona.amethyst.commons.ui.components.RobohashFallbackAsyncImage
import com.vitorpamplona.amethyst.commons.ui.components.SpellCheckedTextField
import com.vitorpamplona.amethyst.commons.ui.note.ObserveAndDrawInnerUserPicture
import com.vitorpamplona.amethyst.commons.ui.note.VerticalDotsIcon
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.LocalDisplaySettings
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DoubleVertSpacer
import com.vitorpamplona.amethyst.commons.ui.theme.Font10SP
import com.vitorpamplona.amethyst.commons.ui.theme.Size10Modifier
import com.vitorpamplona.amethyst.commons.ui.theme.Size5dp
import com.vitorpamplona.amethyst.commons.ui.theme.SpacedBy2dp
import com.vitorpamplona.amethyst.commons.ui.theme.SpacedBy5dp
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * One people list on the Lists screen: its cover, name, who is in it and how, and its menu. Drawn
 * inside the section's card, so it has no background or divider of its own.
 */
@Composable
fun PeopleListItem(
    modifier: Modifier = Modifier,
    peopleList: PeopleList,
    accountViewModel: AccountViewModel,
    onClick: () -> Unit,
    onEditMetadata: () -> Unit,
    onClone: (customName: String?, customDescription: String?) -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PeopleListCover(peopleList, 52.dp, accountViewModel)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                peopleList.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            MembersLine(peopleList)
            val description = peopleList.description?.takeIf { it.isNotBlank() }
            if (description != null) {
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        PeopleListOptionsButton(
            onListEditMetadata = onEditMetadata,
            onListCloneCreate = onClone,
            onListDelete = onDelete,
        )
    }
}

/** How many people, and how many of them privately and publicly. */
@Composable
private fun MembersLine(peopleList: PeopleList) {
    val private = peopleList.privateMembersList.size
    val public = peopleList.publicMembersList.size
    val everyone = remember(peopleList) { (peopleList.privateMembers + peopleList.publicMembers).size }
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.bodySmall

    Row(verticalAlignment = Alignment.CenterVertically) {
        if (everyone == 0) {
            Text(stringRes(Res.string.follow_set_empty_label2), style = style, color = color)
            return@Row
        }
        Text(pluralStringRes(Res.plurals.nip51_bookmark_count_people, everyone, everyone), style = style, color = color)
        if (private > 0) MemberKind(MaterialSymbols.Lock, stringRes(Res.string.quiet_follows_private), private, color)
        if (public > 0) MemberKind(MaterialSymbols.Public, stringRes(Res.string.quiet_follows_public), public, color)
    }
}

@Composable
private fun MemberKind(
    symbol: MaterialSymbol,
    label: String,
    count: Int,
    color: Color,
) {
    Text("  \u00B7  ", style = MaterialTheme.typography.bodySmall, color = color)
    Icon(symbol = symbol, contentDescription = label, modifier = Modifier.size(13.dp), tint = color)
    Spacer(Modifier.width(3.dp))
    Text(count.toString(), style = MaterialTheme.typography.bodySmall, color = color)
}

/**
 * The list's picture when it has one; otherwise the faces of up to four of its people, a group
 * icon when it has none.
 */
@Composable
fun PeopleListCover(
    peopleList: PeopleList,
    size: Dp,
    accountViewModel: AccountViewModel,
) {
    val shape = RoundedCornerShape(size / 4)
    val image = peopleList.image?.takeIf { it.isNotBlank() }
    val faces = remember(peopleList) { (peopleList.publicMembersList + peopleList.privateMembersList).distinct().take(4) }

    Box(
        Modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        when {
            image != null -> {
                RobohashFallbackAsyncImage(
                    robot = peopleList.identifierTag,
                    model = image,
                    contentDescription = stringRes(Res.string.follow_set_icon_description),
                    modifier = Modifier.fillMaxSize(),
                    loadProfilePicture = LocalDisplaySettings.current.showProfilePictures,
                    loadRobohash = LocalDisplaySettings.current.loadRobohash,
                )
            }

            faces.isEmpty() -> {
                Icon(
                    symbol = MaterialSymbols.Groups,
                    contentDescription = stringRes(Res.string.follow_set_icon_description),
                    modifier = Modifier.size(size / 2),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }

            faces.size == 1 -> {
                ObserveAndDrawInnerUserPicture(faces[0], size - 8.dp, accountViewModel)
            }

            else -> {
                // A 2x2 of faces, the way a group chat shows its members.
                val tile = (size - 6.dp) / 2
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (row in 0..1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            for (col in 0..1) {
                                val user = faces.getOrNull(row * 2 + col)
                                if (user != null) {
                                    ObserveAndDrawInnerUserPicture(user, tile, accountViewModel)
                                } else {
                                    Box(Modifier.size(tile).clip(CircleShape).background(MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.12f)))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DisplayParticipantNumberAndStatus(
    modifier: Modifier,
    privateMembersSize: Int,
    publicMembersSize: Int,
) {
    Row(
        modifier = modifier.offset(y = (-5).dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = SpacedBy5dp,
    ) {
        if (privateMembersSize <= 0 && publicMembersSize <= 0) {
            Text(
                text = stringRes(Res.string.follow_set_empty_label2),
                fontSize = Font10SP,
            )
        } else {
            if (privateMembersSize > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = SpacedBy2dp,
                ) {
                    Icon(
                        symbol = MaterialSymbols.Lock,
                        modifier = Size10Modifier,
                        contentDescription = null,
                    )
                    Text(
                        text = privateMembersSize.toString(),
                        fontSize = Font10SP,
                    )
                }
            }
            if (publicMembersSize > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = SpacedBy2dp,
                ) {
                    Icon(
                        symbol = MaterialSymbols.Public,
                        modifier = Size10Modifier,
                        contentDescription = null,
                    )
                    Text(
                        text = publicMembersSize.toString(),
                        fontSize = Font10SP,
                    )
                }
            }
        }
    }
}

@Composable
private fun PeopleListOptionsButton(
    modifier: Modifier = Modifier,
    onListEditMetadata: () -> Unit,
    onListCloneCreate: (optionalName: String?, optionalDec: String?) -> Unit,
    onListDelete: () -> Unit,
) {
    val isMenuOpen = remember { mutableStateOf(false) }

    ClickableBox(
        onClick = { isMenuOpen.value = true },
    ) {
        VerticalDotsIcon()
    }

    ListOptionsMenu(
        isExpanded = isMenuOpen.value,
        onListEditMetadata = onListEditMetadata,
        onListClone = onListCloneCreate,
        onDelete = onListDelete,
        onDismiss = { isMenuOpen.value = false },
    )
}

@Composable
private fun ListOptionsMenu(
    isExpanded: Boolean,
    onListEditMetadata: () -> Unit,
    onListClone: (optionalNewName: String?, optionalNewDesc: String?) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isCopyDialogOpen = remember { mutableStateOf(false) }
    val optionalCloneName = remember { mutableStateOf<String?>(null) }
    val optionalCloneDescription = remember { mutableStateOf<String?>(null) }

    if (isExpanded) {
        M3ActionDialog(
            title = stringRes(Res.string.list_management_dialog_title),
            onDismiss = onDismiss,
        ) {
            M3ActionSection {
                M3ActionRow(icon = MaterialSymbols.Edit, text = stringRes(Res.string.follow_set_edit_list_metadata)) {
                    onListEditMetadata()
                    onDismiss()
                }
                M3ActionRow(icon = MaterialSymbols.ContentCopy, text = stringRes(Res.string.follow_set_copy_action_btn_label)) {
                    isCopyDialogOpen.value = true
                    onDismiss()
                }
            }
            M3ActionSection {
                M3ActionRow(icon = MaterialSymbols.Delete, text = stringRes(Res.string.quick_action_delete), isDestructive = true) {
                    onDelete()
                    onDismiss()
                }
            }
        }
    }

    if (isCopyDialogOpen.value) {
        ListCloneDialog(
            optionalNewName = optionalCloneName.value,
            optionalNewDesc = optionalCloneDescription.value,
            onCloneNameChange = {
                optionalCloneName.value = it
            },
            onCloneDescChange = {
                optionalCloneDescription.value = it
            },
            onCloneCreate = { _, _ ->
                onListClone(optionalCloneName.value, optionalCloneDescription.value)
            },
            onDismiss = { isCopyDialogOpen.value = false },
        )
    }
}

@Composable
private fun ListRenameDialog(
    modifier: Modifier = Modifier,
    currentName: String,
    newName: String,
    onStringRenameChange: (String) -> Unit,
    onDismissDialog: () -> Unit,
    onListRename: (String) -> Unit,
) {
    val renameIndicator =
        buildAnnotatedString {
            append(stringRes(Res.string.follow_set_rename_dialog_indicator_first_part) + " ")
            withStyle(
                SpanStyle(
                    fontWeight = FontWeight.Bold,
                    fontStyle = FontStyle.Normal,
                    fontSize = 15.sp,
                ),
            ) {
                append("\"" + currentName + "\"")
            }
            append(" " + stringRes(Res.string.follow_set_rename_dialog_indicator_second_part))
        }

    AlertDialog(
        onDismissRequest = onDismissDialog,
        title = {
            Text(text = stringRes(Res.string.follow_set_rename_btn_label))
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(Size5dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = renameIndicator,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Light,
                    fontStyle = FontStyle.Italic,
                )
                TextField(
                    value = newName,
                    onValueChange = onStringRenameChange,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onListRename(newName)
                    onDismissDialog()
                },
            ) { Text(text = stringRes(Res.string.rename)) }
        },
        dismissButton = {
            Button(onClick = onDismissDialog) { Text(text = stringRes(Res.string.cancel)) }
        },
    )
}

@Composable
private fun ListModifyDescriptionDialog(
    modifier: Modifier = Modifier,
    currentDescription: String?,
    onDismissDialog: () -> Unit,
    onModifyDescription: (String) -> Unit,
) {
    val updatedDescription = remember { mutableStateOf("") }

    val modifyIndicatorLabel =
        if (currentDescription == null) {
            stringRes(Res.string.follow_set_empty_desc_label)
        } else {
            buildAnnotatedString {
                append(stringRes(Res.string.follow_set_current_desc_label) + " ")
                withStyle(
                    SpanStyle(
                        fontWeight = FontWeight.Bold,
                        fontStyle = FontStyle.Normal,
                        fontSize = 15.sp,
                    ),
                ) {
                    append("\"" + currentDescription + "\"")
                }
            }.text
        }

    AlertDialog(
        onDismissRequest = onDismissDialog,
        title = {
            Text(text = stringRes(Res.string.follow_set_desc_modify_label))
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(Size5dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = modifyIndicatorLabel,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Light,
                    fontStyle = FontStyle.Italic,
                )
                SpellCheckedTextField(
                    value = updatedDescription.value,
                    onValueChange = { updatedDescription.value = it },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onModifyDescription(updatedDescription.value)
                    onDismissDialog()
                },
            ) { Text(text = stringRes(Res.string.follow_set_desc_modify_btn_label)) }
        },
        dismissButton = {
            Button(onClick = onDismissDialog) { Text(text = stringRes(Res.string.cancel)) }
        },
    )
}

@Composable
private fun ListCloneDialog(
    modifier: Modifier = Modifier,
    optionalNewName: String?,
    optionalNewDesc: String?,
    onCloneNameChange: (String?) -> Unit,
    onCloneDescChange: (String?) -> Unit,
    onCloneCreate: (customName: String?, customDescription: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringRes(Res.string.follow_set_copy_dialog_title),
                )
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(Size5dp),
            ) {
                Text(
                    text = stringRes(Res.string.follow_set_copy_indicator_description),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Light,
                    fontStyle = FontStyle.Italic,
                )
                // For the set clone name
                TextField(
                    value = optionalNewName ?: "",
                    onValueChange = onCloneNameChange,
                    label = {
                        Text(text = stringRes(Res.string.follow_set_copy_name_label))
                    },
                )
                Spacer(modifier = DoubleVertSpacer)
                // For the set clone description
                SpellCheckedTextField(
                    value = optionalNewDesc ?: "",
                    onValueChange = onCloneDescChange,
                    label = {
                        Text(text = stringRes(Res.string.follow_set_copy_desc_label))
                    },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onCloneCreate(optionalNewName, optionalNewDesc)
                    onDismiss()
                },
            ) {
                Text(stringRes(Res.string.follow_set_copy_action_btn_label))
            }
        },
        dismissButton = {
            Button(
                onClick = onDismiss,
            ) {
                Text(stringRes(Res.string.cancel))
            }
        },
    )
}
