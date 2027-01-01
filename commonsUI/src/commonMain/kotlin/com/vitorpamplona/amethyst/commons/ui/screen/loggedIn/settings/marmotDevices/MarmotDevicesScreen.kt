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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.marmot.devices.BackupNotice
import com.vitorpamplona.amethyst.commons.marmot.devices.DeviceActionFailure
import com.vitorpamplona.amethyst.commons.marmot.devices.MarmotDevicesViewModel
import com.vitorpamplona.amethyst.commons.model.marmot.devices.CompromiseWarningItem
import com.vitorpamplona.amethyst.commons.model.marmot.devices.LinkedDevice
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotDevicesSnapshot
import com.vitorpamplona.amethyst.commons.model.marmot.devices.SignIn
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.dismiss
import com.vitorpamplona.amethyst.commons.resources.marmot_compromise_body
import com.vitorpamplona.amethyst.commons.resources.marmot_compromise_dismiss
import com.vitorpamplona.amethyst.commons.resources.marmot_compromise_foreign
import com.vitorpamplona.amethyst.commons.resources.marmot_compromise_rejected
import com.vitorpamplona.amethyst.commons.resources.marmot_compromise_title
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_closed_chats
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_explainer
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_failed_action
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_failed_switch
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_history_note
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_key_refresh_overdue_body
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_key_refresh_overdue_title
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_last_active
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_link_new
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_link_new_desc
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_link_this
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_link_this_desc
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_linked_at
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_move_guidance
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_move_this
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_moving
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_needs_signer
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_not_linked
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_pq_other_key
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_pq_same_key
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_pq_waiting
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_remaining_chats
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_remove_body
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_remove_title
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_rename
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_rename_save
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_rename_title
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_reset
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_reset_body
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_reset_confirm
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_reset_desc
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_restart_off
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_restart_on
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_section_link
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_section_roster
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_section_sign_ins
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_section_switch
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_setting_all_chats
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_setting_all_chats_desc
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_setting_history
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_setting_history_desc
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_setting_keep
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_setting_keep_desc
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_settings
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_sign_in_confirmed
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_sign_in_earlier
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_sign_in_linked_elsewhere
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_sign_in_new
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_sign_in_previously_linked
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_sign_in_rejected
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_sign_in_rejected_elsewhere
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_sign_in_removed
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_sign_in_signed_out
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_status_inactive
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_status_leaving
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_status_moved
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_switch_desc
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_switch_off_while_linked
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_switch_title
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_this_device
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_title
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_unavailable
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_unlinked_body
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_unlinked_relink
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_unlinked_title
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_unnamed
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_work_unreadable_body
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_work_unreadable_clear
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_work_unreadable_title
import com.vitorpamplona.amethyst.commons.resources.marmot_link_done
import com.vitorpamplona.amethyst.commons.resources.marmot_sign_in_mine
import com.vitorpamplona.amethyst.commons.resources.marmot_sign_in_not_me
import com.vitorpamplona.amethyst.commons.resources.marmot_sign_in_reject_body
import com.vitorpamplona.amethyst.commons.resources.marmot_sign_in_reject_confirm
import com.vitorpamplona.amethyst.commons.resources.marmot_sign_in_reject_title
import com.vitorpamplona.amethyst.commons.resources.marmot_sign_in_still_have
import com.vitorpamplona.amethyst.commons.resources.remove
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.dateAndTimeOfDay
import com.vitorpamplona.amethyst.commons.ui.note.timeAgoNoDot
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsControlRow
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsDivider
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSection
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSwitchTile
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.marmot.appComponents.DeviceStatusV1
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupSignIns
import com.vitorpamplona.marmot.features.deviceGroup.MarmotDeviceGroupManager
import org.jetbrains.compose.resources.StringResource

/** Everything the devices screen draws, so a preview or a test can hand it a made-up state. */
data class MarmotDevicesScreenModel(
    val switchAvailable: Boolean,
    val switchOn: Boolean,
    val runtimeOn: Boolean,
    val canSign: Boolean,
    val snapshot: MarmotDevicesSnapshot,
)

/**
 * This account's Marmot devices: the device-group switch, then (while device groups run) the
 * roster, the two ways to link, and the sign-ins this device does not know.
 */
