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

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.call_permission_denied_cancel
import com.vitorpamplona.amethyst.commons.resources.call_permission_denied_open_settings
import com.vitorpamplona.amethyst.commons.resources.call_permission_denied_title
import com.vitorpamplona.amethyst.commons.resources.call_permission_denied_video
import com.vitorpamplona.amethyst.commons.resources.call_permission_denied_voice
import com.vitorpamplona.amethyst.commons.ui.stringRes
import platform.AVFAudio.AVAudioApplication
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.requestAccessForMediaType
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * Asks for the microphone, and the camera for a video call, then calls [onGranted] on the main
 * thread; otherwise [onDenied]. iOS asks once per permission and answers at once after that.
 */
internal fun requestCallPermissions(
    isVideo: Boolean,
    onGranted: () -> Unit,
    onDenied: () -> Unit,
) {
    fun onMain(block: () -> Unit) = dispatch_async(dispatch_get_main_queue()) { block() }
    AVAudioApplication.requestRecordPermissionWithCompletionHandler { micGranted ->
        if (!micGranted) {
            onMain(onDenied)
        } else if (!isVideo) {
            onMain(onGranted)
        } else {
            AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { cameraGranted ->
                onMain(if (cameraGranted) onGranted else onDenied)
            }
        }
    }
}

/**
 * [action] behind the call permissions, as Android's `rememberCallWithPermission`: a denial shows
 * the same "Permission needed" dialog, with a way to the app's Settings page.
 */
@Composable
internal fun rememberIosCallWithPermission(
    isVideo: Boolean,
    action: () -> Unit,
): () -> Unit {
    var showDenied by remember { mutableStateOf(false) }
    val currentAction by rememberUpdatedState(action)

    if (showDenied) {
        AlertDialog(
            onDismissRequest = { showDenied = false },
            title = { Text(stringRes(Res.string.call_permission_denied_title)) },
            text = { Text(stringRes(if (isVideo) Res.string.call_permission_denied_video else Res.string.call_permission_denied_voice)) },
            confirmButton = {
                TextButton(onClick = {
                    showDenied = false
                    NSURL.URLWithString(UIApplicationOpenSettingsURLString)?.let {
                        UIApplication.sharedApplication.openURL(it, options = emptyMap<Any?, Any?>(), completionHandler = null)
                    }
                }) { Text(stringRes(Res.string.call_permission_denied_open_settings)) }
            },
            dismissButton = {
                TextButton(onClick = { showDenied = false }) { Text(stringRes(Res.string.call_permission_denied_cancel)) }
            },
        )
    }

    return remember(isVideo) {
        { requestCallPermissions(isVideo, onGranted = { currentAction() }, onDenied = { showDenied = true }) }
    }
}
