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

import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.ui.CallVideoSlots
import com.vitorpamplona.amethyst.ui.call.session.CallSession
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

/** The shared call screen's video, drawn by org.webrtc's [SurfaceViewRenderer] from [session]'s tracks. */
class AndroidCallVideo(
    private val session: CallSession?,
) : CallVideoSlots {
    @Composable
    override fun RemoteVideo(
        peerPubKey: HexKey,
        modifier: Modifier,
        fallback: @Composable () -> Unit,
    ) {
        val session = session ?: return fallback()
        val tracks by session.remoteVideoTracks.collectAsState()
        val track = tracks[peerPubKey] ?: return fallback()
        VideoRenderer(videoTrack = track, eglBase = session.getEglBase(), modifier = modifier, mirror = false)
    }

    @Composable
    override fun LocalVideo(
        modifier: Modifier,
        mirror: Boolean,
    ) {
        val session = session ?: return
        val track by session.localVideoTrack.collectAsState()
        track?.let {
            VideoRenderer(videoTrack = it, eglBase = session.getEglBase(), modifier = modifier, mirror = mirror, zOrderMediaOverlay = true)
        }
    }
}

@Composable
fun VideoRenderer(
    videoTrack: VideoTrack,
    eglBase: org.webrtc.EglBase?,
    modifier: Modifier = Modifier,
    mirror: Boolean = false,
    zOrderMediaOverlay: Boolean = false,
) {
    // Track the current track so the update block can swap sinks when the
    // track reference changes (e.g. after renegotiation).
    val currentTrack = remember { mutableStateOf(videoTrack) }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                setMirror(mirror)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setZOrderMediaOverlay(zOrderMediaOverlay)
                eglBase?.eglBaseContext?.let { init(it, null) }
                videoTrack.addSink(this)
            }
        },
        update = { renderer ->
            renderer.setMirror(mirror)
            if (currentTrack.value !== videoTrack) {
                try {
                    currentTrack.value.removeSink(renderer)
                } catch (_: Exception) {
                }
                videoTrack.addSink(renderer)
                currentTrack.value = videoTrack
            }
        },
        onRelease = { renderer ->
            try {
                currentTrack.value.removeSink(renderer)
            } catch (_: Exception) {
            }
            renderer.release()
        },
    )
}

@Composable
fun KeepScreenOn() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val window = (context as? android.app.Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}
