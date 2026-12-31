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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.marmotGroup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.marmot.pq.GroupPqState
import com.vitorpamplona.amethyst.commons.marmot.pq.MarmotGroupPqViewModel
import com.vitorpamplona.amethyst.commons.marmot.pq.MarmotPqIdentityViewModel
import com.vitorpamplona.amethyst.commons.marmot.pq.PqActivationBlock
import com.vitorpamplona.amethyst.commons.marmot.pq.PqFingerprint
import com.vitorpamplona.amethyst.commons.marmot.pq.PqMemberRow
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_alert_changed
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_alert_downgrade
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_chat_banner_body
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_chat_banner_many
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_failed
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_group_blocked_members
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_group_blocked_no_key
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_group_blocked_other
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_group_confirm_body
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_group_drop_classical
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_group_not_required
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_group_push_warning
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_group_require
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_group_required
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_group_title
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_member_changed
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_member_key
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_member_none
import com.vitorpamplona.amethyst.commons.resources.marmot_pq_review
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.marmotDevices.Banner
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.marmotPq.ConfirmPqKeyDialog
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.marmotPq.PqAlertRow
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.marmotPq.PqPeerName
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.PeerPqKeyPins
import com.vitorpamplona.quartz.nip01Core.core.HexKey

@Composable
fun rememberGroupPqViewModel(
    nostrGroupId: HexKey,
    accountViewModel: AccountViewModel,
): MarmotGroupPqViewModel =
    viewModel(
        key = "MarmotGroupPq" + accountViewModel.account.signer.pubKey + nostrGroupId,
        factory = MarmotGroupPqViewModel.Factory(accountViewModel.account, nostrGroupId),
    )

/**
 * Group info's post-quantum block: whether the group requires post-quantum identities, the
 * admin's action to require them (with the push v1 warning), and the key changes seen here.
 */
@Composable
fun MarmotGroupPqSection(
    nostrGroupId: HexKey,
    accountViewModel: AccountViewModel,
) {
    val viewModel = rememberGroupPqViewModel(nostrGroupId, accountViewModel)
    val pqIdentity: MarmotPqIdentityViewModel =
        viewModel(
            key = "MarmotPqIdentity" + accountViewModel.account.signer.pubKey,
            factory = MarmotPqIdentityViewModel.Factory(accountViewModel.account),
        )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val working by viewModel.working.collectAsStateWithLifecycle()
    val failure by viewModel.failure.collectAsStateWithLifecycle()
    val current = state ?: return

    MarmotGroupPqContent(
        state = current,
        working = working,
        onRequire = viewModel::requirePostQuantum,
        onConfirm = pqIdentity::confirm,
        onDismiss = pqIdentity::dismiss,
    )

    failure?.let {
        AlertDialog(
            onDismissRequest = viewModel::clearFailure,
            text = { Text(stringRes(Res.string.marmot_pq_failed)) },
            confirmButton = { TextButton(onClick = viewModel::clearFailure) { Text(stringRes(Res.string.cancel)) } },
        )
    }
}

