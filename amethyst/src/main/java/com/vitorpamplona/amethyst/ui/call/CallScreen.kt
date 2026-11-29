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
package com.vitorpamplona.amethyst.ui.call

import android.app.Activity
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallManager
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.ui.call.session.CallSession
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.ui.CallScreen as SharedCallScreen

/**
 * [CallActivity]'s call screen: the shared one (commonsUI `nipACWebRtcCalls/ui/CallScreen.kt`)
 * with Android's pieces plugged in: SurfaceViewRenderer video, the runtime permission request
 * before accepting, MediaProjection screen sharing and the keep-screen-on window flag.
 */
@Composable
fun CallScreen(
    callManager: CallManager,
    callSession: CallSession?,
    accountViewModel: AccountViewModel,
    onCallEnded: () -> Unit,
    isInPipMode: Boolean = false,
) {
    val context = LocalContext.current
    val mediaProjectionManager = remember(context) { context.getSystemService(MediaProjectionManager::class.java) }
    val screenShareLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.let { callSession?.startScreenShare(it) }
            }
        }
    val video = remember(callSession) { AndroidCallVideo(callSession) }

    KeepScreenOn()

    SharedCallScreen(
        callManager = callManager,
        controls = callSession,
        video = video,
        accountViewModel = accountViewModel,
        onCallEnded = onCallEnded,
        rememberAccept = { isVideo, accept -> rememberCallWithPermission(context, isVideo = isVideo, onCall = accept) },
        onStartScreenShare = {
            mediaProjectionManager?.createScreenCaptureIntent()?.let(screenShareLauncher::launch)
        },
        isInPipMode = isInPipMode,
    )
}
