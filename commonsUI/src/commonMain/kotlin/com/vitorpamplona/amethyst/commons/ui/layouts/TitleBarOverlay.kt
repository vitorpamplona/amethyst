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
package com.vitorpamplona.amethyst.commons.ui.layouts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Height of window controls the front end draws over the app's top-left corner, such as macOS's
 * traffic lights over a transparent title bar. The front end also reports it as the top window
 * inset; panes that don't sit under the controls take it back, so only the leading pane steps
 * below them. 0 where the system bars don't overlap the app that way (Android).
 */
val LocalTitleBarOverlay = staticCompositionLocalOf { 0.dp }

/**
 * Root-relative rectangles of top chrome (tab strip, top app bars) and pure non-interactive grab
 * areas (such as the top of the drawer banner beside macOS's traffic lights) that act as
 * window-drag handles on macOS. Passive regions (`direct = false`) let interactive children claim
 * drags/clicks first; direct regions (`direct = true`) consume primary presses immediately so an
 * enclosing scrollable cannot steal the drag while still allowing wheel scrolling.
 */
class WindowDragRegions {
    private data class Entry(
        val bounds: Rect,
        val direct: Boolean,
    )

    private val regions = LinkedHashMap<Any, Entry>()

    fun update(
        key: Any,
        bounds: Rect,
        direct: Boolean = false,
    ) {
        regions[key] = Entry(bounds, direct)
    }

    fun remove(key: Any) {
        regions.remove(key)
    }

    fun contains(point: Offset): Boolean = regions.values.any { it.bounds.contains(point) }

    fun isDirect(point: Offset): Boolean = regions.values.any { it.direct && it.bounds.contains(point) }
}

val LocalWindowDragRegions = staticCompositionLocalOf<WindowDragRegions?> { null }

/**
 * Registers this composable's root bounds as a window-drag handle when [LocalWindowDragRegions] is
 * provided (macOS windowed mode) and the composable sits near the top of the window
 * (`bounds.top <= maxTop`). Set [direct] to `true` only on non-interactive surfaces (no clickable
 * children inside) so drags there move the window immediately even inside a scrollable container.
 */
@Composable
fun Modifier.windowDragRegion(
    maxTop: Dp = 64.dp,
    direct: Boolean = false,
): Modifier {
    val regions = LocalWindowDragRegions.current ?: return this
    val key = remember { Any() }
    val maxTopPx = with(LocalDensity.current) { maxTop.toPx() }
    DisposableEffect(regions, key) {
        onDispose { regions.remove(key) }
    }
    return onGloballyPositioned { coords ->
        if (coords.isAttached) {
            val bounds = coords.boundsInRoot()
            if (!bounds.isEmpty && bounds.top <= maxTopPx) {
                regions.update(key, bounds, direct)
            } else {
                regions.remove(key)
            }
        }
    }
}
