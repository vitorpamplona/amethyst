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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.room.participants

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserInfo
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.error_dialog_zap_error
import com.vitorpamplona.amethyst.commons.resources.nest_chat_send_failed_title
import com.vitorpamplona.amethyst.commons.resources.nest_confirm_cancel
import com.vitorpamplona.amethyst.commons.resources.nest_confirm_force_mute_body
import com.vitorpamplona.amethyst.commons.resources.nest_confirm_force_mute_confirm
import com.vitorpamplona.amethyst.commons.resources.nest_confirm_force_mute_title
import com.vitorpamplona.amethyst.commons.resources.nest_confirm_kick_confirm
import com.vitorpamplona.amethyst.commons.resources.nest_confirm_kick_title
import com.vitorpamplona.amethyst.commons.resources.nest_force_mute
import com.vitorpamplona.amethyst.commons.resources.nest_force_mute_note
import com.vitorpamplona.amethyst.commons.resources.nest_hush_local
import com.vitorpamplona.amethyst.commons.resources.nest_hush_local_restore
import com.vitorpamplona.amethyst.commons.resources.nest_kick_action
import com.vitorpamplona.amethyst.commons.resources.nest_kick_audio_off
import com.vitorpamplona.amethyst.commons.resources.nest_no_app_to_open_link
import com.vitorpamplona.amethyst.commons.resources.nest_participant_follow
import com.vitorpamplona.amethyst.commons.resources.nest_participant_mute
import com.vitorpamplona.amethyst.commons.resources.nest_participant_unfollow
import com.vitorpamplona.amethyst.commons.resources.nest_participant_unmute
import com.vitorpamplona.amethyst.commons.resources.nest_participant_view_profile
import com.vitorpamplona.amethyst.commons.resources.nest_participant_zap
import com.vitorpamplona.amethyst.commons.resources.nest_participant_zap_split_unsupported
import com.vitorpamplona.amethyst.commons.resources.nest_role_host
import com.vitorpamplona.amethyst.commons.resources.nest_role_listener
import com.vitorpamplona.amethyst.commons.resources.nest_role_moderator
import com.vitorpamplona.amethyst.commons.resources.nest_role_speaker
import com.vitorpamplona.amethyst.commons.resources.nest_toast_host_action_failed_template_null
import com.vitorpamplona.amethyst.commons.resources.nest_toast_host_action_failed_title
import com.vitorpamplona.amethyst.commons.resources.no_wallet_found
import com.vitorpamplona.amethyst.commons.ui.components.rememberModalSheetState
import com.vitorpamplona.amethyst.commons.ui.components.toasts.multiline.UserBasedErrorMessage
import com.vitorpamplona.amethyst.commons.ui.components.visual.Consequence
import com.vitorpamplona.amethyst.commons.ui.components.visual.ConsequenceDialog
import com.vitorpamplona.amethyst.commons.ui.components.visual.GlyphDisc
import com.vitorpamplona.amethyst.commons.ui.components.visual.MemberConsequences
import com.vitorpamplona.amethyst.commons.ui.components.visual.MemberRole
import com.vitorpamplona.amethyst.commons.ui.components.visual.MemberSubject
import com.vitorpamplona.amethyst.commons.ui.components.visual.VisualTone
import com.vitorpamplona.amethyst.commons.ui.note.ClickableUserPicture
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.note.ZapCustomDialog
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.room.LocalNestRoomHost
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.room.NestRoomHost
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.wallet.payInvoice
import com.vitorpamplona.amethyst.commons.ui.wallet.rememberWalletAppLauncher
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.NestViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.RoomSpeakerCatalog
import com.vitorpamplona.quartz.experimental.nests.admin.AdminCommandEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.tags.ROLE
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

