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
package com.vitorpamplona.amethyst.commons.ui.translations

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.translation_point_capture
import com.vitorpamplona.amethyst.commons.resources.translation_point_go
import com.vitorpamplona.amethyst.commons.resources.translation_point_tap
import com.vitorpamplona.amethyst.commons.ui.DrawnLabel
import com.vitorpamplona.amethyst.commons.ui.LocalStringKeys
import com.vitorpamplona.amethyst.commons.ui.StringKeyRecorder
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import kotlin.math.min

/**
 * The label the user pointed at on the app's own screen, to fix its translation: the part of the
 * screen around it as they see it ([picture], a ring where they tapped) and the same part with
 * every label drawn as its key ([keyPicture]), with every key the screen drew ([drawn]).
 */
class PointedLabel(
    val drawn: Map<String, DrawnLabel>,
    val picture: ByteArray,
    val keyPicture: ByteArray,
)

/**
 * Asks the user to point at a label of the app's own screen. Shown by [LabelPointerHost] at the
 * app's root: a bar asks them to go to the screen and capture it, then the captured screen waits
 * for a tap on the label.
 */
object LabelPointer {
    internal val request = MutableStateFlow<CompletableDeferred<PointedLabel?>?>(null)

    @Volatile
    internal var hosts = 0

    /** Whether an app root is showing that can ask. */
    val available: Boolean get() = hosts > 0

    /** The label the user points at, or null when they cancel (or no app root shows). */
    suspend fun point(): PointedLabel? {
        if (!available) return null
        val asked = CompletableDeferred<PointedLabel?>()
        request.value?.complete(null)
        request.value = asked
        return try {
            asked.await()
        } finally {
            request.compareAndSet(asked, null)
        }
    }
}

/**
 * A picture of the whole app as drawn now, for a platform that draws popups and dialogs outside
 * the root (the desktop's window picture holds them). Null: the root's own layer, which shows
 * everything but separate windows.
 */
fun interface ScreenGrabber {
    suspend fun grab(): ImageBitmap?
}

private sealed interface Phase {
    data object Idle : Phase

    data object Armed : Phase

    data object Capturing : Phase

    class Pointing(
        val normal: ImageBitmap,
        val keys: ImageBitmap,
        val drawn: Map<String, DrawnLabel>,
    ) : Phase
}

/** Around [content], the whole app: answers [LabelPointer.point] for it. */
@Composable
fun LabelPointerHost(
    grabber: ScreenGrabber? = null,
    content: @Composable () -> Unit,
) {
    DisposableEffect(Unit) {
        LabelPointer.hosts++
        onDispose { LabelPointer.hosts-- }
    }
    val request by LabelPointer.request.collectAsState()
    var phase by remember { mutableStateOf<Phase>(Phase.Idle) }
    var recorder by remember { mutableStateOf<StringKeyRecorder?>(null) }
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()

    LaunchedEffect(request) { phase = if (request != null) Phase.Armed else Phase.Idle }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().drawWithContent {
                // Recorded only while capturing: a layer around the whole app every frame isn't free.
                if (phase == Phase.Capturing) {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                } else {
                    drawContent()
                }
            },
        ) {
            CompositionLocalProvider(LocalStringKeys provides recorder) { content() }
        }

        when (val now = phase) {
            Phase.Armed -> {
                CaptureBar(
                    onCapture = {
                        scope.launch {
                            phase = Phase.Capturing
                            try {
                                val normal = frame(layer, grabber)
                                // Every label redrawn as its key, recording each: the whole tree recomposes.
                                val keyed = StringKeyRecorder(showKeys = true)
                                recorder = keyed
                                val keys = frame(layer, grabber, frames = 3)
                                recorder = null
                                phase = Phase.Pointing(normal, keys, keyed.drawn.toMap())
                            } catch (e: Exception) {
                                Log.w("LabelPointer", "Could not capture the screen", e)
                                recorder = null
                                request?.complete(null)
                            }
                        }
                    },
                    onCancel = { request?.complete(null) },
                )
            }

            is Phase.Pointing -> {
                PointAtLabel(
                    now.normal,
                    onPoint = { at ->
                        val asked = request
                        scope.launch {
                            val pointed =
                                withContext(Dispatchers.Default) {
                                    PointedLabel(now.drawn, crop(now.normal, at, ring = true).toPng(), crop(now.keys, at, ring = true).toPng())
                                }
                            asked?.complete(pointed)
                        }
                    },
                    onCancel = { request?.complete(null) },
                )
            }

            else -> {}
        }
    }
}

/** The app as drawn after [frames] more frames: what changed has been drawn by then. */
private suspend fun frame(
    layer: GraphicsLayer,
    grabber: ScreenGrabber?,
    frames: Int = 2,
): ImageBitmap {
    repeat(frames) { withFrameNanos { } }
    return grabber?.grab() ?: layer.toImageBitmap()
}

@Composable
private fun PointerBar(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shadowElevation = 6.dp,
            modifier = Modifier.widthIn(max = 560.dp),
        ) { content() }
    }
}

@Composable
private fun CaptureBar(
    onCapture: () -> Unit,
    onCancel: () -> Unit,
) {
    PointerBar {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringRes(Res.string.translation_point_go), modifier = Modifier.weight(1f, fill = false))
            TextButton(onClick = onCancel) { Text(stringRes(Res.string.cancel), color = MaterialTheme.colorScheme.inversePrimary) }
            Button(onClick = onCapture) { Text(stringRes(Res.string.translation_point_capture)) }
        }
    }
}

@Composable
private fun PointAtLabel(
    screen: ImageBitmap,
    onPoint: (Offset) -> Unit,
    onCancel: () -> Unit,
) {
    Box(
        Modifier.fillMaxSize().pointerInput(screen) {
            detectTapGestures { tap ->
                // The picture fills the root, which may differ in size from it (a window picture in pixels).
                onPoint(Offset(tap.x * screen.width / size.width, tap.y * screen.height / size.height))
            }
        },
    ) {
        Image(screen, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        PointerBar {
            Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringRes(Res.string.translation_point_tap), modifier = Modifier.weight(1f, fill = false))
                TextButton(onClick = onCancel) { Text(stringRes(Res.string.cancel), color = MaterialTheme.colorScheme.inversePrimary) }
            }
        }
    }
}

/** The part of [screen] around [at], at most [CROP_WIDTH] by [CROP_HEIGHT], with a ring on [at]. */
internal fun crop(
    screen: ImageBitmap,
    at: Offset,
    ring: Boolean,
): ImageBitmap {
    val width = min(screen.width, CROP_WIDTH)
    val height = min(screen.height, CROP_HEIGHT)
    val left = (at.x.toInt() - width / 2).coerceIn(0, screen.width - width)
    val top = (at.y.toInt() - height / 2).coerceIn(0, screen.height - height)
    val out = ImageBitmap(width, height)
    val canvas = Canvas(out)
    canvas.drawImageRect(screen, IntOffset(left, top), IntSize(width, height), IntOffset.Zero, IntSize(width, height), Paint())
    if (ring) {
        val paint =
            Paint().apply {
                color = RING
                style = PaintingStyle.Stroke
                strokeWidth = RING_WIDTH
            }
        canvas.drawCircle(Offset(at.x - left, at.y - top), RING_RADIUS, paint)
    }
    return out
}

private const val CROP_WIDTH = 720
private const val CROP_HEIGHT = 400
private const val RING_RADIUS = 40f
internal const val RING_WIDTH = 5f
internal val RING = Color(0xFFE53935)
