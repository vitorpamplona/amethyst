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
package com.vitorpamplona.amethyst.web.call

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.ui.CallScreen
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.call_dismiss
import com.vitorpamplona.amethyst.commons.resources.call_failed_start
import com.vitorpamplona.amethyst.commons.resources.call_permission_denied_title
import com.vitorpamplona.amethyst.commons.resources.web_call_blocked
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.KeepScreenBrightAndAwake
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.flow.StateFlow

/**
 * The call screen over the whole app while a call is up, as Android's `CallActivity` is a window of
 * its own: the shared [CallScreen] with the browser's media. Composed by `WebAppRoot.NavigationEffects`,
 * so it follows the logged-in account and sits inside the app's providers.
 *
 * [relayServices] keeps the relays connected while it is collected: a call needs them in a hidden tab too.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun WebCallLayer(
    coordinator: WebCallCoordinator,
    accountViewModel: AccountViewModel,
    relayServices: StateFlow<Any?>,
) {
    DisposableEffect(coordinator, accountViewModel) {
        coordinator.attach(accountViewModel)
        onDispose { coordinator.detach(accountViewModel) }
    }

    val active by coordinator.active.collectAsState()
    active?.let { call ->
        LaunchedEffect(relayServices) { relayServices.collect {} }

        Dialog(
            onDismissRequest = {},
            properties =
                DialogProperties(
                    dismissOnBackPress = false,
                    dismissOnClickOutside = false,
                    usePlatformDefaultWidth = false,
                    usePlatformInsets = false,
                    scrimColor = Color.Transparent,
                    animateTransition = false,
                ),
        ) {
            KeepScreenBrightAndAwake()
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                CallScreen(
                    callManager = call.callManager,
                    controls = call.controls,
                    video = call.video,
                    accountViewModel = call.accountViewModel,
                    onCallEnded = coordinator::dismissIfIdle,
                    // Accepting opens the devices, and that is when the browser asks for them.
                    rememberAccept = { _, accept -> accept },
                    onStartScreenShare = call.startScreenShare,
                )
                NewOutputNotice(coordinator, Modifier.align(Alignment.TopCenter).padding(top = 48.dp))
            }
        }
    }

    ObstacleDialog(coordinator)
}

/** Says which device the call plays on now: the button's icon can't tell two speakers apart. */
@Composable
private fun NewOutputNotice(
    coordinator: WebCallCoordinator,
    modifier: Modifier,
) {
    val snackbar = remember { SnackbarHostState() }
    val output by coordinator.newOutput.collectAsState()
    LaunchedEffect(output) {
        val name = output?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        snackbar.showSnackbar(name, duration = SnackbarDuration.Short)
        coordinator.newOutputSeen()
    }
    SnackbarHost(snackbar, modifier)
}

@Composable
private fun ObstacleDialog(coordinator: WebCallCoordinator) {
    val obstacle by coordinator.obstacle.collectAsState()
    val why = obstacle ?: return
    AlertDialog(
        onDismissRequest = coordinator::obstacleSeen,
        title = if (why == CallObstacle.BLOCKED) ({ Text(stringRes(Res.string.call_permission_denied_title)) }) else null,
        text = { Text(stringRes(if (why == CallObstacle.BLOCKED) Res.string.web_call_blocked else Res.string.call_failed_start)) },
        confirmButton = {
            TextButton(onClick = coordinator::obstacleSeen) { Text(stringRes(Res.string.call_dismiss)) }
        },
    )
}