/**
 * Per-participant context sheet (T2 #2). Long-press on any participant
 * avatar — or single-tap on an audience / hand-raise avatar — opens
 * this sheet.
 *
 * Top-level layout: a [ParticipantSheetHeader] followed by
 * [AudienceActions] (View profile / Zap / Follow / Mute / Local hush)
 * and, when the local user is the host, [HostActions]
 * (Promote / Demote / Force-mute / Kick).
 *
 * Destructive host actions (Kick, Force-mute) and the Zap flow are
 * confirmed via a top-level [SheetDialog] state so the sub-composables
 * never own dialog window state themselves.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ParticipantHostActionsSheet(
    target: String,
    event: MeetingSpaceEvent,
    accountViewModel: AccountViewModel,
    nestViewModel: NestViewModel,
    onDismiss: () -> Unit,
    isLocalUserHost: Boolean = accountViewModel.account.signer.pubKey == event.pubKey,
    catalog: RoomSpeakerCatalog? = null,
) {
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val targetUser = remember(target) { LocalCache.getOrCreateUser(target) }

    // Reactive display name for confirmation-dialog bodies (kick /
    // force-mute) — `observeUserInfo` lets the dialog text track a
    // late-arriving metadata event without re-opening the sheet.
    val userInfo by observeUserInfo(targetUser, accountViewModel)
    val displayName = userInfo?.info?.bestName() ?: targetUser.pubkeyDisplayHex()
    val toasts = rememberParticipantToasts()

    var openDialog by rememberSaveable(stateSaver = SheetDialogSaver) {
        mutableStateOf<SheetDialog?>(null)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ParticipantSheetHeader(targetUser, catalog, accountViewModel)
            Spacer(Modifier.height(8.dp))
            AudienceActions(
                target = target,
                targetUser = targetUser,
                accountViewModel = accountViewModel,
                nestViewModel = nestViewModel,
                toasts = toasts,
                onZapRequested = { openDialog = SheetDialog.Zap },
                onDismiss = onDismiss,
            )
            if (isLocalUserHost && target != event.pubKey) {
                HostActions(
                    target = target,
                    event = event,
                    accountViewModel = accountViewModel,
                    nestViewModel = nestViewModel,
                    toasts = toasts,
                    onForceMuteRequested = { openDialog = SheetDialog.ForceMute },
                    onKickRequested = { openDialog = SheetDialog.Kick },
                    onDismiss = onDismiss,
                )
            }
        }
    }

    // Top-level dialog dispatch so the sub-composables never own
    // window state and the destructive actions live next to the
    // confirm dialog they belong to.
    when (openDialog) {
        SheetDialog.Zap -> {
            ParticipantZapDialog(
                target = target,
                accountViewModel = accountViewModel,
                zapSplitUnsupported = toasts.zapSplitUnsupported,
                onClose = {
                    openDialog = null
                    onDismiss()
                },
            )
        }

        SheetDialog.Kick -> {
            ConsequenceDialog(
                title = stringRes(Res.string.nest_confirm_kick_title),
                consequences =
                    listOf(
                        Consequence(MaterialSymbols.HeadsetOff, stringRes(Res.string.nest_kick_audio_off), VisualTone.BAD),
                        MemberConsequences.canRejoin(),
                    ),
                confirmLabel = stringRes(Res.string.nest_confirm_kick_confirm),
                subject = { MemberSubject(displayName) { ClickableUserPicture(baseUserHex = target, size = 32.dp, accountViewModel = accountViewModel) } },
                onConfirm = {
                    openDialog = null
                    val roomATag = ATag(event.kind, event.pubKey, event.dTag(), null)
                    // Two-step kick mirroring nostrnests' ProfileCard.tsx:
                    //   1. ephemeral kind-4312 ["action","kick"] kicks the
                    //      user off the audio plane
                    //   2. re-published kind-30312 with the target's p-tag
                    //      dropped removes them from the participant grid
                    //      so future presence events don't re-render them
                    broadcast(accountViewModel, AdminCommandEvent.kick(roomATag, target))
                    broadcast(accountViewModel, RoomParticipantActions.removeParticipant(event, target))
                    onDismiss()
                },
                onDismiss = { openDialog = null },
            )
        }

        SheetDialog.ForceMute -> {
            DestructiveConfirmDialog(
                title = stringRes(Res.string.nest_confirm_force_mute_title),
                body = stringRes(Res.string.nest_confirm_force_mute_body, displayName),
                confirmLabel = stringRes(Res.string.nest_confirm_force_mute_confirm),
                onConfirm = {
                    openDialog = null
                    val roomATag = ATag(event.kind, event.pubKey, event.dTag(), null)
                    broadcast(accountViewModel, AdminCommandEvent.forceMute(roomATag, target))
                    onDismiss()
                },
                onDismiss = { openDialog = null },
            )
        }

        null -> {}
    }
}

@Composable
private fun ParticipantSheetHeader(
    targetUser: User,
    catalog: RoomSpeakerCatalog?,
    accountViewModel: AccountViewModel,
) {
    UsernameDisplay(baseUser = targetUser, accountViewModel = accountViewModel)
    // moq-lite catalog summary, when the speaker has published one.
    // Tells the audience what codec / sample rate / channel count this
    // broadcast carries — visible cue that the seat is actually a live
    // audio source vs a silent stage slot.
    catalog?.primaryAudio()?.describe()?.let { line ->
        Text(
            text = line,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AudienceActions(
    target: String,
    targetUser: User,
    accountViewModel: AccountViewModel,
    nestViewModel: NestViewModel,
    toasts: ParticipantToasts,
    onZapRequested: () -> Unit,
    onDismiss: () -> Unit,
) {
    val roomHost = LocalNestRoomHost.current
    // Live state — read via collectAsState so the Follow / Mute labels
    // update if the kind-3 / mute-list publish lands while the sheet is
    // still on screen. Snapshotting `.flow.value` left stale labels:
    // re-opening the sheet right after a follow still showed "Follow".
    val followState by accountViewModel.account.kind3FollowList.flow
        .collectAsState()
    val hiddenState by accountViewModel.account.hiddenUsers.flow
        .collectAsState()
    val nestUi by nestViewModel.uiState.collectAsState()
    val nestPresences by nestViewModel.presences.collectAsState()

    val isFollowing = target in followState.authors
    val isHidden = target in hiddenState.hiddenUsers
    val isSelf = target == accountViewModel.account.signer.pubKey
    val targetIsBroadcasting = nestPresences[target]?.publishing == true

    // View Profile — the room has no nav stack of its own, so the host
    // opens the profile in the app (Android: a `nostr:npub1...` deep link
    // to MainActivity, with the foreground service keeping the audio
    // alive; iOS: the app's nav behind the collapsed room).
    ActionRow(stringRes(Res.string.nest_participant_view_profile)) {
        openProfile(roomHost, target, accountViewModel, toasts.noAppMessage)
        onDismiss()
    }

    ActionRow(stringRes(Res.string.nest_participant_zap)) { onZapRequested() }

    ActionRow(
        text =
            stringRes(
                if (isFollowing) Res.string.nest_participant_unfollow else Res.string.nest_participant_follow,
            ),
    ) {
        if (isFollowing) {
            accountViewModel.unfollow(targetUser)
        } else {
            accountViewModel.follow(targetUser)
        }
        onDismiss()
    }

    ActionRow(
        text =
            stringRes(
                if (isHidden) Res.string.nest_participant_unmute else Res.string.nest_participant_mute,
            ),
    ) {
        if (isHidden) {
            accountViewModel.show(targetUser)
        } else {
            accountViewModel.hide(targetUser)
        }
        onDismiss()
    }

    // Local hush — silences only this speaker in our own playback.
    // Available to anyone (not host-only) since it affects nothing on
    // the wire. Skip self because we don't subscribe to our own
    // broadcast loopback. Hidden when the target isn't currently
    // broadcasting: the volume gate attaches to an active subscription,
    // so a hush against a pure listener was a silent no-op.
    if (!isSelf && targetIsBroadcasting) {
        val isHushedLocally = target in nestUi.locallyHushed
        ActionRow(
            text =
                stringRes(
                    if (isHushedLocally) Res.string.nest_hush_local_restore else Res.string.nest_hush_local,
                ),
        ) {
            nestViewModel.setLocalHushed(target, !isHushedLocally)
            onDismiss()
        }
    }
}

@Composable
private fun HostActions(
    target: String,
    event: MeetingSpaceEvent,
    accountViewModel: AccountViewModel,
    nestViewModel: NestViewModel,
    toasts: ParticipantToasts,
    onForceMuteRequested: () -> Unit,
    onKickRequested: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Pull the participant tag once; we use its role for Promote /
    // Demote visibility and canSpeak() — defined on ParticipantTag —
    // for the Force-mute gate.
    val targetTag = remember(event, target) { event.participants().firstOrNull { it.pubKey == target } }
    val targetRole = targetTag?.effectiveRole()
    val targetCanSpeak = targetTag?.canSpeak() == true
    val nestPresences by nestViewModel.presences.collectAsState()
    val targetIsBroadcasting = nestPresences[target]?.publishing == true

    fun hostAction(template: EventTemplate<out Event>?) {
        // Sign+publish runs inside a coroutine that surfaces ANY
        // failure as a toast. Success is confirmed by the UI moving
        // the target between stage/audience (or removing them), so
        // no success toast is needed — the previous "Promoted X"
        // toast was redundant once the kind-30312 + stale-presence
        // fixes made the grid update visible. Silent signer failures
        // (NIP-46 timeout, manual denial, etc.) still need to
        // surface because they're invisible from the host's POV.
        if (template == null) {
            accountViewModel.toastManager.toast(toasts.failedTitle, toasts.failedTemplateNull)
            onDismiss()
            return
        }
        onDismiss()
        broadcastWithDiagnostics(accountViewModel, template, toasts.failedTitle)
    }

    Spacer(Modifier.height(4.dp))

    // The role ladder: listener, speaker, moderator, host, with the target's rung lit. Tapping a
    // lower rung sets that role; the host rung is the room owner's and never offered. The three
    // "Promote to…" / "Demote to…" rows used to say the same thing in words.
    RoleLadder(
        current = targetRole,
        onPick = { role ->
            hostAction(
                if (role == ROLE.PARTICIPANT) {
                    RoomParticipantActions.demoteToListener(event, target)
                } else {
                    RoomParticipantActions.setRole(event, target, role)
                },
            )
        },
    )
    Spacer(Modifier.height(4.dp))

    // Force-mute is honor-based: the target's client must honor the
    // verb. Hidden unless the target can speak (by role) AND is
    // broadcasting right now — the command has nothing to mute
    // otherwise. The subtitle surfaces the "may be ignored" caveat so
    // the host doesn't expect a hard mute against non-Amethyst clients.
    if (targetCanSpeak && targetIsBroadcasting) {
        ActionRow(
            text = stringRes(Res.string.nest_force_mute),
            color = MaterialTheme.colorScheme.error,
        ) { onForceMuteRequested() }
        Text(
            text = stringRes(Res.string.nest_force_mute_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, bottom = 4.dp),
        )
    }
    ActionRow(
        text = stringRes(Res.string.nest_kick_action),
        color = MaterialTheme.colorScheme.error,
    ) { onKickRequested() }
}

@Composable
private fun ParticipantZapDialog(
    target: String,
    accountViewModel: AccountViewModel,
    zapSplitUnsupported: String,
    onClose: () -> Unit,
) {
    val noWalletFoundStr = stringRes(Res.string.no_wallet_found)
    val walletLauncher = rememberWalletAppLauncher()
    val targetMetadataNote =
        remember(target) {
            LocalCache.getOrCreateAddressableNote(MetadataEvent.createAddress(target))
        }
    ZapCustomDialog(
        onZapStarts = {},
        onClose = onClose,
        onError = { _, message, user ->
            accountViewModel.toastManager.toast(
                Res.string.error_dialog_zap_error,
                UserBasedErrorMessage(message, user),
            )
        },
        onProgress = { /* no progress UI inside the sheet — single-payable handoff is fast */ },
        onPayViaIntent = { payables ->
            if (payables.size == 1) {
                val payable = payables.first()
                walletLauncher.payInvoice(payable.invoice, noWalletFoundStr, { }) { error ->
                    accountViewModel.toastManager.toast(
                        Res.string.error_dialog_zap_error,
                        UserBasedErrorMessage(error, payable.info.user),
                    )
                }
            } else {
                // Split-zap targets are uncommon for personal LN addresses
                // and the ModalBottomSheet doesn't host a nav graph, so
                // we route the user back to the profile screen instead
                // of half-implementing the split flow here.
                accountViewModel.toastManager.toast(
                    Res.string.error_dialog_zap_error,
                    UserBasedErrorMessage(zapSplitUnsupported, null),
                )
            }
        },
        accountViewModel = accountViewModel,
        baseNote = targetMetadataNote,
    )
}

