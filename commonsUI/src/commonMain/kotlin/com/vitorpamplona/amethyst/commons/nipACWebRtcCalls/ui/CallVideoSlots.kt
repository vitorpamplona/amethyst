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
package com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * How a platform draws call video into the shared call screen: Android puts an org.webrtc
 * `SurfaceViewRenderer` there, iOS an `RTCMTLVideoView`. The screen decides where video goes
 * and only asks for it while the peer has a live track ([com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallControls.remoteVideoPeers]).
 */
@Stable
interface CallVideoSlots {
    /**
     * [peerPubKey]'s camera, filling [modifier], or [fallback] when the platform has no track for
     * the peer at that moment (the screen's video set can trail the tracks by a frame).
     */
    @Composable
    fun RemoteVideo(
        peerPubKey: HexKey,
        modifier: Modifier,
        fallback: @Composable () -> Unit = {},
    )

    /** The local camera preview; nothing while there is no camera track. */
    @Composable
    fun LocalVideo(
        modifier: Modifier,
        mirror: Boolean,
    )
}

/** For a platform without call video: every peer shows as its avatar. */
object NoCallVideo : CallVideoSlots {
    @Composable
    override fun RemoteVideo(
        peerPubKey: HexKey,
        modifier: Modifier,
        fallback: @Composable () -> Unit,
    ) = fallback()

    @Composable
    override fun LocalVideo(
        modifier: Modifier,
        mirror: Boolean,
    ) {}
}
