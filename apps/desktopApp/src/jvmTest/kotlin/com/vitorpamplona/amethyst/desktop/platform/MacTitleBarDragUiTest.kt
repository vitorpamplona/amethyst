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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalWindowDragRegions
import com.vitorpamplona.amethyst.commons.ui.layouts.WindowDragRegions
import com.vitorpamplona.amethyst.commons.ui.layouts.windowDragRegion
import org.junit.Rule
import java.awt.Point
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class MacTitleBarDragUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun dragInBandMovesWindowAtRetinaScale() {
        var windowPos = Point(100, 100)
        var screenPointer = Point(200, 114)

        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f)) {
                Box(
                    Modifier
                        .size(300.dp, 200.dp)
                        .testTag("root")
                        .titleBarWindowDrag(
                            band = 28.dp,
                            screenScale = { 2f },
                            pointerScreenLocation = { Point(screenPointer) },
                            windowLocation = { Point(windowPos) },
                            moveWindow = { x, y -> windowPos = Point(x, y) },
                            onDoubleClick = {},
                        ),
                )
            }
        }

        // 15 AWT points is past the 12 pt WindowDragSlop even at 2x Retina density
        // (previously failed because slop was mistakenly compared as 24 px against points).
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(100f, 20f))
            press(MouseButton.Primary)
        }
        screenPointer = Point(215, 119)
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(130f, 30f))
        }
        compose.onNodeWithTag("root").performMouseInput {
            release(MouseButton.Primary)
        }

        assertEquals(Point(115, 105), windowPos)
    }

    @Test
    fun dragOverClickableMovesWindowAndCancelsClick() {
        var windowPos = Point(100, 100)
        var screenPointer = Point(150, 114)
        val clicks = mutableIntStateOf(0)

        compose.setContent {
            Box(
                Modifier
                    .size(300.dp, 200.dp)
                    .testTag("root")
                    .titleBarWindowDrag(
                        band = 28.dp,
                        screenScale = { 1f },
                        pointerScreenLocation = { Point(screenPointer) },
                        windowLocation = { Point(windowPos) },
                        moveWindow = { x, y -> windowPos = Point(x, y) },
                        onDoubleClick = {},
                    ),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .testTag("button")
                        .clickable { clicks.intValue++ },
                )
            }
        }

        // Keep local pointer inside the button (as happens when the window moves with the cursor).
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(50f, 14f))
            press(MouseButton.Primary)
        }
        screenPointer = Point(170, 134)
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(52f, 14f))
        }
        screenPointer = Point(190, 154)
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(54f, 14f))
        }
        compose.onNodeWithTag("root").performMouseInput {
            release(MouseButton.Primary)
        }

        assertEquals(Point(140, 140), windowPos)
        assertEquals(0, clicks.intValue, "Dragging the window must cancel the underlying click")
    }

    @Test
    fun clickWithSmallWobbleOnClickableFiresClickWithoutMovingWindow() {
        var windowPos = Point(100, 100)
        var screenPointer = Point(150, 114)
        val clicks = mutableIntStateOf(0)

        compose.setContent {
            Box(
                Modifier
                    .size(300.dp, 200.dp)
                    .testTag("root")
                    .titleBarWindowDrag(
                        band = 28.dp,
                        screenScale = { 1f },
                        pointerScreenLocation = { Point(screenPointer) },
                        windowLocation = { Point(windowPos) },
                        moveWindow = { x, y -> windowPos = Point(x, y) },
                        onDoubleClick = {},
                    ),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .clickable { clicks.intValue++ },
                )
            }
        }

        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(50f, 14f))
            press(MouseButton.Primary)
        }
        screenPointer = Point(155, 116)
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(55f, 16f))
        }
        compose.onNodeWithTag("root").performMouseInput {
            release(MouseButton.Primary)
        }

        assertEquals(Point(100, 100), windowPos)
        assertEquals(1, clicks.intValue)
    }

    @Test
    fun childDragClaimedBeforeSlopPreventsWindowMove() {
        var windowPos = Point(100, 100)
        var screenPointer = Point(150, 114)
        var childDragged = false

        compose.setContent {
            Box(
                Modifier
                    .size(300.dp, 200.dp)
                    .testTag("root")
                    .titleBarWindowDrag(
                        band = 28.dp,
                        screenScale = { 1f },
                        pointerScreenLocation = { Point(screenPointer) },
                        windowLocation = { Point(windowPos) },
                        moveWindow = { x, y -> windowPos = Point(x, y) },
                        onDoubleClick = {},
                    ),
            ) {
                // Simulates a tab or dock panel claiming a horizontal drag at 8 dp (< 12 dp window slop).
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var sideways = 0f
                                while (true) {
                                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    sideways += change.positionChange().x
                                    if (abs(sideways) >= 8.dp.toPx()) {
                                        childDragged = true
                                        change.consume()
                                    }
                                }
                            }
                        },
                )
            }
        }

        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(50f, 14f))
            press(MouseButton.Primary)
        }
        screenPointer = Point(159, 114)
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(59f, 14f))
        }
        screenPointer = Point(190, 114)
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(90f, 14f))
        }
        compose.onNodeWithTag("root").performMouseInput {
            release(MouseButton.Primary)
        }

        assertEquals(true, childDragged)
        assertEquals(Point(100, 100), windowPos)
    }

    @Test
    fun backgroundWindowActivationDragMovesWindowWithoutClickingChildren() {
        var windowPos = Point(100, 100)
        var screenPointer = Point(150, 114)
        val clicks = mutableIntStateOf(0)

        // Simulates clickToActivate sitting outside titleBarWindowDrag on an unfocused window.
        val swallowFirstGesture =
            Modifier.pointerInput(Unit) {
                awaitPointerEventScope {
                    var swallowed = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (swallowed || event.type != PointerEventType.Press) continue
                        swallowed = true
                        event.changes.forEach { it.consume() }
                        while (true) {
                            val rest = awaitPointerEvent(PointerEventPass.Initial)
                            rest.changes.forEach { it.consume() }
                            if (rest.changes.none { it.pressed }) break
                        }
                    }
                }
            }

        compose.setContent {
            Box(
                Modifier
                    .size(300.dp, 200.dp)
                    .testTag("root")
                    .then(swallowFirstGesture)
                    .titleBarWindowDrag(
                        band = 28.dp,
                        screenScale = { 1f },
                        pointerScreenLocation = { Point(screenPointer) },
                        windowLocation = { Point(windowPos) },
                        moveWindow = { x, y -> windowPos = Point(x, y) },
                        onDoubleClick = {},
                    ),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .clickable { clicks.intValue++ },
                )
            }
        }

        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(50f, 14f))
            press(MouseButton.Primary)
        }
        screenPointer = Point(175, 130)
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(75f, 30f))
        }
        compose.onNodeWithTag("root").performMouseInput {
            release(MouseButton.Primary)
        }

        assertEquals(Point(125, 116), windowPos)
        assertEquals(0, clicks.intValue)
    }

    @Test
    fun dragInRegisteredTopChromeRegionBelowBandMovesWindow() {
        var windowPos = Point(100, 100)
        var screenPointer = Point(150, 140)
        val regions = WindowDragRegions()

        compose.setContent {
            Box(
                Modifier
                    .size(300.dp, 200.dp)
                    .testTag("root")
                    .titleBarWindowDrag(
                        band = 28.dp,
                        dragRegions = regions,
                        screenScale = { 1f },
                        pointerScreenLocation = { Point(screenPointer) },
                        windowLocation = { Point(windowPos) },
                        moveWindow = { x, y -> windowPos = Point(x, y) },
                        onDoubleClick = {},
                    ),
            ) {
                CompositionLocalProvider(LocalWindowDragRegions provides regions) {
                    Column {
                        Box(Modifier.fillMaxWidth().height(50.dp).windowDragRegion(maxTop = 48.dp))
                        Box(Modifier.fillMaxWidth().height(150.dp))
                    }
                }
            }
        }

        // y = 40 dp is below the 28 dp band, but inside the 50 dp top bar's drag region.
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(50f, 40f))
            press(MouseButton.Primary)
        }
        screenPointer = Point(180, 160)
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(80f, 60f))
        }
        compose.onNodeWithTag("root").performMouseInput {
            release(MouseButton.Primary)
        }
        assertEquals(Point(130, 120), windowPos)

        // y = 100 dp is outside both the band and the top bar's drag region.
        screenPointer = Point(150, 200)
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(50f, 100f))
            press(MouseButton.Primary)
        }
        screenPointer = Point(190, 240)
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(90f, 140f))
        }
        compose.onNodeWithTag("root").performMouseInput {
            release(MouseButton.Primary)
        }
        assertEquals(Point(130, 120), windowPos)
    }

    @Test
    fun secondaryMouseButtonDragDoesNotMoveWindow() {
        var windowPos = Point(100, 100)
        var screenPointer = Point(150, 114)

        compose.setContent {
            Box(
                Modifier
                    .size(300.dp, 200.dp)
                    .testTag("root")
                    .titleBarWindowDrag(
                        band = 28.dp,
                        screenScale = { 1f },
                        pointerScreenLocation = { Point(screenPointer) },
                        windowLocation = { Point(windowPos) },
                        moveWindow = { x, y -> windowPos = Point(x, y) },
                        onDoubleClick = {},
                    ),
            )
        }

        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(50f, 14f))
            press(MouseButton.Secondary)
        }
        screenPointer = Point(200, 150)
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(100f, 50f))
        }
        compose.onNodeWithTag("root").performMouseInput {
            release(MouseButton.Secondary)
        }

        assertEquals(Point(100, 100), windowPos)
    }

    @Test
    fun windowDragRegionIgnoresBarBelowMaxTop() {
        var windowPos = Point(100, 100)
        var screenPointer = Point(150, 195)
        val regions = WindowDragRegions()

        compose.setContent {
            Box(
                Modifier
                    .size(300.dp, 200.dp)
                    .testTag("root")
                    .titleBarWindowDrag(
                        band = 28.dp,
                        dragRegions = regions,
                        screenScale = { 1f },
                        pointerScreenLocation = { Point(screenPointer) },
                        windowLocation = { Point(windowPos) },
                        moveWindow = { x, y -> windowPos = Point(x, y) },
                        onDoubleClick = {},
                    ),
            ) {
                CompositionLocalProvider(LocalWindowDragRegions provides regions) {
                    Column {
                        Box(Modifier.fillMaxWidth().height(80.dp))
                        // Top = 80 dp > maxTop (48 dp), like a lower dock slot's top bar.
                        Box(Modifier.fillMaxWidth().height(50.dp).windowDragRegion(maxTop = 48.dp))
                    }
                }
            }
        }

        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(50f, 95f))
            press(MouseButton.Primary)
        }
        screenPointer = Point(190, 235)
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(90f, 135f))
        }
        compose.onNodeWithTag("root").performMouseInput {
            release(MouseButton.Primary)
        }

        assertEquals(Point(100, 100), windowPos)
    }

    @Test
    fun directDragRegionInsideLazyColumnMovesWindowWithoutScrolling() {
        var windowPos = Point(100, 100)
        var screenPointer = Point(150, 145)
        val regions = WindowDragRegions()
        val avatarClicks = mutableIntStateOf(0)
        var firstVisibleIndex = -1
        var firstVisibleOffset = -1

        compose.setContent {
            val listState = rememberLazyListState()
            firstVisibleIndex = listState.firstVisibleItemIndex
            firstVisibleOffset = listState.firstVisibleItemScrollOffset

            Box(
                Modifier
                    .size(300.dp, 200.dp)
                    .testTag("root")
                    .titleBarWindowDrag(
                        band = 28.dp,
                        dragRegions = regions,
                        screenScale = { 1f },
                        pointerScreenLocation = { Point(screenPointer) },
                        windowLocation = { Point(windowPos) },
                        moveWindow = { x, y -> windowPos = Point(x, y) },
                        onDoubleClick = {},
                    ),
            ) {
                CompositionLocalProvider(LocalWindowDragRegions provides regions) {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        item {
                            Column {
                                // Mirrors ProfileContentTemplate: 70 dp banner grab area above the avatar.
                                Box(Modifier.fillMaxWidth().height(70.dp).windowDragRegion(direct = true))
                                Box(
                                    Modifier
                                        .size(100.dp)
                                        .clickable { avatarClicks.intValue++ },
                                )
                            }
                        }
                        items(20) {
                            Box(Modifier.fillMaxWidth().height(50.dp))
                        }
                    }
                }
            }
        }

        // Drag vertically upward on the banner at y = 45 dp (inside LazyColumn, below 28 dp band).
        // Must move the window instead of scrolling the LazyColumn.
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(150f, 45f))
            press(MouseButton.Primary)
        }
        screenPointer = Point(150, 95)
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(150f, 5f))
        }
        compose.onNodeWithTag("root").performMouseInput {
            release(MouseButton.Primary)
        }

        compose.waitForIdle()
        assertEquals(Point(100, 50), windowPos)
        assertEquals(0, firstVisibleIndex)
        assertEquals(0, firstVisibleOffset)

        // Clicking the avatar below the 70 dp banner drag area still works normally.
        screenPointer = Point(150, 150)
        compose.onNodeWithTag("root").performMouseInput {
            moveTo(Offset(50f, 100f))
            press(MouseButton.Primary)
            release(MouseButton.Primary)
        }
        compose.waitForIdle()
        assertEquals(1, avatarClicks.intValue)
    }
}