@Composable
private fun DestructiveConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                onClick = onConfirm,
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringRes(Res.string.nest_confirm_cancel))
            }
        },
    )
}

@Composable
private fun ActionRow(
    text: String,
    color: Color = Color.Unspecified,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        color = color,
        style = MaterialTheme.typography.bodyLarge,
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = 12.dp),
    )
}

/** Fire-and-forget broadcast; null templates short-circuit. */
private fun broadcast(
    accountViewModel: AccountViewModel,
    template: EventTemplate<out Event>?,
) {
    template ?: return
    // viewModelScope keeps the coroutine alive past onDismiss() removing
    // the sheet from composition; signer errors surface as toasts via
    // launchSigner's catch arms.
    accountViewModel.launchSigner { accountViewModel.account.signAndComputeBroadcast(template) }
}

/**
 * Sign+publish a host-action template and surface only FAILURES as
 * a toast. Success is implicit — the UI updates when the kind-30312
 * round-trips, so a success toast would be redundant. Any throw
 * (including the silent ones [launchSigner] Log.w-only's —
 * `TimedOutException`, `ManuallyUnauthorizedException`,
 * `CouldNotPerformException`,
 * `RunningOnBackgroundWithoutAutomaticPermissionException`,
 * `AutomaticallyUnauthorizedException`) becomes a visible error
 * toast with the exception's class name + message so the host knows
 * a remote-signer denial happened.
 */
