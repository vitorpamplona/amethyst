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
package com.vitorpamplona.amethyst.desktop.ui.media

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Size
import com.vitorpamplona.amethyst.commons.service.MediaLoadFailure
import com.vitorpamplona.amethyst.commons.service.image.withFullResolution
import com.vitorpamplona.amethyst.commons.ui.components.MediaFailureCard
import com.vitorpamplona.amethyst.commons.ui.components.animated.AnimatedGifImage
import com.vitorpamplona.amethyst.commons.ui.components.animated.AnimatedImageProbe
import com.vitorpamplona.amethyst.commons.ui.components.mediaLoadFailureOf

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ZoomableImage(
    url: String,
    modifier: Modifier = Modifier,
    onMediaPositioned: ((LayoutCoordinates, aspectRatio: Float?) -> Unit)? = null,
) {
    // Where the image's box sits and the loaded image's proportions: a viewer that animates the
    // image out of its thumbnail needs both, so it hears of the box only once the image is known.
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var aspectRatio by remember { mutableStateOf<Float?>(null) }

    fun report() {
        val c = coordinates ?: return
        if (loaded) onMediaPositioned?.invoke(c, aspectRatio)
    }

    // Why the image didn't load, shown in its place; Retry bumps [attempt] to load it again.
    var failure by remember(url) { mutableStateOf<MediaLoadFailure?>(null) }
    var attempt by remember(url) { mutableIntStateOf(0) }

    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        },
                        // Consumed so a click on the image never reaches the backdrop's dismiss.
                        onTap = {},
                    )
                }.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type == PointerEventType.Scroll) {
                                val change = event.changes.firstOrNull()
                                val scrollDelta = change?.scrollDelta?.y ?: 0f
                                val zoomFactor = if (scrollDelta > 0) 0.9f else 1.1f
                                val newScale = (scale * zoomFactor).coerceIn(0.5f, 10f)
                                if (newScale <= 1f || change == null) {
                                    // At or below the fitted size the image stays centered.
                                    offsetX = 0f
                                    offsetY = 0f
                                } else {
                                    // Zoom toward the cursor: the image point under it stays under it.
                                    offsetX = offsetKeepingPoint(change.position.x - size.width / 2f, offsetX, scale, newScale)
                                    offsetY = offsetKeepingPoint(change.position.y - size.height / 2f, offsetY, scale, newScale)
                                }
                                scale = newScale
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                }.pointerInput(Unit) {
                    // Dragged by the mouse or a finger, and zoomed by two.
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(0.5f, 10f)
                        if (newScale <= 1f) {
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            // The point that was between the fingers stays between them.
                            offsetX = offsetKeepingPoint(centroid.x - pan.x - size.width / 2f, offsetX, scale, newScale) + pan.x
                            offsetY = offsetKeepingPoint(centroid.y - pan.y - size.height / 2f, offsetY, scale, newScale) + pan.y
                        }
                        scale = newScale
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        val imageModifier =
            Modifier
                .fillMaxSize()
                // Before the user's zoom: the box as laid out, not as zoomed.
                .onGloballyPositioned {
                    coordinates = it
                    report()
                }.graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offsetX,
                    translationY = offsetY,
                )
        // The inline card probed the file already, so an animated WebP opens playing too.
        val animated = AnimatedImageProbe.isAnimated(url)
        key(attempt) {
            if (animated) {
                // No load callback here: the box stands in for the image.
                loaded = true
                AnimatedGifImage(
                    url = url,
                    contentDescription = null,
                    modifier = imageModifier,
                    contentScale = ContentScale.Fit,
                    scaleToDrawnSize = false,
                    onFailure = { failure = mediaLoadFailureOf(it) },
                )
            } else {
                // The picture's own pixels, not the window's: without a size Coil decodes to the box
                // the image fills, about the window, and zooming in only enlarges that. The phone's
                // viewer asks for the same (ZoomableContentView's fullResolution).
                val context = LocalPlatformContext.current
                val request =
                    remember(url, context) {
                        ImageRequest
                            .Builder(context)
                            .data(url)
                            .size(Size.ORIGINAL)
                            .build()
                    }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    modifier = imageModifier,
                    contentScale = ContentScale.Fit,
                    // The zoom is a layer scale, which a 1:1 copy at the fitted size can't follow:
                    // draw the decoded original, so zooming in shows its pixels.
                    transform = { it.withFullResolution() },
                    onState = { state ->
                        when (state) {
                            is AsyncImagePainter.State.Success -> {
                                val size = state.painter.intrinsicSize
                                aspectRatio = if (size.isSpecified && size.width > 0f && size.height > 0f) size.width / size.height else null
                                loaded = true
                                report()
                            }

                            is AsyncImagePainter.State.Error -> {
                                failure = mediaLoadFailureOf(state.result.throwable)
                                loaded = true
                                report()
                            }

                            else -> {}
                        }
                    },
                )
            }
        }

        failure?.let {
            MediaFailureCard(
                url = url,
                failure = it,
                modifier = Modifier.widthIn(max = 360.dp).height(260.dp),
                animated = animated,
                onRetry = {
                    failure = null
                    attempt++
                },
            )
        }
    }
}

/**
 * The layer offset that keeps the image point under the cursor in place when the scale goes from
 * [scale] to [newScale], along one axis. A graphics layer scales about its center and then
 * translates by the offset, so a point [fromCenter] away from the center shows image content
 * `(fromCenter - offset) / scale` from the image's center.
 */
internal fun offsetKeepingPoint(
    fromCenter: Float,
    offset: Float,
    scale: Float,
    newScale: Float,
): Float = fromCenter - (fromCenter - offset) * (newScale / scale)
