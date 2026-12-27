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
package com.vitorpamplona.amethyst.ios.call

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.ui.CallScreen
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import platform.UIKit.UIApplication

/**
 * The call screen over the whole app while a call is up, as Android's `CallActivity` is a window
 * of its own: the shared [CallScreen] with iOS's media, video and permission request. Composed by
 * `IosAppRoot.NavigationEffects`, so it follows the logged-in account and sits inside the app's
 * providers (user finders, theme); a full-window dialog puts it above the shell.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun IosCallLayer(
    coordinator: IosCallCoordinator,
    accountViewModel: AccountViewModel,
) {
    DisposableEffect(coordinator, accountViewModel) {
        coordinator.attach(accountViewModel)
        onDispose { coordinator.detach(accountViewModel) }
    }

    val active by coordinator.active.collectAsState()
    val call = active ?: return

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
        KeepScreenAwake()
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            CallScreen(
                callManager = call.callManager,
                controls = call.controls,
                video = call.video,
                accountViewModel = call.accountViewModel,
                onCallEnded = coordinator::dismissIfIdle,
                rememberAccept = { isVideo, accept -> rememberIosCallWithPermission(isVideo, accept) },
                // Sharing the screen needs a broadcast upload extension, which the app does not have.
                onStartScreenShare = null,
            )
        }
    }
}

@Composable
private fun KeepScreenAwake() {
    DisposableEffect(Unit) {
        val app = UIApplication.sharedApplication
        val previous = app.idleTimerDisabled
        app.idleTimerDisabled = true
        onDispose { app.idleTimerDisabled = previous }
    }
}
