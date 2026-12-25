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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.room

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.nests.datasource.NestRoomFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.ui.components.PlatformBackHandler
import com.vitorpamplona.amethyst.commons.ui.note.LoadAddressableNote
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.room.lifecycle.AutoConnectAndTrackSpeakers
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.room.lifecycle.LeaveOnKick
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.room.lifecycle.LeaveOnRoomClosed
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.room.lifecycle.NestPresencePublisher
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.room.lifecycle.NestRoomEventCollectors
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.room.lifecycle.rememberNestViewModel
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.room.screen.NestFullScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.room.screen.NestPipScreen
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.BroadcastUiState
import com.vitorpamplona.amethyst.commons.viewmodels.ConnectionUiState
import com.vitorpamplona.amethyst.commons.viewmodels.NestViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.buildParticipantGrid
import com.vitorpamplona.amethyst.features.nests.resources.nest_loading_room
import com.vitorpamplona.amethyst.features.nests.resources.nest_unjoinable_back
import com.vitorpamplona.amethyst.features.nests.resources.nest_unjoinable_body
import com.vitorpamplona.amethyst.features.nests.resources.nest_unjoinable_title
import com.vitorpamplona.nestsclient.NestsRoomConfig
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.amethyst.features.nests.resources.Res as NestsRes

/**
 * How a room's visible part is presented: Android draws it straight into the room's
 * Activity (PiP included), iOS puts the full screen in a window-filling dialog and the
 * minimized room in a small floating card. Only the visuals go through it; the room's
 * effects (relay subscription, presence, audio) stay put while it switches.
 */
typealias NestRoomFrame = @Composable (isMinimized: Boolean, content: @Composable () -> Unit) -> Unit

/** [NestRoomFrame] that draws the room where it is composed. */
val InPlaceNestRoomFrame: NestRoomFrame = { _, content -> content() }

/**
 * An audio room, on every platform: resolves the kind-30312 note from
 * [addressValue], then hands control to [NestRoomBody]. [host] answers
 * what only the platform knows (the audio stack, PiP / the mini player,
 * the foreground service, where a tap on a profile goes).
 */
@Composable
fun NestRoomScreen(
    addressValue: String,
    accountViewModel: AccountViewModel,
    host: NestRoomHost,
    isMinimized: Boolean,
    onLeave: () -> Unit,
    onMinimize: () -> Unit,
    frame: NestRoomFrame = InPlaceNestRoomFrame,
) {
    CompositionLocalProvider(LocalNestRoomHost provides host) {
        NestRoomAddress(addressValue, accountViewModel, host, isMinimized, onLeave, onMinimize, frame)
    }
}

@Composable
private fun NestRoomAddress(
    addressValue: String,
    accountViewModel: AccountViewModel,
    host: NestRoomHost,
    isMinimized: Boolean,
    onLeave: () -> Unit,
    onMinimize: () -> Unit,
    frame: NestRoomFrame,
) {
    val parsedAddress = remember(addressValue) { Address.parse(addressValue) }
    if (parsedAddress == null) {
        // Malformed address — show the unjoinable state so the user
        // gets a clear path back instead of staring at a black screen
        // while the room sits behind a useless address.
        frame(false) { UnjoinableRoomState(onLeave = onLeave) }
        return
    }

    LoadAddressableNote(parsedAddress) { addressableNote ->
        if (addressableNote == null) {
            // Note hasn't resolved yet — relay subscription is in
            // flight. Render a centered spinner so the user sees that
            // we're working on it (audit Android #6).
            frame(isMinimized) { LoadingRoomState() }
            return@LoadAddressableNote
        }
        val event by observeNoteEvent<MeetingSpaceEvent>(addressableNote, accountViewModel)

        val current = event
        if (current == null) {
            frame(isMinimized) { LoadingRoomState() }
            return@LoadAddressableNote
        }
        val service = current.service()
        val endPoint = current.endpoint()
        if (service.isNullOrBlank() || endPoint.isNullOrBlank()) {
            frame(false) { UnjoinableRoomState(onLeave = onLeave) }
            return@LoadAddressableNote
        }
        val viewModel =
            rememberNestViewModel(
                NestsRoomConfig(
                    authBaseUrl = service,
                    endpoint = endPoint,
                    hostPubkey = current.pubKey,
                    roomId = current.dTag(),
                    kind = current.kind,
                ),
                accountViewModel.account.signer,
                host,
            )

        NestRoomBody(
            event = current,
            roomNote = addressableNote,
            viewModel = viewModel,
            accountViewModel = accountViewModel,
            host = host,
            isMinimized = isMinimized,
            onLeave = onLeave,
            onMinimize = onMinimize,
            frame = frame,
        )
    }
}