private fun broadcastWithDiagnostics(
    accountViewModel: AccountViewModel,
    template: EventTemplate<out Event>,
    failedTitle: String,
) {
    accountViewModel.viewModelScope.launch(Dispatchers.IO) {
        try {
            accountViewModel.account.signAndComputeBroadcast(template)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            val klass = e::class.simpleName ?: "Throwable"
            val msg = e.message?.takeIf { it.isNotBlank() } ?: "no message"
            accountViewModel.toastManager.toast(failedTitle, "$klass: $msg")
        }
    }
}

private fun openProfile(
    host: NestRoomHost,
    target: String,
    accountViewModel: AccountViewModel,
    noAppMessage: String,
) {
    if (!host.openProfile(target)) {
        accountViewModel.toastManager.toast(
            Res.string.nest_chat_send_failed_title,
            noAppMessage,
            user = null,
        )
    }
}

/**
 * Mutually-exclusive dialog selector for the sheet. Serialised as the
 * enum constant name so `rememberSaveable` survives configuration
 * changes without a custom Parcelable wrapper.
 */
private enum class SheetDialog { Zap, Kick, ForceMute }

private val SheetDialogSaver: Saver<SheetDialog?, String> =
    Saver(
        save = { it?.name ?: "" },
        restore = { name -> name.takeIf { it.isNotEmpty() }?.let(SheetDialog::valueOf) },
    )

