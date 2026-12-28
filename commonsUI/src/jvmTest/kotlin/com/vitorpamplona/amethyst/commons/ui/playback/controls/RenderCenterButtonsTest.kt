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

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.vitorpamplona.amethyst.commons.ui.playback.composable.MediaControllerState
import com.vitorpamplona.amethyst.commons.ui.playback.player.AmethystPlayer
import com.vitorpamplona.amethyst.commons.ui.playback.player.PlaybackState
import org.junit.Rule
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The transport hides audio's controls once, three seconds after it starts, and leaves a video's
 * alone: those belong to [AutoHideControls], which waits for open menus and touches.
 */
class RenderCenterButtonsTest {
    @get:Rule
    val compose = createComposeRule()

    private val visible = mutableStateOf(true)

    /** A player that is set to play, as far as the transport asks. */
    private val playingPlayer =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(AmethystPlayer::class.java)) { _, method, _ ->
            when (method.name) {
                "getPlayWhenReady" -> true
                "getPlaybackState" -> PlaybackState.READY
                "isPlaybackSuppressed" -> false
                "getMediaId" -> "https://example.com/media"
                "addListener", "removeListener" -> Unit
                else -> error("the transport is not expected to ask for ${method.name}")
            }
        } as AmethystPlayer

    private fun playing(isAudio: Boolean) {
        val controllerState = MediaControllerState(controller = playingPlayer)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            RenderCenterButtons(
                controllerState = controllerState,
                controllerVisible = visible,
                videoUri = "https://example.com/media",
                modifier = Modifier,
                isAudio = isAudio,
            )
        }
    }

    @Test
    fun audioHidesOnceThreeSecondsAfterItStarts() {
        playing(isAudio = true)
        compose.mainClock.advanceTimeBy(2_900)
        assertEquals(true, visible.value)
        compose.mainClock.advanceTimeBy(300)
        assertEquals(false, visible.value)

        compose.runOnUiThread { visible.value = true }
        compose.mainClock.advanceTimeBy(30_000)
        assertEquals(true, visible.value, "a tap brings audio's controls back for good")
    }

    @Test
    fun videoIsNotHiddenHere() {
        playing(isAudio = false)
        compose.mainClock.advanceTimeBy(30_000)
        assertEquals(true, visible.value)
    }
}
