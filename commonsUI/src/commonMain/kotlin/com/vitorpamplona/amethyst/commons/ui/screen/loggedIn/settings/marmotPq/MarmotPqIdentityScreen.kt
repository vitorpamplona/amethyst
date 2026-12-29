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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.marmotPq

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.keystorage.PqSeedState
import com.vitorpamplona.amethyst.commons.marmot.pq.MarmotPqIdentityViewModel
import com.vitorpamplona.amethyst.commons.marmot.pq.PqFingerprint
import com.vitorpamplona.amethyst.commons.marmot.pq.PqKeyShareState
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotPostQuantumSuite
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_unnamed
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_alert_changed
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_alert_changed_body
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_alert_downgrade
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_alert_downgrade_body
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_alert_new_key
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_alert_old_key
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_alerts_none
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_confirm
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_confirm_body
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_confirm_title
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_create
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_dismiss
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_explainer
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_failed
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_fingerprint
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_held_invites
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_held_invites_body
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_pinned_keys
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_retry
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_section_alerts
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_section_mine
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_status_active
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_status_loading
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_status_locked
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_status_new
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_status_none
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_status_not_kept
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_status_not_set_up
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_status_own_classical
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_status_own_founder
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_status_own_linker_gone
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_status_shared
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_status_unavailable
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_status_unavailable_keypackages
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_status_waiting
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_suite_refused_device_group
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_suite_section
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_suite_switch
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_suite_switch_desc
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_title
import com.vitorpamplona.amethyst.commons.resources.marmot_user_fallback_name
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.LoadUser
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsDivider
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSection
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSwitchTile
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.marmotDevices.Banner
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqIdentity
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.PeerPqKeyPins
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/** Everything the post-quantum identity screen draws, so a preview or a test can hand it a made-up state. */
data class MarmotPqIdentityScreenModel(
    /** Null when the account has no post-quantum identity (it cannot sign). */
    val status: AccountPqIdentity.Status?,
    val alerts: List<PeerPqKeyPins.Alert>,
    val pinnedKeys: Int,
    val heldInvites: Int,
    /** Where this device's key came from in its device group (kind 478). */
    val keyShare: PqKeyShareState = PqKeyShareState.NoDeviceGroup,
    /** The post-quantum suite setting, or null where the screen offers none. */
    val suite: PqSuiteModel? = null,
    /** Why there is no [status]: whether this device keeps a seed for the account. */
    val seedState: PqSeedState? = null,
    /** The seed is here, under a password that was not typed. */
    val seedLocked: Boolean = false,
    val creating: Boolean = false,
)

/** The per-account post-quantum suite setting as the screen draws it ([MarmotPostQuantumSuite]). */
data class PqSuiteModel(
    val on: Boolean,
    val busy: Boolean = false,
    /** Why the last change was refused, until dismissed. */
    val refusal: MarmotPostQuantumSuite.Refusal? = null,
)

/**
 * The account's post-quantum identity: this device's key and its fingerprint, the peer key
 * changes to review (each with a confirm flow), and the invites held until one is confirmed.
 */
@Composable
fun MarmotPqIdentityScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val viewModel: MarmotPqIdentityViewModel =
        viewModel(
            key = "MarmotPqIdentity" + accountViewModel.account.signer.pubKey,
            factory = MarmotPqIdentityViewModel.Factory(accountViewModel.account),
        )
    val status by viewModel.status.collectAsStateWithLifecycle()
    val seedState by viewModel.seedState.collectAsStateWithLifecycle()
    val seedLocked by viewModel.seedLocked.collectAsStateWithLifecycle()
    val creating by viewModel.creating.collectAsStateWithLifecycle()
    val alerts by viewModel.alerts.collectAsStateWithLifecycle()
    val pins by viewModel.pins.collectAsStateWithLifecycle()
    val held by viewModel.heldInvites.collectAsStateWithLifecycle()
    val failure by viewModel.failure.collectAsStateWithLifecycle()
    val keyShare by viewModel.keyShare.collectAsStateWithLifecycle()
    val suiteOn by viewModel.suiteOn.collectAsStateWithLifecycle()
    val suiteBusy by viewModel.suiteBusy.collectAsStateWithLifecycle()
    val suiteRefusal by viewModel.suiteRefusal.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { TopBarWithBackButton(stringRes(Res.string.marmot_pq_title), nav) },
    ) { padding ->
        MarmotPqIdentityContent(
            model =
                MarmotPqIdentityScreenModel(
                    status,
                    alerts,
                    pins.size,
                    held.size,
                    keyShare,
                    if (viewModel.suiteSwitchAvailable) PqSuiteModel(suiteOn, suiteBusy, suiteRefusal) else null,
                    seedState,
                    seedLocked,
                    creating,
                ),
            onRetry = viewModel::retry,
            onCreate = viewModel::create,
            onSuite = viewModel::setPostQuantumSuite,
            onConfirm = viewModel::confirm,
            onDismiss = viewModel::dismiss,
            modifier = Modifier.padding(padding),
        )
    }

    failure?.let {
        AlertDialog(
            onDismissRequest = viewModel::clearFailure,
            text = { Text(stringRes(Res.string.marmot_pq_failed)) },
            confirmButton = { TextButton(onClick = viewModel::clearFailure) { Text(stringRes(Res.string.cancel)) } },
        )
    }
}

