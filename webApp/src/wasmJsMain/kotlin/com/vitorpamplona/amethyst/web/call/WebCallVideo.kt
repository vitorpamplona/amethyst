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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.web.call

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.MediaCallSession
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.ui.CallVideoSlots
import com.vitorpamplona.amethyst.web.playback.mediaStage
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

// Over the videos of the feed, which the call screen covers but their elements are still there.
private const val REMOTE_LAYER = 10
private const val PREVIEW_LAYER = 11

/**
 * The shared call screen's video on the web: a `<video>` per track, under the canvas, seen through a
 * part of it that is cleared, as `WebVideoSurface` shows a post's video. The controls drawn later
 * stay on top.
 */
internal class WebCallVideo(
    private val session: MediaCallSession<MediaTrack>,
) : CallVideoSlots {
    @Composable
    override fun RemoteVideo(
        peerPubKey: HexKey,
        modifier: Modifier,
        fallback: @Composable () -> Unit,
    ) {
        val tracks by session.remoteVideoTracks.collectAsState()
        val track = tracks[peerPubKey] ?: return fallback()
        TrackPicture(track, modifier, mirrored = false, REMOTE_LAYER)
    }

    @Composable
    override fun LocalVideo(
        modifier: Modifier,
        mirror: Boolean,
    ) {
        val track by session.localVideoTrack.collectAsState()
        track?.let { TrackPicture(it, modifier, mirror, PREVIEW_LAYER) }
    }
}

@Composable
private fun TrackPicture(
    track: MediaTrack,
    modifier: Modifier,
    mirrored: Boolean,
    layer: Int,
) {
    val density = LocalDensity.current.density
    val picture = remember(track, layer) { CallPicture(track, layer) }
    DisposableEffect(picture) {
        picture.show()
        onDispose { picture.remove() }
    }
    SideEffect { picture.mirror(mirrored) }
    Box(
        modifier
            .onGloballyPositioned { picture.moveTo(it, density) }
            .drawBehind { if (picture.hasFrame) drawRect(Color.Black, blendMode = BlendMode.Clear) },
    )
}

/** The element that shows [track], and the place on the page it takes, in CSS pixels. */
private class CallPicture(
    private val track: MediaTrack,
    private val layer: Int,
) {
    /** Until the first frame the screen behind stays visible. */
    var hasFrame by mutableStateOf(false)
        private set

    private var element: JsAny? = null
    private var left = 0.0
    private var top = 0.0
    private var width = 0.0
    private var height = 0.0
    private var mirrored = false

    fun show() {
        element =
            newCallPicture(mediaStage(), track, layer) {
                hasFrame = true
                place()
            }
        place()
    }

    fun remove() {
        element?.let(::removeCallPicture)
        element = null
        hasFrame = false
    }

    fun mirror(mirrored: Boolean) {
        if (this.mirrored == mirrored) return
        this.mirrored = mirrored
        place()
    }

    fun moveTo(
        coordinates: LayoutCoordinates,
        density: Float,
    ) {
        if (!coordinates.isAttached) return
        val start = coordinates.localToWindow(Offset.Zero)
        val end = coordinates.localToWindow(Offset(coordinates.size.width.toFloat(), coordinates.size.height.toFloat()))
        left = start.x.toDouble() / density
        top = start.y.toDouble() / density
        width = (end.x - start.x).toDouble() / density
        height = (end.y - start.y).toDouble() / density
        place()
    }

    private fun place() {
        element?.let { placeCallPicture(it, left, top, width, height, mirrored, shown = hasFrame && width > 0 && height > 0) }
    }
}
