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
package com.vitorpamplona.amethyst.web.playback

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import com.vitorpamplona.amethyst.commons.ui.playback.player.AmethystPlayer
import com.vitorpamplona.amethyst.commons.ui.playback.player.VideoSize

/** A cleared part of the canvas that [player]'s element shows through, in CSS pixels of the page. */
internal class WebVideoHole(
    private val player: WebAmethystPlayer,
) {
    var left = 0.0
        private set
    var top = 0.0
        private set
    var width = 0.0
        private set
    var height = 0.0
        private set

    /** The CSS `object-fit` of the picture. */
    var fit = "cover"
        private set

    val isEmpty: Boolean get() = width <= 0 || height <= 0

    fun fitAs(newFit: String) {
        if (newFit == fit) return
        fit = newFit
        if (player.surface === this) player.placePicture()
    }

    /** Follows the layout, through scrolling and any scale a parent draws it at. */
    fun moveTo(
        coordinates: LayoutCoordinates,
        density: Float,
    ) {
        if (!coordinates.isAttached) return
        val start = coordinates.localToWindow(Offset.Zero)
        val end = coordinates.localToWindow(Offset(coordinates.size.width.toFloat(), coordinates.size.height.toFloat()))
        val newLeft = start.x.toDouble() / density
        val newTop = start.y.toDouble() / density
        val newWidth = (end.x - start.x).toDouble() / density
        val newHeight = (end.y - start.y).toDouble() / density
        if (newLeft == left && newTop == top && newWidth == width && newHeight == height) return
        left = newLeft
        top = newTop
        width = newWidth
        height = newHeight
        if (player.surface === this) player.placePicture()
    }
}

/**
 * The player's picture, in the video's own shape under [contentScale], as the other platforms lay
 * it out.
 *
 * Compose's own `HtmlElementView` lays an element over the canvas, hiding the controls and app bars
 * drawn on top of it. Here the element is under the canvas and this clears the pixels above it, so
 * whatever is drawn later covers the video, and parents clip it. The browser composites the frames:
 * the canvas isn't redrawn for each one, and a server without CORS headers, whose frames a page may
 * not draw itself, works too.
 *
 * Under a parent drawn half transparent (a screen fading in or out) the hole is cut in that
 * parent's own buffer, so the picture is missing until the fade ends.
 */
@Composable
internal fun WebVideoSurface(
    player: WebAmethystPlayer,
    contentScale: ContentScale,
    modifier: Modifier,
) {
    val size by rememberVideoSize(player)
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val video = size
        if (video.width <= 0 || video.height <= 0) return@BoxWithConstraints
        val ratio = video.width.toFloat() / video.height
        val shape =
            if (contentScale == ContentScale.Crop || contentScale == ContentScale.FillBounds || !constraints.hasBoundedHeight) {
                // Crop fills the box; an unbounded height takes the video's.
                if (constraints.hasBoundedHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(ratio)
            } else {
                Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = maxWidth / maxHeight > ratio)
            }
        val density = LocalDensity.current.density
        val hole = remember(player) { WebVideoHole(player) }
        // The box already has the video's shape: "cover" only spares it a line of black where rounding left a pixel.
        SideEffect { hole.fitAs(if (contentScale == ContentScale.FillBounds) "fill" else "cover") }
        DisposableEffect(hole) {
            player.attach(hole)
            onDispose { player.detach(hole) }
        }
        Box(
            shape
                .onGloballyPositioned { hole.moveTo(it, density) }
                .drawBehind {
                    if (player.hasPicture && player.surface === hole) drawRect(Color.Black, blendMode = BlendMode.Clear)
                },
        )
    }
}

/** The player's picture size, following it as it changes (a rendition switch in a stream). */
@Composable
private fun rememberVideoSize(player: WebAmethystPlayer): State<VideoSize> {
    val state = remember(player) { mutableStateOf(player.videoSize) }
    DisposableEffect(player) {
        val listener =
            object : AmethystPlayer.Listener {
                override fun onVideoSizeChanged(size: VideoSize) {
                    state.value = size
                }
            }
        player.addListener(listener)
        state.value = player.videoSize
        onDispose { player.removeListener(listener) }
    }
    return state
}