@Composable
fun MarmotDevicesScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val viewModel: MarmotDevicesViewModel =
        viewModel(
            key = "MarmotDevices" + accountViewModel.account.signer.pubKey,
            factory = MarmotDevicesViewModel.Factory(accountViewModel.account),
        )
    val switchOn by viewModel.switchOn.collectAsStateWithLifecycle()
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val failure by viewModel.failure.collectAsStateWithLifecycle()
    val backupSetup by viewModel.backupSetup.collectAsStateWithLifecycle()
    val backupNotice by viewModel.backupNotice.collectAsStateWithLifecycle()
    val backupBusy by viewModel.backupBusy.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { TopBarWithBackButton(stringRes(Res.string.marmot_devices_title), nav) },
    ) { padding ->
        MarmotDevicesContent(
            model = MarmotDevicesScreenModel(viewModel.switchAvailable, switchOn, viewModel.runtimeOn, viewModel.canSign, snapshot),
            onSwitch = viewModel::setSwitch,
            onLinkNewDevice = { nav.nav(Route.MarmotDeviceLink(asNewDevice = false)) },
            onLinkThisDevice = { nav.nav(Route.MarmotDeviceLink(asNewDevice = true)) },
            onMoveThisDevice = { nav.nav(Route.MarmotDeviceLink(asNewDevice = true, move = true)) },
            onRemove = { viewModel.removeDevice(it.slot) },
            onRejectSignIn = { viewModel.rejectSignIn(it.slot) },
            onAcceptSignIn = { viewModel.acceptSignIn(it.slot) },
            onRename = { device, label -> viewModel.renameDevice(device.slot, label) },
            onClearUnreadableWork = viewModel::clearUnreadableWork,
            onDismissSignIn = { viewModel.dismissSignIn(it.slot) },
            onDismissCompromise = viewModel::dismissCompromiseWarning,
            onSettings = { device, all, history, keep -> viewModel.changeDeviceSettings(device.slot, all, history, keep) },
            onReset = viewModel::resetLocalCopy,
            onRelink = {
                viewModel.resetLocalCopy()
                nav.nav(Route.MarmotDeviceLink(asNewDevice = true))
            },
            onDismissUnlinked = viewModel::dismissUnlinked,
            modifier = Modifier.padding(padding),
            backupBusy = backupBusy,
            backupActions =
                MarmotBackupsActions(
                    onTurnOn = viewModel::startBackupSetup,
                    onBackupNow = viewModel::backupNow,
                    onTurnOff = viewModel::disableBackups,
                    onRestore = viewModel::restoreFromBackup,
                ),
        )
    }

    backupSetup?.let { setup ->
        RecoveryWordsDialog(
            setup = setup,
            mismatch = backupNotice == BackupNotice.MISMATCH,
            onConfirm = viewModel::confirmBackupSetup,
            onDismiss = viewModel::cancelBackupSetup,
        )
    }

    backupNotice?.takeIf { it != BackupNotice.MISMATCH }?.let {
        BackupNoticeDialog(it, onDismiss = viewModel::clearBackupNotice)
    }

    failure?.let {
        AlertDialog(
            onDismissRequest = viewModel::clearFailure,
            text = {
                Text(
                    stringRes(
                        when (it) {
                            DeviceActionFailure.SWITCH -> Res.string.marmot_devices_failed_switch
                            DeviceActionFailure.SWITCH_WHILE_LINKED -> Res.string.marmot_devices_switch_off_while_linked
                            else -> Res.string.marmot_devices_failed_action
                        },
                    ),
                )
            },
            confirmButton = { TextButton(onClick = viewModel::clearFailure) { Text(stringRes(Res.string.cancel)) } },
        )
    }
}

