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
package com.vitorpamplona.amethyst.desktop.platform

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.ui.awt.RenderSettings
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import java.awt.GraphicsEnvironment
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Skips a test that shows a real window unless it runs on Linux with a display. Only Wayland routes
 * touches this way, and CI runs these tests on Linux under xvfb, so a desktop on another OS only gets
 * windows flashing on its screen and no extra coverage.
 */
internal fun assumeLinuxDisplay() {
    assumeTrue("Shows a window; runs only on Linux, where Wayland touch lives", PlatformInfo.host.isLinux)
    assumeFalse(GraphicsEnvironment.isHeadless())
}

internal fun onShownFrame(block: (JFrame) -> Unit) {
    assumeLinuxDisplay()
    SwingUtilities.invokeAndWait {
        val frame = JFrame()
        try {
            frame.isUndecorated = true
            frame.setSize(SIZE, SIZE)
            frame.isVisible = true
            block(frame)
        } finally {
            frame.dispose()
        }
    }
}

private const val SIZE = 400

/** Compose's private way to a panel's scene, and what the app's lists and buttons make of the touches sent there. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class ComposeScenesTest {
    private lateinit var panel: ComposePanel
    private lateinit var router: TouchRouter
    private var time = 1000L

    private fun touching(
        content: @Composable () -> Unit,
        block: (settle: () -> Unit) -> Unit,
    ) {
        assumeLinuxDisplay()
        lateinit var frame: JFrame
        SwingUtilities.invokeAndWait {
            frame = JFrame()
            frame.isUndecorated = true
            frame.setSize(SIZE, SIZE)
            panel = ComposePanel(renderSettings = RenderSettings.SwingGraphics())
            panel.setContent(content)
            frame.contentPane.add(panel)
            frame.isVisible = true
        }
        try {
            settle()
            SwingUtilities.invokeAndWait {
                val scene = assertNotNull(ComposeScenes.of(panel), "Compose moved the scene: see ComposeScenes")
                router = TouchRouter { ComposeTouchTarget(frame, panel, scene) }
            }
            block(::settle)
        } finally {
            SwingUtilities.invokeAndWait {
                panel.dispose()
                frame.dispose()
            }
        }
    }

    private fun settle() {
        repeat(10) {
            Thread.sleep(30)
            SwingUtilities.invokeAndWait {}
        }
    }

    private fun send(event: TouchEvent) = SwingUtilities.invokeAndWait { router.dispatch(event) }

    private fun down(
        finger: Int,
        y: Double,
    ) = send(TouchEvent.Down(finger, surface = 1, x = 200.0, y = y, time = time, serial = 1))

    private fun move(
        finger: Int,
        y: Double,
    ) {
        time += 10
        send(TouchEvent.Motion(finger, 200.0, y, time))
    }

    private fun up(finger: Int) = send(TouchEvent.Up(finger, time))

    @Test
    fun aListFollowsTheFingerAndGlidesOnAfterIt() {
        val list = LazyListState()
        val row = 50
        touching({ LazyColumn(Modifier.fillMaxSize(), list) { items(1000) { Box(Modifier.height(row.dp)) } } }) { settle ->
            // In points, as the drag is: the offset is in pixels.
            val scrolled = { list.firstVisibleItemIndex * row + list.firstVisibleItemScrollOffset / awtPixelScale(panel) }
            down(0, 350.0)
            for (y in 340 downTo 150 step 10) move(0, y.toDouble())
            settle()
            // All but the few pixels that tell a drag from a tap.
            val held = scrolled()
            assertTrue(held in 150f..200f, "the list moved by $held for a drag of 200")
            move(0, 140.0)
            move(0, 120.0)
            move(0, 100.0)
            up(0)
            settle()
            assertTrue(scrolled() > held + 100, "the list stopped at ${scrolled()}, $held before the lift")
        }
    }

    @Test
    fun aTapClicksAndALongPressIsToldApart() {
        val heard = mutableListOf<String>()
        touching({
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onLongPress = { heard += "long" }, onTap = { heard += "tap" }) })
        }) { settle ->
            down(0, 200.0)
            time += 50
            up(0)
            settle()
            assertEquals(listOf("tap"), heard)
            heard.clear()
            time += 1000
            down(0, 200.0)
            Thread.sleep(700)
            up(0)
            settle()
            assertEquals(listOf("long"), heard)
        }
    }

    @Test
    fun aButtonTakesATap() {
        var clicks = 0
        touching({ Box(Modifier.fillMaxSize().clickable { clicks++ }) }) { settle ->
            repeat(3) {
                down(0, 200.0)
                time += 50
                up(0)
                settle()
            }
            assertEquals(3, clicks)
        }
    }

    @Test
    fun twoFingersZoom() {
        var zoom = 1f
        touching({ Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTransformGestures { _, _, by, _ -> zoom *= by } }) }) { settle ->
            down(0, 150.0)
            down(1, 250.0)
            for (d in 5..50 step 5) {
                move(0, 150.0 - d)
                move(1, 250.0 + d)
            }
            up(0)
            up(1)
            settle()
            assertTrue(abs(zoom - 2f) < 0.4f, "zoomed $zoom for fingers twice as far apart")
        }
    }

    @Test
    fun aCancelledTouchDoesNotClick() {
        var clicks = 0
        touching({ Box(Modifier.fillMaxSize().clickable { clicks++ }) }) { settle ->
            down(0, 200.0)
            send(TouchEvent.Cancel)
            settle()
            assertEquals(0, clicks)
            down(0, 200.0)
            up(0)
            settle()
            assertEquals(1, clicks)
        }
    }
}
