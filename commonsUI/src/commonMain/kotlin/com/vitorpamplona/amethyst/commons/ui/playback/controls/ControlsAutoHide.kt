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
package com.vitorpamplona.amethyst.commons.ui.playback.controls

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** How long the controls stay over a playing video after the last touch, as on the desktop player. */
private const val CONTROLS_AUTO_HIDE_MILLIS = 3000L

/**
 * What keeps a video's controls on screen: a finger on the player ([observeTouches]) and the menus
 * opened from the controls ([HoldControls]). [AutoHideControls] hides them once neither does.
 */
@Stable
class ControlsAutoHideState {
    private var fingerDown by mutableStateOf(false)
    private var holds by mutableIntStateOf(0)

    internal val isHeld: Boolean get() = fingerDown || holds > 0

    /** Changes with every touch, so that one too short for [isHeld] to be seen still counts. */
    internal var touchCount by mutableIntStateOf(0)
        private set

    internal fun onPointers(anyDown: Boolean) {
        if (anyDown && !fingerDown) touchCount++
        fingerDown = anyDown
    }

    internal fun hold() {
        holds++
    }

    internal fun release() {
        holds--
    }
}

/** The player whose controls this is composed in; null where the controls don't hide by themselves. */
val LocalControlsAutoHide = staticCompositionLocalOf<ControlsAutoHideState?> { null }

/**
 * Keeps the player's controls on screen for as long as this is composed. Every menu, popup or
 * dialog opened from the controls calls it while open: many of them are drawn inside the controls
 * and would close with them.
 */
@Composable
fun HoldControls() {
    val autoHide = LocalControlsAutoHide.current ?: return
    DisposableEffect(autoHide) {
        autoHide.hold()
        onDispose { autoHide.release() }
    }
}

/** Tells [autoHide] about every finger on this, on the way down to the buttons, consuming nothing. */
fun Modifier.observeTouches(autoHide: ControlsAutoHideState): Modifier =
    pointerInput(autoHide) {
        awaitPointerEventScope {
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    autoHide.onPointers(anyDown = event.changes.any { it.pressed })
                }
            } finally {
                autoHide.onPointers(anyDown = false)
            }
        }
    }

/**
 * Hides the controls [CONTROLS_AUTO_HIDE_MILLIS] after the last touch, or for longer when the
 * system's accessibility settings ask for more time. The countdown runs only while they are on
 * screen, the video [isPlaying] and nothing in [autoHide] holds them, and it starts over whenever
 * one of those comes back. It never shows them.
 *
 * They stay while the video [isCasting] to another device, so the user sees that the transport is
 * disabled and finds the button that stops it.
 *
 * It waits in one effect that reads its state outside composition, so a touch recomposes nothing.
 */
@Composable
fun AutoHideControls(
    autoHide: ControlsAutoHideState,
    controllerVisible: MutableState<Boolean>,
    isPlaying: State<Boolean>,
    isCasting: Boolean,
) {
    // The effect outlives recompositions, and the caller can hand in a new state object.
    val currentControllerVisible by rememberUpdatedState(controllerVisible)
    val currentIsCasting by rememberUpdatedState(isCasting)
    val delayMillis =
        LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
            originalTimeoutMillis = CONTROLS_AUTO_HIDE_MILLIS,
            containsIcons = true,
            containsControls = true,
        ) ?: CONTROLS_AUTO_HIDE_MILLIS

    LaunchedEffect(autoHide, isPlaying, delayMillis) {
        // Which touch the countdown runs from, or null when nothing may hide them.
        fun countdown(): Int? {
            val canHide = currentControllerVisible.value && isPlaying.value && !currentIsCasting && !autoHide.isHeld
            return if (canHide) autoHide.touchCount else null
        }

        snapshotFlow { countdown() }.collectLatest { started ->
            if (started != null) {
                delay(delayMillis)
                // A finger that went down just now may not have reached this flow yet.
                if (countdown() == started) currentControllerVisible.value = false
            }
        }
    }
}
