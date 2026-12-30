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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.marmot.invitations.MarmotInvitationFailure
import com.vitorpamplona.amethyst.commons.marmot.invitations.MarmotInvitationsViewModel
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.marmot_group_fallback_name
import com.vitorpamplona.amethyst.commons.resources.marmot_invitation_accept
import com.vitorpamplona.amethyst.commons.resources.marmot_invitation_accept_failed
import com.vitorpamplona.amethyst.commons.resources.marmot_invitation_decline
import com.vitorpamplona.amethyst.commons.resources.marmot_invitation_decline_all_body
import com.vitorpamplona.amethyst.commons.resources.marmot_invitation_decline_all_title
import com.vitorpamplona.amethyst.commons.resources.marmot_invitation_decline_body
import com.vitorpamplona.amethyst.commons.resources.marmot_invitation_decline_failed
import com.vitorpamplona.amethyst.commons.resources.marmot_invitation_decline_title
import com.vitorpamplona.amethyst.commons.resources.marmot_invitation_invited
import com.vitorpamplona.amethyst.commons.resources.marmot_invitation_invited_by
import com.vitorpamplona.amethyst.commons.resources.marmot_invitations_title
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.types.observeUserNameByHex
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.EditFieldModifier
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.marmot.client.MarmotInvitation
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/** The account's [MarmotInvitationsViewModel], one per screen. */
@Composable
fun rememberMarmotInvitationsViewModel(accountViewModel: AccountViewModel): MarmotInvitationsViewModel =
    rememberViewModel(
        key = "MarmotInvitationsViewModel",
        factory = MarmotInvitationsViewModel.Factory(accountViewModel.account),
    )

/**
 * The chats other accounts invited this account to that wait for an answer, at the top of the
 * group list (White Noise shows them first too). The chat is already joined: Accept only stops it
 * asking, Decline leaves it. Tapping a card opens the chat, read-only until answered.
 */
@Composable
fun MarmotPendingInvitationsSection(
    viewModel: MarmotInvitationsViewModel,
    accountViewModel: AccountViewModel,
    onOpen: (HexKey) -> Unit,
) {
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    val failure by viewModel.failure.collectAsStateWithLifecycle()
    if (pending.isEmpty() && failure == null) return

    Column(modifier = Modifier.fillMaxWidth()) {
        if (pending.isNotEmpty()) MarmotInvitationsHeader()
        pending.forEach { invitation ->
            MarmotInvitationCard(invitation, viewModel, accountViewModel, onOpen = { onOpen(invitation.nostrGroupId) })
            HorizontalDivider()
        }
        MarmotInvitationFailureNote(viewModel)
    }
}

