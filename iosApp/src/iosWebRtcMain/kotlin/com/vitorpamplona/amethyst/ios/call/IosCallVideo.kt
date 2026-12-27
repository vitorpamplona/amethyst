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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.MediaCallSession
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.ui.CallVideoSlots
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCMTLVideoView
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCVideoTrack
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import platform.CoreGraphics.CGAffineTransformIdentity
import platform.CoreGraphics.CGAffineTransformMakeScale
import platform.CoreGraphics.CGRectZero
import platform.UIKit.UIViewContentMode

/**
 * The shared call screen's video on iOS: a Metal `RTCMTLVideoView` per track, hosted in Compose
 * through [UIKitView], as Android hosts a `SurfaceViewRenderer`. The view is a renderer of its
 * track for as long as it is on screen.
 */
@OptIn(ExperimentalForeignApi::class)
internal class IosCallVideo(
    private val session: MediaCallSession<RTCVideoTrack>,
) : CallVideoSlots {
    @Composable
    override fun RemoteVideo(
        peerPubKey: HexKey,
        modifier: Modifier,
        fallback: @Composable () -> Unit,
    ) {
        val tracks by session.remoteVideoTracks.collectAsState()
        val track = tracks[peerPubKey] ?: return fallback()
        TrackView(track, modifier, mirror = false)
    }

    @Composable
    override fun LocalVideo(
        modifier: Modifier,
        mirror: Boolean,
    ) {
        val track by session.localVideoTrack.collectAsState()
        track?.let { TrackView(it, modifier, mirror) }
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
private fun TrackView(
    track: RTCVideoTrack,
    modifier: Modifier,
    mirror: Boolean,
) {
    // A new track gets a new view, so the old view's renderer comes off the old track.
    key(track) {
        UIKitView(
            factory = {
                RTCMTLVideoView(frame = CGRectZero.readValue()).apply {
                    videoContentMode = UIViewContentMode.UIViewContentModeScaleAspectFill
                    clipsToBounds = true
                    track.addRenderer(this)
                }
            },
            modifier = modifier,
            update = { view ->
                view.transform = if (mirror) CGAffineTransformMakeScale(-1.0, 1.0) else CGAffineTransformIdentity.readValue()
            },
            onRelease = { view -> track.removeRenderer(view) },
            // The picture takes no touches: the call controls above it do.
            properties = UIKitInteropProperties(isInteractive = false, isNativeAccessibilityEnabled = false),
        )
    }
}