@Composable
fun MarmotDevicesContent(
    model: MarmotDevicesScreenModel,
    onSwitch: (Boolean) -> Unit,
    onLinkNewDevice: () -> Unit,
    onLinkThisDevice: () -> Unit,
    onMoveThisDevice: () -> Unit = {},
    onRemove: (LinkedDevice) -> Unit,
    onRejectSignIn: (SignIn) -> Unit,
    modifier: Modifier = Modifier,
    onAcceptSignIn: (SignIn) -> Unit = {},
    onRename: (LinkedDevice, String) -> Unit = { _, _ -> },
    onClearUnreadableWork: () -> Unit = {},
    backupBusy: Boolean = false,
    backupActions: MarmotBackupsActions = MarmotBackupsActions(),
    onDismissSignIn: (SignIn) -> Unit = {},
    onDismissCompromise: () -> Unit = {},
    /** A device's settings: add to all chats, bring history, keep while inactive (null leaves one as it is). */
    onSettings: (LinkedDevice, Boolean?, Boolean?, Boolean?) -> Unit = { _, _, _, _ -> },
    onReset: () -> Unit = {},
    onRelink: () -> Unit = {},
    onDismissUnlinked: () -> Unit = {},
) {
    var removing by remember { mutableStateOf<LinkedDevice?>(null) }
    var renaming by remember { mutableStateOf<LinkedDevice?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    var rejecting by remember { mutableStateOf<SignIn?>(null) }
    var resetting by remember { mutableStateOf(false) }
    val snapshot = model.snapshot

    Column(
        modifier =
            modifier
                .keyboardVerticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Explainer(stringRes(Res.string.marmot_devices_explainer))

        if (model.switchAvailable) {
            SettingsSection(Res.string.marmot_devices_section_switch) {
                SettingsSwitchTile(
                    icon = MaterialSymbols.PhonelinkLock,
                    title = Res.string.marmot_devices_switch_title,
                    description = Res.string.marmot_devices_switch_desc,
                    checked = model.switchOn,
                    onCheckedChange = onSwitch,
                )
                if (model.switchOn != model.runtimeOn) {
                    SettingsDivider()
                    NoticeRow(
                        MaterialSymbols.Info,
                        stringRes(if (model.switchOn) Res.string.marmot_devices_restart_on else Res.string.marmot_devices_restart_off),
                    )
                }
            }
        }

        if (!model.runtimeOn) {
            Explainer(stringRes(Res.string.marmot_devices_history_note))
            if (!model.switchAvailable) Explainer(stringRes(Res.string.marmot_devices_unavailable))
            return@Column
        }

        if (snapshot.compromiseWarning.isNotEmpty()) {
            CompromiseBanner(snapshot.compromiseWarning, onDismissCompromise)
        }

        if (snapshot.unlinked) {
            Banner(
                symbol = MaterialSymbols.Warning,
                title = stringRes(Res.string.marmot_devices_unlinked_title),
                body = stringRes(Res.string.marmot_devices_unlinked_body),
                container = MaterialTheme.colorScheme.errorContainer,
                content = MaterialTheme.colorScheme.onErrorContainer,
                action = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (model.canSign) {
                            TextButton(onClick = onRelink) {
                                Text(stringRes(Res.string.marmot_devices_unlinked_relink), color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                        if (!snapshot.unlinkedSeen) {
                            TextButton(onClick = onDismissUnlinked) { Text(stringRes(Res.string.dismiss), color = MaterialTheme.colorScheme.onErrorContainer) }
                        }
                    }
                },
            )
        }

        if (snapshot.workUnreadable) {
            Banner(
                symbol = MaterialSymbols.Warning,
                title = stringRes(Res.string.marmot_devices_work_unreadable_title),
                body = stringRes(Res.string.marmot_devices_work_unreadable_body),
                container = MaterialTheme.colorScheme.errorContainer,
                content = MaterialTheme.colorScheme.onErrorContainer,
                action = {
                    TextButton(onClick = onClearUnreadableWork) {
                        Text(stringRes(Res.string.marmot_devices_work_unreadable_clear), color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                },
            )
        }

        if (snapshot.keyRefreshOverdue) {
            Banner(
                symbol = MaterialSymbols.Warning,
                title = stringRes(Res.string.marmot_devices_key_refresh_overdue_title),
                body = stringRes(Res.string.marmot_devices_key_refresh_overdue_body),
                container = MaterialTheme.colorScheme.errorContainer,
                content = MaterialTheme.colorScheme.onErrorContainer,
            )
        }

        snapshot.remainingChats?.takeIf { it > 0 }?.let { remaining ->
            Banner(
                symbol = MaterialSymbols.Sync,
                title = pluralStringRes(Res.plurals.marmot_devices_remaining_chats, remaining.toInt(), remaining.toInt()),
                body = null,
                container = MaterialTheme.colorScheme.secondaryContainer,
                content = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }

        snapshot.closedChats?.takeIf { it > 0 }?.let { closed ->
            Banner(
                symbol = MaterialSymbols.Info,
                title = pluralStringRes(Res.plurals.marmot_devices_closed_chats, closed.toInt(), closed.toInt()),
                body = null,
                container = MaterialTheme.colorScheme.surfaceContainerHigh,
                content = MaterialTheme.colorScheme.onSurface,
            )
        }

        SettingsSection(Res.string.marmot_devices_section_roster) {
            if (snapshot.devices.isEmpty()) {
                NoticeRow(MaterialSymbols.Info, stringRes(Res.string.marmot_devices_not_linked))
            }
            snapshot.devices.forEachIndexed { index, device ->
                if (index > 0) SettingsDivider()
                DeviceRow(device, snapshot.ownSlot, onRemove = { removing = device }, onRename = { renaming = device }, onSettings = { editing = device.slot })
            }
        }

        if (!snapshot.unlinked) {
            SettingsSection(Res.string.marmot_devices_section_link) {
                if (!model.canSign) {
                    NoticeRow(MaterialSymbols.Lock, stringRes(Res.string.marmot_devices_needs_signer))
                } else {
                    LinkEntry(MaterialSymbols.Link, Res.string.marmot_devices_link_new, Res.string.marmot_devices_link_new_desc, onLinkNewDevice)
                    if (!snapshot.linked) {
                        SettingsDivider()
                        LinkEntry(MaterialSymbols.PhonelinkLock, Res.string.marmot_devices_link_this, Res.string.marmot_devices_link_this_desc, onLinkThisDevice)
                    } else if (snapshot.moving) {
                        SettingsDivider()
                        NoticeRow(MaterialSymbols.PhonelinkLock, stringRes(Res.string.marmot_devices_moving))
                    } else {
                        // Two groups of the same account's devices: this one can join the other.
                        SettingsDivider()
                        LinkEntry(MaterialSymbols.PhonelinkLock, Res.string.marmot_devices_move_this, Res.string.marmot_devices_move_guidance, onMoveThisDevice)
                    }
                    if (snapshot.linked && !snapshot.moving) {
                        SettingsDivider()
                        LinkEntry(MaterialSymbols.RestartAlt, Res.string.marmot_devices_reset, Res.string.marmot_devices_reset_desc) { resetting = true }
                    }
                }
            }
        }

        if (snapshot.signIns.isNotEmpty()) {
            SettingsSection(Res.string.marmot_devices_section_sign_ins) {
                snapshot.signIns.sortedByDescending { it.publishedAt }.forEachIndexed { index, signIn ->
                    if (index > 0) SettingsDivider()
                    SignInRow(signIn, onReject = { rejecting = it }, onAccept = onAcceptSignIn, onDismiss = onDismissSignIn)
                }
            }
        }

        snapshot.backups?.let { MarmotBackupsSection(it, model.canSign, backupBusy, backupActions) }

        Explainer(stringRes(Res.string.marmot_devices_history_note))
    }

    renaming?.let { device ->
        RenameDeviceDialog(
            device = device,
            onDismiss = { renaming = null },
            onSave = { label ->
                renaming = null
                onRename(device, label)
            },
        )
    }

    editing?.let { slot ->
        // Read from the snapshot each time, so a switch shows what the roster holds.
        val device = snapshot.devices.firstOrNull { it.slot == slot }
        if (device == null) {
            editing = null
        } else {
            DeviceSettingsDialog(device, onDismiss = { editing = null }, onChange = { all, history, keep -> onSettings(device, all, history, keep) })
        }
    }

    rejecting?.let { signIn ->
        RejectSignInDialog(
            onDismiss = { rejecting = null },
            onConfirm = {
                rejecting = null
                onRejectSignIn(signIn)
            },
        )
    }

    if (resetting) {
        AlertDialog(
            onDismissRequest = { resetting = false },
            icon = { Icon(symbol = MaterialSymbols.RestartAlt, contentDescription = null) },
            title = { Text(stringRes(Res.string.marmot_devices_reset)) },
            text = { Text(stringRes(Res.string.marmot_devices_reset_body)) },
            confirmButton = {
                TextButton(onClick = {
                    resetting = false
                    onReset()
                }) { Text(stringRes(Res.string.marmot_devices_reset_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { resetting = false }) { Text(stringRes(Res.string.cancel)) } },
        )
    }

    removing?.let { device ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringRes(Res.string.marmot_devices_remove_title, deviceName(device))) },
            text = { Text(stringRes(Res.string.marmot_devices_remove_body)) },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    onRemove(device)
                }) { Text(stringRes(Res.string.remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringRes(Res.string.cancel)) } },
        )
    }
}

/** The label the user gave it, else its client and platform, else "Unnamed device". */
@Composable
private fun deviceName(device: LinkedDevice): String =
    device.label.ifBlank {
        listOf(device.client, device.platform)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { stringRes(Res.string.marmot_devices_unnamed) }
    }

@Composable
private fun RenameDeviceDialog(
    device: LinkedDevice,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var label by remember(device.slot) { mutableStateOf(device.label) }
    val canSave = label.trim() != device.label
    AlertDialog(
        onDismissRequest = onDismiss,
        // surfaceContainerHigh is the field's own fill, so the dialog sits a step lower.
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text(stringRes(Res.string.marmot_devices_rename_title)) },
        text = {
            // The dialog's title already says what the field is; the placeholder
            // shows the name the roster falls back to when this one is cleared.
            FormTextField(
                value = label,
                onValueChange = { label = it },
                placeholder = deviceName(device.copy(label = "")),
                leadingIcon = MaterialSymbols.PhonelinkLock,
                maxLength = MAX_LABEL_CHARS,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (canSave) onSave(label.trim()) }),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(label.trim()) }, enabled = canSave) { Text(stringRes(Res.string.marmot_devices_rename_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}

/** Long enough for any name a user gives a device; the roster holds more, but a screen does not. */
private const val MAX_LABEL_CHARS = 64

@Composable
private fun DeviceRow(
    device: LinkedDevice,
    ownSlot: String?,
    onRemove: () -> Unit,
    onRename: () -> Unit,
    onSettings: () -> Unit = {},
) {
    val details =
        buildList {
            listOf(device.client, device.platform)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
                .takeIf { it.isNotEmpty() }
                ?.let(::add)
            statusLabel(device.status)?.let { add(stringRes(it)) }
            if (device.lastActiveAt != null) {
                add(stringRes(Res.string.marmot_devices_last_active, timeAgoNoDot(device.lastActiveAt)))
            } else if (device.linkedAt > 0) {
                add(stringRes(Res.string.marmot_devices_linked_at, timeAgoNoDot(device.linkedAt)))
            }
            // In a post-quantum device group: whether this device carries the account's key yet.
            if (!device.isThisDevice) {
                when (device.sameAccountKey) {
                    true -> {
                        add(stringRes(Res.string.marmot_devices_pq_same_key))
                    }

                    false -> {
                        add(stringRes(if (device.linkedBy == ownSlot) Res.string.marmot_devices_pq_waiting else Res.string.marmot_devices_pq_other_key))
                    }

                    null -> {}
                }
            }
        }.joinToString(" · ")

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBox(MaterialSymbols.PhonelinkLock, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(deviceName(device), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f, fill = false))
                if (device.isThisDevice) {
                    Text(
                        text = stringRes(Res.string.marmot_devices_this_device),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier =
                            Modifier
                                .padding(start = 8.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.tertiaryContainer)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            if (details.isNotEmpty()) {
                Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        IconButton(onClick = onSettings) {
            Icon(
                symbol = MaterialSymbols.Tune,
                contentDescription = stringRes(Res.string.marmot_devices_settings),
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onRename) {
            Icon(
                symbol = MaterialSymbols.Edit,
                contentDescription = stringRes(Res.string.marmot_devices_rename),
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!device.isThisDevice) {
            IconButton(onClick = onRemove) {
                Icon(
                    symbol = MaterialSymbols.Delete,
                    contentDescription = stringRes(Res.string.remove),
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

private fun statusLabel(status: DeviceStatusV1): StringResource? =
    when (status) {
        DeviceStatusV1.ACTIVE -> null
        DeviceStatusV1.INACTIVE -> Res.string.marmot_devices_status_inactive
        DeviceStatusV1.LEAVING -> Res.string.marmot_devices_status_leaving
        DeviceStatusV1.MOVED -> Res.string.marmot_devices_status_moved
    }

@Composable
private fun SignInRow(
    signIn: SignIn,
    onReject: (SignIn) -> Unit,
    onAccept: (SignIn) -> Unit,
    onDismiss: (SignIn) -> Unit = {},
) {
    val time = timeAgoNoDot(signIn.publishedAt)
    val text =
        when {
            signIn.state == DeviceGroupSignIns.State.LINKED_ELSEWHERE -> stringRes(Res.string.marmot_devices_sign_in_linked_elsewhere)
            signIn.state == DeviceGroupSignIns.State.REJECTED_ELSEWHERE -> stringRes(Res.string.marmot_devices_sign_in_rejected_elsewhere)
            signIn.kind == MarmotDeviceGroupManager.SignInClass.ALREADY_SIGNED_IN -> stringRes(Res.string.marmot_devices_sign_in_earlier, time)
            signIn.kind == MarmotDeviceGroupManager.SignInClass.REJECTED -> stringRes(Res.string.marmot_devices_sign_in_rejected, time)
            signIn.kind == MarmotDeviceGroupManager.SignInClass.REMOVED -> stringRes(Res.string.marmot_devices_sign_in_removed, time)
            else -> stringRes(Res.string.marmot_devices_sign_in_new, time)
        }
    val askable = signIn.kind == MarmotDeviceGroupManager.SignInClass.NEW_SIGN_IN || signIn.kind == MarmotDeviceGroupManager.SignInClass.ALREADY_SIGNED_IN
    val slot = signIn.slot.take(12)
    val details =
        buildList {
            if (signIn.client.isNotBlank()) add(signIn.client)
            add(if (signIn.confirmed) stringRes(Res.string.marmot_devices_sign_in_confirmed, slot) else slot)
            if (!signIn.signedIn) add(stringRes(Res.string.marmot_devices_sign_in_signed_out))
            if (signIn.previouslyLinkedHere) add(stringRes(Res.string.marmot_devices_sign_in_previously_linked))
        }.joinToString(" · ")
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBox(MaterialSymbols.Security, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 12.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (signIn.answeredElsewhere) {
            TextButton(onClick = { onDismiss(signIn) }) { Text(stringRes(Res.string.dismiss)) }
        } else if (askable && signIn.signedIn) {
            if (!signIn.confirmed) {
                val mine = if (signIn.beforeThisDevice) Res.string.marmot_sign_in_still_have else Res.string.marmot_sign_in_mine
                TextButton(onClick = { onAccept(signIn) }) { Text(stringRes(mine)) }
            }
            TextButton(onClick = { onReject(signIn) }) { Text(stringRes(Res.string.marmot_sign_in_not_me), color = MaterialTheme.colorScheme.error) }
        }
    }
}

/** "This wasn't me" asks once more: a rejection keeps that sign-in from linking and warns every device. */
@Composable
internal fun RejectSignInDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(symbol = MaterialSymbols.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringRes(Res.string.marmot_sign_in_reject_title)) },
        text = { Text(stringRes(Res.string.marmot_sign_in_reject_body)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringRes(Res.string.marmot_sign_in_reject_confirm), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}

/** The three roster settings of [device] (`device-group.md` "Devices"); each switch commits at once. */
@Composable
private fun DeviceSettingsDialog(
    device: LinkedDevice,
    onDismiss: () -> Unit,
    onChange: (addToAllChats: Boolean?, bringHistory: Boolean?, keepWhileInactive: Boolean?) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(deviceName(device)) },
        text = {
            Column {
                DeviceSettingSwitches(
                    addToAllChats = device.addToAllChats,
                    bringHistory = device.bringHistory,
                    keepWhileInactive = device.keepWhileInactive,
                    onAddToAllChats = { onChange(it, null, null) },
                    onBringHistory = { onChange(null, it, null) },
                    onKeepWhileInactive = { onChange(null, null, it) },
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.marmot_link_done)) } },
    )
}

/** The device settings' switches, for the settings dialog and the approving screen. [onKeepWhileInactive] null hides that one. */
@Composable
internal fun DeviceSettingSwitches(
    addToAllChats: Boolean,
    bringHistory: Boolean,
    keepWhileInactive: Boolean,
    onAddToAllChats: (Boolean) -> Unit,
    onBringHistory: (Boolean) -> Unit,
    onKeepWhileInactive: ((Boolean) -> Unit)?,
) {
    SettingsSwitchTile(
        icon = MaterialSymbols.Forum,
        title = Res.string.marmot_devices_setting_all_chats,
        description = Res.string.marmot_devices_setting_all_chats_desc,
        checked = addToAllChats,
        onCheckedChange = onAddToAllChats,
    )
    SettingsSwitchTile(
        icon = MaterialSymbols.History,
        title = Res.string.marmot_devices_setting_history,
        description = Res.string.marmot_devices_setting_history_desc,
        checked = bringHistory,
        onCheckedChange = onBringHistory,
    )
    if (onKeepWhileInactive != null) {
        SettingsSwitchTile(
            icon = MaterialSymbols.Schedule,
            title = Res.string.marmot_devices_setting_keep,
            description = Res.string.marmot_devices_setting_keep_desc,
            checked = keepWhileInactive,
            onCheckedChange = onKeepWhileInactive,
        )
    }
}

/** The open compromise warning, with what it gathers, and "I understand" to close it on this device. */
@Composable
private fun CompromiseBanner(
    items: List<CompromiseWarningItem>,
    onDismiss: () -> Unit,
) {
    Banner(
        symbol = MaterialSymbols.Shield,
        title = stringRes(Res.string.marmot_compromise_title),
        body = stringRes(Res.string.marmot_compromise_body),
        container = MaterialTheme.colorScheme.errorContainer,
        content = MaterialTheme.colorScheme.onErrorContainer,
        action = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CompromiseItems(items, MaterialTheme.colorScheme.onErrorContainer)
                TextButton(onClick = onDismiss) { Text(stringRes(Res.string.marmot_compromise_dismiss), color = MaterialTheme.colorScheme.onErrorContainer) }
            }
        },
    )
}

/** One line per item the compromise warning gathers. */
@Composable
internal fun CompromiseItems(
    items: List<CompromiseWarningItem>,
    color: Color,
) {
    items.forEach { item ->
        // A date, not "1h": the line reads "… marked as not you <when>" in every locale.
        val time = dateAndTimeOfDay(item.occurredAt)
        Text(
            stringRes(if (item.rejectedSignIn) Res.string.marmot_compromise_rejected else Res.string.marmot_compromise_foreign, time),
            style = MaterialTheme.typography.bodySmall,
            color = color,
        )
    }
}

@Composable
private fun LinkEntry(
    icon: MaterialSymbol,
    title: StringResource,
    description: StringResource,
    onClick: () -> Unit,
) {
    SettingsControlRow(icon = icon, title = stringRes(title), description = stringRes(description), onClick = onClick) {
        Icon(
            symbol = MaterialSymbols.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NoticeRow(
    symbol: MaterialSymbol,
    text: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(symbol = symbol, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

@Composable
private fun Explainer(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
internal fun Banner(
    symbol: MaterialSymbol,
    title: String,
    body: String?,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(container)
                .padding(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(symbol = symbol, contentDescription = null, modifier = Modifier.size(22.dp), tint = content)
        Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = content)
            body?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = content) }
            action?.invoke()
        }
    }
}

@Composable
private fun IconBox(
    symbol: MaterialSymbol,
    container: Color,
    tint: Color,
) {
    Box(
        modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(symbol = symbol, contentDescription = null, modifier = Modifier.size(20.dp), tint = tint)
    }
}