/** The "Invitations" heading of [MarmotPendingInvitationsSection]. */
@Composable
fun MarmotInvitationsHeader() {
    Text(
        text = stringRes(Res.string.marmot_invitations_title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun MarmotInvitationCard(
    invitation: MarmotInvitation,
    viewModel: MarmotInvitationsViewModel,
    accountViewModel: AccountViewModel,
    onOpen: () -> Unit,
) {
    val chatroom = remember(invitation.nostrGroupId) { accountViewModel.account.marmotGroupList.getOrCreateGroup(invitation.nostrGroupId) }
    val displayName by chatroom.displayName.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val reachesOthers by viewModel.declineReachesOtherDevices.collectAsStateWithLifecycle()
    MarmotInvitationCardContent(
        groupName = displayName?.takeIf { it.isNotBlank() } ?: stringRes(Res.string.marmot_group_fallback_name, invitation.nostrGroupId.take(8)),
        invitedBy = invitedByText(invitation, accountViewModel),
        enabled = invitation.nostrGroupId !in busy,
        declineReachesOtherDevices = reachesOthers,
        onOpen = onOpen,
        onAccept = { viewModel.accept(invitation.nostrGroupId) },
        onDecline = { viewModel.decline(invitation.nostrGroupId) },
    )
}

/** One pending invitation in the list: the group, who invited, and Decline / Accept. */
@Composable
fun MarmotInvitationCardContent(
    groupName: String,
    invitedBy: String,
    enabled: Boolean,
    declineReachesOtherDevices: Boolean,
    onOpen: () -> Unit,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpen)
                .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = groupName,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = invitedBy,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
        MarmotInvitationButtons(enabled, declineReachesOtherDevices, onAccept, onDecline, Modifier.padding(top = 8.dp).align(Alignment.End))
    }
}

/**
 * Stands in for the composer while the chat's invitation waits for an answer: who invited the
 * account, and Accept / Decline. The history above stays readable.
 */
@Composable
fun MarmotInvitationComposer(
    invitation: MarmotInvitation,
    viewModel: MarmotInvitationsViewModel,
    accountViewModel: AccountViewModel,
) {
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val reachesOthers by viewModel.declineReachesOtherDevices.collectAsStateWithLifecycle()
    val failure by viewModel.failure.collectAsStateWithLifecycle()
    MarmotInvitationComposerContent(
        invitedBy = invitedByText(invitation, accountViewModel),
        enabled = invitation.nostrGroupId !in busy,
        declineReachesOtherDevices = reachesOthers,
        failure = failure,
        onAccept = { viewModel.accept(invitation.nostrGroupId) },
        onDecline = { viewModel.decline(invitation.nostrGroupId) },
        onDismissFailure = { viewModel.dismissFailure() },
    )
}

/** [MarmotInvitationComposer] from plain values. */
@Composable
fun MarmotInvitationComposerContent(
    invitedBy: String,
    enabled: Boolean,
    declineReachesOtherDevices: Boolean,
    failure: MarmotInvitationFailure?,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onDismissFailure: () -> Unit,
) {
    Column(
        modifier = EditFieldModifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = invitedBy,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        MarmotInvitationButtons(enabled, declineReachesOtherDevices, onAccept, onDecline, Modifier.padding(top = 8.dp))
        MarmotInvitationFailureNote(failure, onDismissFailure)
    }
}

@Composable
private fun invitedByText(
    invitation: MarmotInvitation,
    accountViewModel: AccountViewModel,
): String {
    val inviter = invitation.inviter
    return if (inviter != null) {
        stringRes(Res.string.marmot_invitation_invited_by, observeUserNameByHex(inviter, accountViewModel))
    } else {
        stringRes(Res.string.marmot_invitation_invited)
    }
}

/** Decline (after a confirmation that says whether it reaches linked devices) and Accept. */
@Composable
fun MarmotInvitationButtons(
    enabled: Boolean,
    declineReachesOtherDevices: Boolean,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier,
    startConfirming: Boolean = false,
) {
    var confirming by remember { mutableStateOf(startConfirming) }

    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { confirming = true }, enabled = enabled) {
            Text(stringRes(Res.string.marmot_invitation_decline))
        }
        Button(onClick = onAccept, enabled = enabled) {
            Text(stringRes(Res.string.marmot_invitation_accept))
        }
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = {
                Text(stringRes(if (declineReachesOtherDevices) Res.string.marmot_invitation_decline_all_title else Res.string.marmot_invitation_decline_title))
            },
            text = {
                Text(stringRes(if (declineReachesOtherDevices) Res.string.marmot_invitation_decline_all_body else Res.string.marmot_invitation_decline_body))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        onDecline()
                    },
                ) { Text(stringRes(Res.string.marmot_invitation_decline)) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(stringRes(Res.string.cancel)) }
            },
        )
    }
}

@Composable
private fun MarmotInvitationFailureNote(viewModel: MarmotInvitationsViewModel) {
    val failure by viewModel.failure.collectAsStateWithLifecycle()
    MarmotInvitationFailureNote(failure) { viewModel.dismissFailure() }
}

@Composable
private fun MarmotInvitationFailureNote(
    failure: MarmotInvitationFailure?,
    onDismiss: () -> Unit,
) {
    val message =
        when (failure) {
            MarmotInvitationFailure.ACCEPT -> stringRes(Res.string.marmot_invitation_accept_failed)
            MarmotInvitationFailure.DECLINE -> stringRes(Res.string.marmot_invitation_decline_failed)
            null -> return
        }
    Text(
        text = message,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onDismiss).padding(horizontal = 16.dp, vertical = 6.dp),
    )
}