/**
 * Pre-resolved strings for the sheet's success toasts and inline error
 * fallbacks. Composable `stringRes(...)` can only be called from
 * @Composable scope, so the formatted-with-displayName variants are
 * computed once at composition and held in this holder; row onClicks
 * (which are not @Composable) read them by reference.
 */
private data class ParticipantToasts(
    val failedTitle: String,
    val failedTemplateNull: String,
    val noAppMessage: String,
    val zapSplitUnsupported: String,
)

@Composable
private fun rememberParticipantToasts(): ParticipantToasts =
    ParticipantToasts(
        failedTitle = stringRes(Res.string.nest_toast_host_action_failed_title),
        failedTemplateNull = stringRes(Res.string.nest_toast_host_action_failed_template_null),
        noAppMessage = stringRes(Res.string.nest_no_app_to_open_link),
        zapSplitUnsupported = stringRes(Res.string.nest_participant_zap_split_unsupported),
    )

private class LadderRung(
    val role: ROLE,
    val symbol: MaterialSymbol,
    val label: StringResource,
)

private val ROLE_LADDER =
    listOf(
        LadderRung(ROLE.PARTICIPANT, MaterialSymbols.Headphones, Res.string.nest_role_listener),
        LadderRung(ROLE.SPEAKER, MaterialSymbols.Mic, Res.string.nest_role_speaker),
        LadderRung(ROLE.MODERATOR, MemberRole.MODERATOR.symbol, Res.string.nest_role_moderator),
        LadderRung(ROLE.HOST, MemberRole.HOST.symbol, Res.string.nest_role_host),
    )

/** Four rungs from listener to host, the [current] one filled; a tap on another lower rung picks it. */
@Composable
private fun RoleLadder(
    current: ROLE?,
    onPick: (ROLE) -> Unit,
) {
    val currentRole = current ?: ROLE.PARTICIPANT
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ROLE_LADDER.forEachIndexed { index, rung ->
            if (index > 0) {
                Icon(
                    symbol = MaterialSymbols.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(16.dp),
                )
            }
            val selected = rung.role == currentRole
            val pickable = !selected && rung.role != ROLE.HOST
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .clip(MaterialTheme.shapes.medium)
                        .then(if (pickable) Modifier.clickable { onPick(rung.role) } else Modifier)
                        .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                GlyphDisc(
                    symbol = rung.symbol,
                    tone = if (selected) VisualTone.ACCENT else VisualTone.NEUTRAL,
                    contentDescription = null,
                    size = 36.dp,
                    solid = selected,
                )
                Text(
                    text = stringRes(rung.label),
                    style = MaterialTheme.typography.labelSmall,
                    color =
                        if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else if (pickable) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.outline
                        },
                    maxLines = 1,
                )
            }
        }
    }
}