/**
 * Centered spinner shown between activity launch and the first
 * resolved kind-30312 event. Replaces the previous black screen so
 * the user knows the room is being loaded, not stuck.
 */
@Composable
private fun LoadingRoomState() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator()
            Text(
                text = stringRes(NestsRes.string.nest_loading_room),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Terminal state for rooms whose kind-30312 doesn't carry the
 * service/endpoint pair the audio plane needs (or whose address is
 * malformed). Renders a clear explanation + a Back button so the
 * user can leave instead of force-killing the room.
 */
@Composable
private fun UnjoinableRoomState(onLeave: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringRes(NestsRes.string.nest_unjoinable_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringRes(NestsRes.string.nest_unjoinable_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            OutlinedButton(onClick = onLeave) {
                Text(stringRes(NestsRes.string.nest_unjoinable_back))
            }
        }
    }
}

/**
 * Per-room orchestration. Wires the [NestViewModel] to:
 *   - the relay subscription that feeds LocalCache
 *   - LocalCache → VM event collectors (presence, chat, reactions, kicks)
 *   - the platform's bridges ([NestRoomHost.SessionEffects]: Android's PIP
 *     and foreground service)
 *   - the kind-10312 presence publisher
 *
 * Each concern is one named composable from a sibling file. This
 * function stays a list of well-labelled wiring calls so the
 * room's lifecycle is readable end-to-end at a glance.
 */
@Composable
private fun NestRoomBody(
    event: MeetingSpaceEvent,
    roomNote: AddressableNote,
    viewModel: NestViewModel,
    accountViewModel: AccountViewModel,
    host: NestRoomHost,
    isMinimized: Boolean,
    onLeave: () -> Unit,
    onMinimize: () -> Unit,
    frame: NestRoomFrame,
) {
    val account = accountViewModel.account
    val localPubkey = account.signer.pubKey
    val roomATag = roomNote.idHex

    val ui by viewModel.uiState.collectAsState()
    val presences by viewModel.presences.collectAsState()

    // Single source of truth for "who is on the stage". Built from the
    // kind-30312 `p`-tags + the kind-10312 presence aggregator, with
    // the event author synthesised as the implicit HOST when they're
    // not in their own `p`-tags (per EGG-07; nostrnests' default).
    // This drives BOTH the StageGrid render AND the audio subscription
    // set, so the two stay in lockstep when a speaker (or the host)
    // emits `onstage=0` to step off the stage.
    val participantGrid =
        remember(event, presences) {
            buildParticipantGrid(
                participants = event.participants(),
                presences = presences,
                hostPubkey = event.pubKey,
                // Treat presence as authoritative only when fresher
                // than the role grant. nostrnests audience members
                // emit kind-10312 with `onstage=0` and never flip
                // it back on after a promotion — without this gate,
                // a freshly-promoted speaker would render in the
                // audience tab with role=SPEAKER, looking unchanged
                // to the host who just promoted them.
                roleGrantSec = event.createdAt,
            )
        }
    val onStageKeys =
        remember(participantGrid) {
            participantGrid.onStage.map { it.pubkey }.toSet()
        }
    val isOnStageMe = remember(onStageKeys, localPubkey) { localPubkey in onStageKeys }

    AutoConnectAndTrackSpeakers(viewModel, onStageKeys)

    // Auto-stop broadcast if the local user falls off the stage while
    // still publishing — covers two cases the manual Leave Stage button
    // doesn't:
    //   1. Host edits the kind-30312 to remove our `p`-tag (demotion).
    //      Without this effect, the broadcast keeps running until the
    //      user navigates away and the MoQ relay accepts the packets,
    //      so a demoted speaker can keep talking on nostrnests.
    //   2. The user taps Leave Stage on another client. Their kind-10312
    //      arrives with onstage=0, participantGrid drops them, we tear
    //      down here in mirror.
    // Driven by participantGrid + presence (the same source as the
    // StageGrid render), so it stays consistent with what the UI shows.
    LaunchedEffect(isOnStageMe, ui.broadcast) {
        if (!isOnStageMe &&
            (ui.broadcast is BroadcastUiState.Broadcasting || ui.broadcast == BroadcastUiState.Connecting)
        ) {
            viewModel.stopBroadcast()
            viewModel.setOnStage(false)
        }
    }

    // Re-sync the optimistic local intent flag with the role-derived
    // on-stage state whenever the user becomes on stage. Symmetric to
    // the auto-stop above: when `isOnStageMe` flips to true (initial
    // promotion or a re-promotion after a previous voluntary leave),
    // also flip `ui.onStageNow` back to true so [StageControlsBar]'s
    // `!ui.onStageNow` gate doesn't hide the talk button when their
    // role says they CAN talk. Without this, a promoted speaker
    // appeared on the stage grid but saw no speaker controls
    // — confirmed during testing on 2026-05-13.
    LaunchedEffect(isOnStageMe) {
        if (isOnStageMe) viewModel.setOnStage(true)
    }

    // Single REQ per relay covering chat, presence, reactions, admin
    // commands. See NestRoomFilterAssembler for the filter shape.
    NestRoomFilterAssemblerSubscription(roomNote, accountViewModel)

    // Read side: LocalCache → VM. Each kind has its own collector
    // (different VM hook per kind) plus the two eviction tickers.
    NestRoomEventCollectors(viewModel, event, roomATag, localPubkey)

    // Kick → leave the room.
    LeaveOnKick(viewModel, onLeave)

    // Host ended the room (status: CLOSED) → leave the room.
    // Same teardown path as kick — VM.onCleared() releases the
    // listener + speaker when the room's ViewModel store clears.
    LeaveOnRoomClosed(event, onLeave)

    // Hold a screen-on lock while the user is actively in the room so the
    // device doesn't lock and interrupt the audio session UI.
    if (ui.connection is ConnectionUiState.Connected) {
        host.KeepScreenOn()
    }

    // System bridges: Android's PIP overlay actions, foreground service
    // and PIP-close teardown.
    host.SessionEffects(viewModel, ui)

    // Hand-raise is screen-local UI state; presence-publish picks it
    // up via the heartbeat and emits onstage / muted / publishing
    // alongside.
    var handRaised by rememberSaveable(roomATag) { mutableStateOf(false) }
    NestPresencePublisher(
        account = account,
        event = event,
        ui = ui,
        handRaised = handRaised,
        // The leave event must outlive both this screen and the account (logout cancels its scope).
        leaveScope = host.leaveScope,
    )

    // Back gesture while connected = minimize (PIP, the mini player)
    // rather than tearing down the audio session. When disconnected
    // (lobby / Connecting / Failed) or the host can't minimize, we let
    // back fall through to the default (Android: Activity.finish()) so
    // the user can cancel out cleanly.
    val canMinimize = host.canMinimize && !isMinimized && ui.connection is ConnectionUiState.Connected
    PlatformBackHandler(enabled = canMinimize) { onMinimize() }

    frame(isMinimized) {
        if (isMinimized) {
            NestPipScreen(
                title = event.room(),
                onStage = participantGrid.onStage,
                ui = ui,
                viewModel = viewModel,
                handRaised = handRaised,
                accountViewModel = accountViewModel,
            )
        } else {
            NestFullScreen(
                event = event,
                roomNote = roomNote,
                participantGrid = participantGrid,
                viewModel = viewModel,
                ui = ui,
                accountViewModel = accountViewModel,
                handRaised = handRaised,
                onHandRaisedChange = { handRaised = it },
                onLeave = onLeave,
                onMinimize = onMinimize,
                canMinimize = host.canMinimize,
            )
        }
    }
}
