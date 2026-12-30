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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.marmotDevices

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.marmot.devices.BackupNotice
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotBackupsSnapshot
import com.vitorpamplona.amethyst.commons.model.marmot.devices.RecoveryWordsSetup
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.close
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_confirm_body
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_desc
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_mismatch
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_new_words
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_no_backup
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_now
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_restore
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_restore_body
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_restored
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_restored_partly
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_section
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_status_off
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_status_on
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_status_pending
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_turn_off
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_turn_on
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_word
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_words_body
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_words_title
import com.vitorpamplona.amethyst.commons.resources.marmot_backups_written_by
import com.vitorpamplona.amethyst.commons.resources.next
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.note.timeAgoNoDot
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsDivider
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSection
import com.vitorpamplona.amethyst.commons.ui.stringRes

/** What the backups section can ask for; every call goes to [com.vitorpamplona.amethyst.commons.marmot.devices.MarmotDevicesViewModel]. */
class MarmotBackupsActions(
    val onTurnOn: () -> Unit = {},
    val onBackupNow: () -> Unit = {},
    val onTurnOff: () -> Unit = {},
    val onRestore: (String) -> Unit = {},
)

/**
 * The account's chat backups (`features/account-sync.md`, "Backups"): whether they are on and who
 * writes them, turning them on (new recovery words), backing up now, turning them off, and
 * restoring history from the words.
 */
@Composable
fun MarmotBackupsSection(
    backups: MarmotBackupsSnapshot,
    canSign: Boolean,
    busy: Boolean,
    actions: MarmotBackupsActions,
) {
    var restoring by remember { mutableStateOf(false) }

    SettingsSection(Res.string.marmot_backups_section) {
        val status =
            when {
                !backups.enabled -> stringRes(Res.string.marmot_backups_status_off)
                backups.lastBackupAt != null -> stringRes(Res.string.marmot_backups_status_on, timeAgoNoDot(backups.lastBackupAt))
                else -> stringRes(Res.string.marmot_backups_status_pending)
            }
        val writer = backups.writerLabel?.takeIf { backups.enabled && !backups.isWriter }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                symbol = if (backups.enabled) MaterialSymbols.CloudSync else MaterialSymbols.CloudOff,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(status, style = MaterialTheme.typography.bodyLarge)
                Text(
                    writer?.let { stringRes(Res.string.marmot_backups_written_by, it) } ?: stringRes(Res.string.marmot_backups_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        if (canSign) {
            SettingsDivider()
            if (!backups.enabled) {
                ActionRow(MaterialSymbols.Key, stringRes(Res.string.marmot_backups_turn_on), actions.onTurnOn)
            } else {
                if (backups.isWriter) {
                    ActionRow(MaterialSymbols.CloudUpload, stringRes(Res.string.marmot_backups_now), actions.onBackupNow, enabled = !busy)
                    SettingsDivider()
                }
                ActionRow(MaterialSymbols.Key, stringRes(Res.string.marmot_backups_new_words), actions.onTurnOn)
                SettingsDivider()
                ActionRow(MaterialSymbols.CloudOff, stringRes(Res.string.marmot_backups_turn_off), actions.onTurnOff)
            }
        }
        SettingsDivider()
        ActionRow(MaterialSymbols.CloudDownload, stringRes(Res.string.marmot_backups_restore), { restoring = true }, enabled = !busy)
    }

    if (restoring) {
        RestoreFromBackupDialog(
            onDismiss = { restoring = false },
            onRestore = { words ->
                restoring = false
                actions.onRestore(words)
            },
        )
    }
}

@Composable
private fun ActionRow(
    icon: MaterialSymbol,
    title: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tint = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outline
        Icon(symbol = icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = tint)
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
            modifier = Modifier.weight(1f).padding(start = 12.dp),
        )
        Icon(symbol = MaterialSymbols.ChevronRight, contentDescription = null, modifier = Modifier.size(20.dp), tint = tint)
    }
}

/**
 * Steps 1 and 2 of turning backups on: the 24 words, numbered, then the two of them the user types
 * back. The words live only in [setup]; nothing here saves or logs them.
 */
@Composable
fun RecoveryWordsDialog(
    setup: RecoveryWordsSetup,
    mismatch: Boolean,
    onConfirm: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var confirming by remember(setup) { mutableStateOf(false) }
    val typed = remember(setup) { setup.positions.map { mutableStateOf("") } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text(stringRes(Res.string.marmot_backups_words_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!confirming) {
                    Text(stringRes(Res.string.marmot_backups_words_body), style = MaterialTheme.typography.bodyMedium)
                    setup.words.chunked(3).forEachIndexed { row, chunk ->
                        Row(Modifier.fillMaxWidth()) {
                            chunk.forEachIndexed { i, word ->
                                Text(
                                    text = "${row * 3 + i + 1}. $word",
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        stringRes(Res.string.marmot_backups_confirm_body, setup.positions[0] + 1, setup.positions[1] + 1),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    setup.positions.forEachIndexed { i, position ->
                        FormTextField(
                            value = typed[i].value,
                            onValueChange = { typed[i].value = it },
                            placeholder = stringRes(Res.string.marmot_backups_word, position + 1),
                            leadingIcon = MaterialSymbols.Key,
                            keyboardOptions =
                                KeyboardOptions(
                                    capitalization = KeyboardCapitalization.None,
                                    autoCorrectEnabled = false,
                                    keyboardType = KeyboardType.Password,
                                    imeAction = if (i == setup.positions.lastIndex) ImeAction.Done else ImeAction.Next,
                                ),
                        )
                    }
                    if (mismatch) {
                        Text(stringRes(Res.string.marmot_backups_mismatch), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            if (!confirming) {
                TextButton(onClick = { confirming = true }) { Text(stringRes(Res.string.next)) }
            } else {
                TextButton(
                    onClick = { onConfirm(typed.map { it.value }) },
                    enabled = typed.all { it.value.isNotBlank() },
                ) { Text(stringRes(Res.string.marmot_backups_turn_on)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}

@Composable
private fun RestoreFromBackupDialog(
    onDismiss: () -> Unit,
    onRestore: (String) -> Unit,
) {
    var words by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text(stringRes(Res.string.marmot_backups_restore)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringRes(Res.string.marmot_backups_restore_body), style = MaterialTheme.typography.bodyMedium)
                FormTextField(
                    value = words,
                    onValueChange = { words = it },
                    placeholder = stringRes(Res.string.marmot_backups_words_title),
                    leadingIcon = MaterialSymbols.Key,
                    singleLine = false,
                    keyboardOptions =
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Done,
                        ),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onRestore(words) }, enabled = words.isNotBlank()) { Text(stringRes(Res.string.marmot_backups_restore)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}

/** The result of a restore, or nothing while there is none to show. */
@Composable
fun BackupNoticeDialog(
    notice: BackupNotice,
    onDismiss: () -> Unit,
) {
    val text =
        when (notice) {
            BackupNotice.MISMATCH -> return
            BackupNotice.RESTORED -> Res.string.marmot_backups_restored
            BackupNotice.RESTORED_PARTLY -> Res.string.marmot_backups_restored_partly
            BackupNotice.NO_BACKUP -> Res.string.marmot_backups_no_backup
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(stringRes(text)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.close)) } },
    )
}
