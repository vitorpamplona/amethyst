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
package com.vitorpamplona.amethyst.commons.ui.playback.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.mockk.every
import io.mockk.mockk
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

class RememberIsPlayingTest {
    @get:Rule
    val compose = createComposeRule()

    private class Fake(
        var playing: Boolean,
    ) {
        val listeners = mutableListOf<AmethystPlayer.Listener>()
        val player =
            mockk<AmethystPlayer> {
                every { isPlaying } answers { playing }
                every { addListener(any()) } answers { listeners += firstArg<AmethystPlayer.Listener>() }
                every { removeListener(any()) } answers { listeners -= firstArg<AmethystPlayer.Listener>() }
            }

        fun turn(on: Boolean) {
            playing = on
            listeners.forEach { it.onIsPlayingChanged(on) }
        }
    }

    @Test
    fun followsThePlayerAndMovesToANewOne() {
        val first = Fake(playing = false)
        val second = Fake(playing = true)
        var player by mutableStateOf(first.player)
        var seen: Boolean? = null
        compose.setContent { seen = rememberIsPlaying(player).value }
        compose.waitForIdle()
        assertEquals(false, seen)

        compose.runOnUiThread { first.turn(true) }
        compose.waitForIdle()
        assertEquals(true, seen)

        compose.runOnUiThread { first.turn(false) }
        compose.waitForIdle()
        assertEquals(false, seen)

        compose.runOnUiThread { player = second.player }
        compose.waitForIdle()
        assertEquals(true, seen)
        assertEquals(0, first.listeners.size, "the old player is let go")
        assertEquals(1, second.listeners.size)
    }
}
