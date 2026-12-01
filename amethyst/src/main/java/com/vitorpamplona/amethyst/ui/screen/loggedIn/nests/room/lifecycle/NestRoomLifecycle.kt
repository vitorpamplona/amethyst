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
package com.vitorpamplona.amethyst.ui.screen.loggedIn.nests.room.lifecycle

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.vitorpamplona.amethyst.commons.viewmodels.BroadcastUiState
import com.vitorpamplona.amethyst.commons.viewmodels.ConnectionUiState
import com.vitorpamplona.amethyst.commons.viewmodels.NestUiState
import com.vitorpamplona.amethyst.commons.viewmodels.NestViewModel
import com.vitorpamplona.amethyst.service.nests.NestForegroundService
import kotlinx.coroutines.flow.SharedFlow

/**
 * Bridge between the in-Compose VM state and the Activity-level
 * Picture-in-Picture controller: pushes mute / connected state UP
 * so the Activity can rebuild PIP RemoteActions and gate
 * `enterPictureInPictureMode` on Connected, and forwards mute
 * taps from the system PIP overlay DOWN into the VM.
 *
 * `Reconnecting` counts as connected so a transient transport blip
 * doesn't drop the user out of PIP — the listener's hot
 * SubscribeHandle pump preserves audio across the cutover.
 */
@Composable
internal fun PipBridge(
    ui: NestUiState,
    pipMuteSignal: SharedFlow<Unit>,
    viewModel: NestViewModel,
    onMuteState: (Boolean) -> Unit,
    onConnectedChange: (Boolean) -> Unit,
) {
    LaunchedEffect(ui.isMuted) { onMuteState(ui.isMuted) }

    val isConnectedNow =
        ui.connection is ConnectionUiState.Connected ||
            ui.connection is ConnectionUiState.Reconnecting
    LaunchedEffect(isConnectedNow) { onConnectedChange(isConnectedNow) }

    LaunchedEffect(viewModel) {
        pipMuteSignal.collect {
            viewModel.setMuted(!viewModel.uiState.value.isMuted)
        }
    }
}

/**
 * Drive [NestForegroundService] state from the room's connection
 * + broadcast UI state. Service lifecycle is tied to the
 * Composable's lifetime: stop on dispose so the notification
 * doesn't outlive a finished room.
 *
 * Reconnecting counts as live (same reasoning as PipBridge).
 */
@Composable
internal fun NestForegroundServiceLifecycle(ui: NestUiState) {
    val context = LocalContext.current
    val isLive =
        ui.connection is ConnectionUiState.Connected ||
            ui.connection is ConnectionUiState.Reconnecting
    val isBroadcasting = ui.broadcast is BroadcastUiState.Broadcasting
    LaunchedEffect(isLive, isBroadcasting) {
        when {
            isLive && isBroadcasting -> NestForegroundService.promoteToMicrophone(context)
            isLive -> NestForegroundService.startListening(context)
            else -> NestForegroundService.stop(context)
        }
    }
    DisposableEffect(Unit) { onDispose { NestForegroundService.stop(context) } }
}