@Composable
fun MarmotPqIdentityContent(
    model: MarmotPqIdentityScreenModel,
    onRetry: () -> Unit,
    onConfirm: (PeerPqKeyPins.Alert) -> Unit,
    onDismiss: (PeerPqKeyPins.Alert) -> Unit,
    modifier: Modifier = Modifier,
    onSuite: (Boolean) -> Unit = {},
    onCreate: () -> Unit = {},
) {
    var confirming by remember { mutableStateOf<PeerPqKeyPins.Alert?>(null) }

    Column(
        modifier =
            modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(
            text = stringRes(Res.string.marmot_pq_explainer),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        model.suite?.let { suite ->
            SettingsSection(Res.string.marmot_pq_suite_section) {
                SettingsSwitchTile(
                    icon = MaterialSymbols.Lock,
                    title = Res.string.marmot_pq_suite_switch,
                    description = Res.string.marmot_pq_suite_switch_desc,
                    checked = suite.on,
                    onCheckedChange = { if (!suite.busy) onSuite(it) },
                )
                if (suite.refusal == MarmotPostQuantumSuite.Refusal.POST_QUANTUM_DEVICE_GROUP) {
                    SettingsDivider()
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(symbol = MaterialSymbols.Warning, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
                        Text(
                            text = stringRes(Res.string.marmot_pq_suite_refused_device_group),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
            }
        }

        SettingsSection(Res.string.marmot_pq_section_mine) {
            OwnKey(model, onRetry, onCreate)
        }

        if (model.heldInvites > 0) {
            Banner(
                symbol = MaterialSymbols.Warning,
                title = pluralStringRes(Res.plurals.marmot_pq_held_invites, model.heldInvites, model.heldInvites),
                body = stringRes(Res.string.marmot_pq_held_invites_body),
                container = MaterialTheme.colorScheme.errorContainer,
                content = MaterialTheme.colorScheme.onErrorContainer,
            )
        }

        SettingsSection(Res.string.marmot_pq_section_alerts) {
            if (model.alerts.isEmpty()) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(symbol = MaterialSymbols.CheckCircle, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = stringRes(Res.string.marmot_pq_alerts_none),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
            // Newest first; the same change seen in several groups is one row per group.
            model.alerts.asReversed().forEachIndexed { index, alert ->
                if (index > 0) SettingsDivider()
                PqAlertRow(alert, onConfirm = { confirming = alert }, onDismiss = { onDismiss(alert) })
            }
        }

        if (model.pinnedKeys > 0) {
            Text(
                text = pluralStringRes(Res.plurals.marmot_pq_pinned_keys, model.pinnedKeys, model.pinnedKeys),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }

    confirming?.let { alert ->
        ConfirmPqKeyDialog(
            alert = alert,
            onConfirm = {
                onConfirm(alert)
                confirming = null
            },
            onCancel = { confirming = null },
        )
    }
}

@Composable
private fun OwnKey(
    model: MarmotPqIdentityScreenModel,
    onRetry: () -> Unit,
    onCreate: () -> Unit,
) {
    val status = model.status
    val keyShare = model.keyShare
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (status) {
            null -> {
                NoKey(model.seedState, model.creating, onCreate)
            }

            is AccountPqIdentity.Status.Unknown -> {
                StatusLine(MaterialSymbols.Key, stringRes(Res.string.marmot_pq_status_loading), MaterialTheme.colorScheme.onSurfaceVariant)
            }

            is AccountPqIdentity.Status.Unavailable -> {
                StatusLine(MaterialSymbols.Error, stringRes(if (model.seedLocked) Res.string.marmot_pq_status_locked else Res.string.marmot_pq_status_unavailable), MaterialTheme.colorScheme.error)
                Text(
                    text = stringRes(Res.string.marmot_pq_status_unavailable_keypackages),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onRetry) { Text(stringRes(Res.string.marmot_pq_retry)) }
            }

            is AccountPqIdentity.Status.Active -> {
                StatusLine(MaterialSymbols.Shield, stringRes(Res.string.marmot_pq_status_active), MaterialTheme.colorScheme.primary)
                // A new device waiting for its linker's key minted one only to replace it: say that, not "created".
                if (status.generatedNow && keyShare !is PqKeyShareState.Waiting && keyShare !is PqKeyShareState.Shared) {
                    Text(
                        text = stringRes(Res.string.marmot_pq_status_new),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                KeyShareLine(keyShare)
                Text(
                    text = stringRes(Res.string.marmot_pq_fingerprint),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SelectionContainer {
                    Text(
                        text = PqFingerprint.full(status.pqPubKeyHash),
                        style = MaterialTheme.typography.bodyLarge,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

/** This device has no key for the account: why, what follows, and how to get one. */
@Composable
private fun NoKey(
    seedState: PqSeedState?,
    creating: Boolean,
    onCreate: () -> Unit,
) {
    val text =
        when (seedState) {
            null -> Res.string.marmot_pq_status_none

            PqSeedState.ACCOUNT_KEY_NOT_KEPT -> Res.string.marmot_pq_status_not_kept

            // Kept: the account's own key was saved after the account opened, so the seed can be too.
            PqSeedState.NOT_SET_UP, PqSeedState.KEPT -> Res.string.marmot_pq_status_not_set_up
        }
    StatusLine(MaterialSymbols.Info, stringRes(text), MaterialTheme.colorScheme.onSurfaceVariant)
    if (seedState == PqSeedState.NOT_SET_UP || seedState == PqSeedState.KEPT) {
        TextButton(onClick = onCreate, enabled = !creating) { Text(stringRes(Res.string.marmot_pq_create)) }
    }
}

/** Where the key came from, in the device group; nothing outside one. */
@Composable
private fun KeyShareLine(keyShare: PqKeyShareState) {
    val unnamed = stringRes(Res.string.marmot_devices_unnamed)
    val text =
        when (keyShare) {
            PqKeyShareState.NoDeviceGroup -> null
            PqKeyShareState.ClassicalDeviceGroup -> stringRes(Res.string.marmot_pq_status_own_classical)
            PqKeyShareState.Founder -> stringRes(Res.string.marmot_pq_status_own_founder)
            PqKeyShareState.LinkerGone -> stringRes(Res.string.marmot_pq_status_own_linker_gone)
            is PqKeyShareState.Shared -> stringRes(Res.string.marmot_pq_status_shared, keyShare.linkerLabel?.ifBlank { null } ?: unnamed)
            is PqKeyShareState.Waiting -> stringRes(Res.string.marmot_pq_status_waiting, keyShare.linkerLabel?.ifBlank { null } ?: unnamed)
        } ?: return
    val color = if (keyShare is PqKeyShareState.LinkerGone) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = color)
}

@Composable
private fun StatusLine(
    symbol: MaterialSymbol,
    text: String,
    tint: Color,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(symbol = symbol, contentDescription = null, modifier = Modifier.size(20.dp), tint = tint)
        Text(text = text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp))
    }
}

/** The member's display name, or the start of their key while the profile is not cached. */
@Composable
internal fun PqPeerName(
    account: HexKey,
    content: @Composable (String) -> Unit,
) {
    LoadUser(baseUserHex = account) { user ->
        content(user?.toBestDisplayName() ?: stringRes(Res.string.marmot_user_fallback_name, account.take(16)))
    }
}

/** One key change: who, what changed, the two fingerprints, and confirm / dismiss. */
@Composable
fun PqAlertRow(
    alert: PeerPqKeyPins.Alert,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PqPeerName(alert.account) { name ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(symbol = MaterialSymbols.Warning, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
                Text(
                    text =
                        stringRes(
                            if (alert.kind == PeerPqKeyPins.AlertKind.DOWNGRADE) Res.string.marmot_pq_alert_downgrade else Res.string.marmot_pq_alert_changed,
                            name,
                        ),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
        Text(
            text =
                stringRes(
                    if (alert.kind == PeerPqKeyPins.AlertKind.DOWNGRADE) Res.string.marmot_pq_alert_downgrade_body else Res.string.marmot_pq_alert_changed_body,
                ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        alert.pinnedHash?.let { Fingerprint(stringRes(Res.string.marmot_pq_alert_old_key, PqFingerprint.short(it))) }
        alert.observedHash?.let { Fingerprint(stringRes(Res.string.marmot_pq_alert_new_key, PqFingerprint.short(it))) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (alert.observedHash != null) TextButton(onClick = onConfirm) { Text(stringRes(Res.string.marmot_pq_confirm)) }
            TextButton(onClick = onDismiss) { Text(stringRes(Res.string.marmot_pq_dismiss)) }
        }
    }
}

@Composable
private fun Fingerprint(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
}

/** Confirming a new key: the full fingerprint, and the reminder to compare it with the person first. */
@Composable
fun ConfirmPqKeyDialog(
    alert: PeerPqKeyPins.Alert,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    PqPeerName(alert.account) { name ->
        AlertDialog(
            onDismissRequest = onCancel,
            title = { Text(stringRes(Res.string.marmot_pq_confirm_title, name)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringRes(Res.string.marmot_pq_confirm_body, name))
                    alert.observedHash?.let {
                        SelectionContainer {
                            Text(PqFingerprint.full(it), fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onConfirm) { Text(stringRes(Res.string.marmot_pq_confirm)) } },
            dismissButton = { TextButton(onClick = onCancel) { Text(stringRes(Res.string.cancel)) } },
        )
    }
}
