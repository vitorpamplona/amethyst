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
package com.vitorpamplona.amethyst.desktop.napplet

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * An off-screen Chromium page ([OffscreenNappletView]) drawn into Compose like an image, with the
 * pointer and the keyboard forwarded to it. Drawn by Compose, it clips, layers and moves with the
 * rest of the app (a note in the feed, a screen in a tab, a deck column, a transition), which
 * Chromium's own native view could not.
 *
 * The page takes the keyboard once clicked. [wheelNeedsFocus] leaves the wheel to what holds the
 * page until then (a note's feed scrolls past it); a screen's page takes the wheel at once.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun OffscreenPage(
    view: OffscreenNappletView,
    modifier: Modifier,
    wheelNeedsFocus: Boolean,
    onFocusChanged: (Boolean) -> Unit = {},
) {
    // Read only where it is drawn, so a new frame redraws the box instead of recomposing the page.
    val frame = view.frame.collectAsState()
    val cursor by view.cursor.collectAsState()
    val density = LocalDensity.current.density
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    // Leaving the screen, the box reports the layout it leaves in: that size never reaches the page.
    DisposableEffect(view) { onDispose { view.leave() } }

    Box(
        modifier
            .onSizeChanged { view.resize((it.width / density).roundToInt(), (it.height / density).roundToInt(), density.toDouble()) }
            // Before focusTarget(): key events reach the focused node and what wraps it, not what it wraps.
            .onKeyEvent { event ->
                // Not nativeKeyEvent: that is Compose's own event now, and a cast of it to AWT's failed
                // for every key, so none reached the page and Enter went on to open the note.
                val native = event.awtEventOrNull ?: return@onKeyEvent false
                view.key(native)
                true
            }.focusRequester(focus)
            .onFocusChanged {
                focused = it.isFocused
                view.focus(it.isFocused)
                onFocusChanged(it.isFocused)
            }
            // Not focusable(): that pins a note in the feed while focused, so a clicked game would play
            // on, unseen, after its note scrolled away.
            .focusTarget()
            .pointerHoverIcon(PointerIcon(cursor))
            .pointerInput(view, density) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val native = event.nativeEvent as? MouseEvent ?: continue
                        val position = event.changes.firstOrNull()?.position ?: continue
                        val x = (position.x / density).roundToInt()
                        val y = (position.y / density).roundToInt()
                        when (event.type) {
                            PointerEventType.Press -> {
                                focus.requestFocus()
                                // Already focused, the request changes nothing; Chromium may have
                                // dropped the focus meanwhile (a navigation), so it hears it again.
                                if (focused) view.refocus()
                                view.mouse(native, MouseEvent.MOUSE_PRESSED, x, y)
                                event.changes.forEach { it.consume() }
                            }

                            PointerEventType.Release -> {
                                view.mouse(native, MouseEvent.MOUSE_RELEASED, x, y)
                                event.changes.forEach { it.consume() }
                            }

                            PointerEventType.Move, PointerEventType.Enter -> {
                                view.mouse(native, if (native.id == MouseEvent.MOUSE_DRAGGED) MouseEvent.MOUSE_DRAGGED else MouseEvent.MOUSE_MOVED, x, y)
                            }

                            PointerEventType.Exit -> {
                                view.mouse(native, MouseEvent.MOUSE_EXITED, x, y)
                            }

                            PointerEventType.Scroll -> {
                                if ((focused || !wheelNeedsFocus) && native is MouseWheelEvent) {
                                    view.wheel(native, x, y)
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    }
                }
            }.pointerInput(view, density, wheelNeedsFocus) {
                fingers(
                    view = view,
                    takesDrags = { focused || !wheelNeedsFocus },
                    onTap = {
                        focus.requestFocus()
                        if (focused) view.refocus()
                    },
                )
            }.clipToBounds()
            .drawBehind {
                // Pixel for pixel from the top left, never scaled: the page is told the box's size
                // times the screen's density, so a frame that fits is exactly the box. One Chromium
                // painted for the box's last size (the paper growing from its loading height, a pane
                // that changed while the page was hidden) shows sharp, cropped or short, for the few
                // frames until the next one; scaled to fit it showed stretched, or zoomed and blurred.
                frame.value?.let { drawImage(it) }
            },
    )
}

/**
 * A finger on the page, where the mouse's events above carry none: a tap clicks, and a drag scrolls the
 * page along with the finger and lets it glide on when it lifts. A drag keeps to the way it set out, so
 * one down a page doesn't also shift it sideways, and is left to what holds the page unless [takesDrags].
 */
private suspend fun PointerInputScope.fingers(
    view: OffscreenNappletView,
    takesDrags: () -> Boolean,
    onTap: () -> Unit,
) = coroutineScope {
    val glides = this
    val decay = splineBasedDecay<Float>(this@fingers)
    var glide: Job? = null
    awaitEachGesture {
        val down = awaitFirstDown()
        if (down.type != PointerType.Touch) return@awaitEachGesture
        glide?.cancel()
        val x = (down.position.x / density).roundToInt()
        val y = (down.position.y / density).roundToInt()

        var sideways = false
        val start =
            awaitTouchSlopOrCancellation(down.id) { change, over ->
                if (takesDrags()) {
                    sideways = abs(over.x) > abs(over.y)
                    change.consume()
                }
            }
        if (start == null) {
            // Lifted in place, and nothing around the page made it a scroll of its own.
            val up = currentEvent.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if (!up.changedToUp()) return@awaitEachGesture
            up.consume()
            onTap()
            view.tap(up.uptimeMillis, x, y)
            return@awaitEachGesture
        }

        val velocity = VelocityTracker()
        // The page takes whole pixels of its own: what is left of one goes with the next move.
        var left = 0f

        fun scroll(
            pixels: Float,
            time: Long,
        ) {
            left += pixels / density
            val whole = left.roundToInt()
            left -= whole
            view.drag(time, x, y, whole, sideways)
        }
        velocity.addPointerInputChange(start)
        val lifted =
            drag(start.id) { change ->
                velocity.addPointerInputChange(change)
                val moved = change.positionChange()
                scroll(if (sideways) moved.x else moved.y, change.uptimeMillis)
                change.consume()
            }
        if (!lifted) return@awaitEachGesture
        val speed = velocity.calculateVelocity().let { if (sideways) it.x else it.y }
        glide =
            glides.launch {
                var gone = 0f
                AnimationState(initialValue = 0f, initialVelocity = speed).animateDecay(decay) {
                    scroll(value - gone, System.currentTimeMillis())
                    gone = value
                }
            }
    }
}
