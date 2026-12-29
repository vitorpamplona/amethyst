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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * When a video's controls go away by themselves: three seconds after the last touch, and only
 * while it plays, no finger is down and no menu is open. Times are from the moment they show.
 */
class ControlsAutoHideTest {
    @get:Rule
    val compose = createComposeRule()

    private val autoHide = ControlsAutoHideState()
    private val visible = mutableStateOf(false)
    private val playing = mutableStateOf(true)
    private var casting by mutableStateOf(false)
    private var openMenus by mutableIntStateOf(0)
    private var menuButtonShown by mutableStateOf(true)
    private var playerShown by mutableStateOf(true)
    private var buttonClicks = 0
    private var now = 0L

    /** The player's box with a button in it, its controls hidden. The clock then only moves in [at]. */
    private fun player(
        controllerVisible: () -> MutableState<Boolean> = { visible },
        accessibility: AccessibilityManager? = null,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalControlsAutoHide provides autoHide, LocalAccessibilityManager provides accessibility) {
                AutoHideControls(autoHide, controllerVisible(), playing, casting)
                if (playerShown) {
                    Box(Modifier.size(200.dp).testTag("player").observeTouches(autoHide)) {
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .size(40.dp)
                                .testTag("button")
                                .clickable { buttonClicks++ },
                        )
                        if (menuButtonShown) repeat(openMenus) { HoldControls() }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun show() {
        compose.runOnUiThread { visible.value = true }
        now = 0
        // The flow needs a frame to see it; every time below allows a tenth of a second.
        at(16)
    }

    private fun at(millis: Long) {
        compose.mainClock.advanceTimeBy(millis - now)
        now = millis
    }

    private fun set(block: () -> Unit) = compose.runOnUiThread(block)

    private fun assertShown(
        millis: Long,
        controls: MutableState<Boolean> = visible,
    ) {
        at(millis)
        assertEquals(true, controls.value, "controls shown at $millis ms")
    }

    private fun assertHidden(
        millis: Long,
        controls: MutableState<Boolean> = visible,
    ) {
        at(millis)
        assertEquals(false, controls.value, "controls shown at $millis ms")
    }

    @Test
    fun controlsHideThreeSecondsAfterTheyShow() {
        player()
        show()
        assertShown(2_900)
        assertHidden(3_100)
    }

    @Test
    fun hiddenControlsNeverShowByThemselves() {
        player()
        assertHidden(10_000)
        set { playing.value = false }
        assertHidden(20_000)
    }

    @Test
    fun controlsStayWhileTheVideoIsNotPlayingAndCountFromWhenItPlays() {
        playing.value = false
        player()
        show()
        assertShown(10_000)
        set { playing.value = true }
        assertShown(12_900)
        assertHidden(13_100)
    }

    @Test
    fun controlsStayOverAPausedVideo() {
        playing.value = false
        player()
        show()
        assertShown(30_000)
    }

    @Test
    fun aPauseDuringTheCountdownKeepsThem() {
        player()
        show()
        at(2_000)
        set { playing.value = false }
        assertShown(30_000)
    }

    @Test
    fun controlsStayWhileTheVideoPlaysOnAnotherDevice() {
        casting = true
        player()
        show()
        assertShown(30_000)
        set { casting = false }
        assertShown(32_900)
        assertHidden(33_100)
    }

    @Test
    fun aMenuOutsideAnyPlayerHoldsNothing() {
        compose.setContent { HoldControls() }
        compose.waitForIdle()
        assertEquals(false, autoHide.isHeld)
    }

    @Test
    fun aTouchStartsTheCountdownOver() {
        player()
        show()
        at(2_000)
        compose.onNodeWithTag("player").performTouchInput { click(Offset(5f, 5f)) }
        assertShown(4_900)
        assertHidden(5_100)
    }

    @Test
    fun aTouchOnAButtonCountsAndStillReachesTheButton() {
        player()
        show()
        at(2_000)
        compose.onNodeWithTag("button").performTouchInput { click() }
        assertShown(4_900)
        assertEquals(1, buttonClicks)
        assertHidden(5_100)
    }

    @Test
    fun aFingerDownKeepsThemUntilItLifts() {
        player()
        show()
        at(1_000)
        compose.onNodeWithTag("player").performTouchInput { down(Offset(5f, 5f)) }
        assertShown(9_000)
        compose.onNodeWithTag("player").performTouchInput { up() }
        assertShown(11_900)
        assertHidden(12_100)
    }

    @Test
    fun oneOfTwoFingersLiftingKeepsThem() {
        player()
        show()
        at(1_000)
        compose.onNodeWithTag("player").performTouchInput {
            down(0, Offset(5f, 5f))
            down(1, Offset(50f, 5f))
        }
        at(2_000)
        compose.onNodeWithTag("player").performTouchInput { up(0) }
        assertShown(9_000)
        compose.onNodeWithTag("player").performTouchInput { up(1) }
        assertHidden(12_100)
    }

    @Test
    fun aPlayerThatLeavesUnderAFingerForgetsTheFinger() {
        player()
        show()
        compose.onNodeWithTag("player").performTouchInput { down(Offset(5f, 5f)) }
        at(100)
        assertEquals(true, autoHide.isHeld)
        set { playerShown = false }
        at(200)
        assertEquals(false, autoHide.isHeld)
    }

    @Test
    fun anOpenMenuKeepsThemUntilItCloses() {
        player()
        show()
        at(1_000)
        set { openMenus = 1 }
        assertShown(9_000)
        set { openMenus = 0 }
        assertShown(11_900)
        assertHidden(12_100)
    }

    @Test
    fun closingOneOfTwoMenusKeepsThem() {
        player()
        show()
        at(1_000)
        set { openMenus = 2 }
        at(2_000)
        set { openMenus = 1 }
        assertShown(9_000)
        set { openMenus = 0 }
        assertHidden(12_100)
    }

    @Test
    fun aMenuThatLeavesWhileOpenLetsThemGo() {
        player()
        show()
        at(1_000)
        set { openMenus = 1 }
        assertShown(9_000)
        set { menuButtonShown = false }
        assertShown(11_900)
        assertHidden(12_100)
    }

    @Test
    fun anOldCountdownDoesNotHideControlsShownAgain() {
        player()
        show()
        at(1_000)
        set { visible.value = false }
        assertHidden(2_500)
        set { visible.value = true }
        assertShown(5_400)
        assertHidden(5_600)
    }

    @Test
    fun aNewStateObjectIsTheOneHidden() {
        val replacement = mutableStateOf(true)
        var controls by mutableStateOf<MutableState<Boolean>>(visible)
        player(controllerVisible = { controls })
        show()
        at(1_000)
        set { controls = replacement }
        assertShown(2_900, replacement)
        assertHidden(3_100, replacement)
        assertEquals(true, visible.value, "the replaced state is left alone")
    }

    @Test
    fun theAccessibilityTimeoutIsRespected() {
        player(
            accessibility =
                object : AccessibilityManager {
                    override fun calculateRecommendedTimeoutMillis(
                        originalTimeoutMillis: Long,
                        containsIcons: Boolean,
                        containsText: Boolean,
                        containsControls: Boolean,
                    ) = 10_000L
                },
        )
        show()
        assertShown(9_900)
        assertHidden(10_100)
    }
}