@Composable
fun MarmotGroupPqContent(
    state: GroupPqState,
    working: Boolean,
    onRequire: (dropClassical: Boolean) -> Unit,
    onConfirm: (PeerPqKeyPins.Alert) -> Unit,
    onDismiss: (PeerPqKeyPins.Alert) -> Unit,
) {
    var askRequire by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf<PeerPqKeyPins.Alert?>(null) }

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                symbol = if (state.required) MaterialSymbols.Shield else MaterialSymbols.Key,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = if (state.required) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringRes(Res.string.marmot_pq_group_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        Text(
            text = stringRes(if (state.required) Res.string.marmot_pq_group_required else Res.string.marmot_pq_group_not_required),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        when (state.block) {
            null -> {
                Button(onClick = { askRequire = true }, enabled = !working) { Text(stringRes(Res.string.marmot_pq_group_require)) }
            }

            PqActivationBlock.MEMBERS_WITHOUT_KEY -> {
                BlockText(pluralStringRes(Res.plurals.marmot_pq_group_blocked_members, state.membersWithoutKey.size, state.membersWithoutKey.size))
            }

            PqActivationBlock.NO_OWN_KEY -> {
                BlockText(stringRes(Res.string.marmot_pq_group_blocked_no_key))
            }

            PqActivationBlock.OTHER -> {
                BlockText(stringRes(Res.string.marmot_pq_group_blocked_other))
            }

            // Nothing to offer: a non-admin only sees the state, a group that requires it is done.
            PqActivationBlock.NOT_ADMIN, PqActivationBlock.ALREADY_REQUIRED -> {}
        }

        // The group requires both proofs: an admin may stop requiring the classical one.
        if (state.required && state.classicalRequired && state.isAdmin) {
            OutlinedButton(onClick = { onRequire(true) }, enabled = !working) { Text(stringRes(Res.string.marmot_pq_group_drop_classical)) }
        }

        state.alerts.asReversed().forEach { alert ->
            PqAlertRow(alert, onConfirm = { confirming = alert }, onDismiss = { onDismiss(alert) })
        }
    }

    if (askRequire) {
        AlertDialog(
            onDismissRequest = { askRequire = false },
            title = { Text(stringRes(Res.string.marmot_pq_group_require)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringRes(Res.string.marmot_pq_group_confirm_body))
                    if (state.pushV1InUse) {
                        Text(stringRes(Res.string.marmot_pq_group_push_warning), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    askRequire = false
                    onRequire(false)
                }) { Text(stringRes(Res.string.marmot_pq_group_require)) }
            },
            dismissButton = { TextButton(onClick = { askRequire = false }) { Text(stringRes(Res.string.cancel)) } },
        )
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
private fun BlockText(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A member row's second line: the key their leaf proves, or that it changed. */
@Composable
fun PqMemberLine(row: PqMemberRow) {
    val hash = row.pqPubKeyHash
    val (text, color) =
        when {
            row.needsAttention -> stringRes(Res.string.marmot_pq_member_changed) to MaterialTheme.colorScheme.error
            hash != null -> stringRes(Res.string.marmot_pq_member_key, PqFingerprint.short(hash)) to MaterialTheme.colorScheme.onSurfaceVariant
            else -> stringRes(Res.string.marmot_pq_member_none) to MaterialTheme.colorScheme.onSurfaceVariant
        }
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = color, fontFamily = if (hash != null && !row.needsAttention) FontFamily.Monospace else null)
}

/**
 * The chat's warning when a member's post-quantum key changed or vanished: it names the member
 * (or counts them), says to check with them, and opens the review.
 */
@Composable
fun MarmotPqAlertBanner(
    nostrGroupId: HexKey,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val viewModel = rememberGroupPqViewModel(nostrGroupId, accountViewModel)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val alerts = state?.alerts.orEmpty()
    if (alerts.isEmpty()) return
    val accounts = alerts.map { it.account }.distinct()

    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        if (accounts.size == 1) {
            PqPeerName(accounts.single()) { name ->
                Banner(
                    symbol = MaterialSymbols.Warning,
                    title =
                        stringRes(
                            if (alerts.all { it.kind == PeerPqKeyPins.AlertKind.DOWNGRADE }) Res.string.marmot_pq_alert_downgrade else Res.string.marmot_pq_alert_changed,
                            name,
                        ),
                    body = stringRes(Res.string.marmot_pq_chat_banner_body),
                    container = MaterialTheme.colorScheme.errorContainer,
                    content = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        } else {
            Banner(
                symbol = MaterialSymbols.Warning,
                title = pluralStringRes(Res.plurals.marmot_pq_chat_banner_many, accounts.size, accounts.size),
                body = stringRes(Res.string.marmot_pq_chat_banner_body),
                container = MaterialTheme.colorScheme.errorContainer,
                content = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
        TextButton(onClick = { nav.nav(Route.MarmotPqIdentitySettings) }, modifier = Modifier.align(Alignment.End)) {
            Text(stringRes(Res.string.marmot_pq_review))
        }
    }
}
