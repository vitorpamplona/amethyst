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
package com.vitorpamplona.amethyst.commons.ui.playback

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.vitorpamplona.amethyst.commons.ui.theme.StreamingHeaderModifier
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A live stream's player stays inside its header. A portrait live stream used to take the full
 * width and ignore the stream header's height cap, so it ran under the top bar (hiding the player's
 * buttons) and behind the chat.
 */
class LivePlayerSizeUiTest {
    @get:Rule
    val compose = createComposeRule()

    private fun bounds(tag: String): DpRect = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    /** The live stream screen: the player in its header, the chat taking what is left. */
    private fun stream(
        ratio: Float,
        width: Int,
        height: Int,
    ): Pair<DpRect, DpRect> {
        compose.setContent {
            Column(Modifier.requiredSize(width.dp, height.dp).testTag("screen")) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = StreamingHeaderModifier.testTag("header"),
                ) {
                    val sizing = Modifier.livePlayerSize(ratio)
                    // Nested as the player is: VideoView sizes itself again inside ZoomableVideoContent's box.
                    Box(sizing.testTag("video"), contentAlignment = Alignment.Center) {
                        Box(sizing.testTag("player"))
                    }
                }
                Box(Modifier.fillMaxWidth().weight(1f).testTag("chat"))
            }
        }
        val screen = bounds("screen")
        val header = bounds("header")
        val video = bounds("video")
        val chat = bounds("chat")

        assertTrue(video.top >= header.top - 1.dp, "video starts at ${video.top}, above its header at ${header.top}")
        assertTrue(video.bottom <= chat.top + 1.dp, "video ends at ${video.bottom}, over the chat at ${chat.top}")
        assertEquals(maxOf(video.height * ratio, MIN_LIVE_PLAYER_WIDTH).value, video.width.value, 2f)
        assertEquals(video, bounds("player"), "the player fills the box made for it")
        assertEquals((screen.left + screen.right).value, (video.left + video.right).value, 2f, "centred")
        return video to chat
    }

    @Test
    fun portraitStreamStaysInItsHeader() {
        val (video, chat) = stream(9f / 16f, 400, 700)
        // Half the room: more than the 300 dp a landscape window gets, as much as the chat keeps.
        assertEquals(350f, video.height.value, 1f)
        assertEquals(350f, chat.height.value, 1f)
    }

    @Test
    fun squareStreamStaysInItsHeader() {
        stream(1f, 400, 700)
    }

    @Test
    fun landscapeStreamStillFillsTheWidthOfAPhone() {
        val (video, _) = stream(16f / 9f, 400, 700)
        assertEquals(400f, video.width.value, 1f)
    }

    @Test
    fun landscapeStreamStaysInItsHeaderOnAWideWindow() {
        stream(16f / 9f, 1000, 700)
    }

    @Test
    fun portraitStreamLeavesRoomForTheChatWithTheKeyboardUp() {
        val (video, _) = stream(9f / 16f, 400, 420)
        assertEquals(300f, video.height.value, 1f)
    }

    @Test
    fun portraitStreamInAFeedFillsTheWidth() {
        compose.setContent {
            Column(Modifier.requiredSize(400.dp, 600.dp).verticalScroll(rememberScrollState())) {
                Box(Modifier.livePlayerSize(0.5f).testTag("video"))
            }
        }
        val video = bounds("video")
        assertEquals(400f, video.width.value, 1f)
        assertEquals(800f, video.height.value, 1f)
    }

    /** A radio stream: its tracks turn out to be audio only, so the player draws its square in the 16:9 box. */
    @Test
    fun audioOnlyStreamStaysInItsHeader() {
        compose.setContent {
            Column(Modifier.requiredSize(400.dp, 700.dp)) {
                Row(StreamingHeaderModifier.testTag("header"), Arrangement.Center, Alignment.CenterVertically) {
                    Box(Modifier.livePlayerSize(16f / 9f), contentAlignment = Alignment.Center) {
                        Box(Modifier.audioSquare().testTag("player"))
                    }
                }
            }
        }
        val header = bounds("header")
        val player = bounds("player")
        assertTrue(player.top >= header.top - 1.dp, "player starts at ${player.top}, above its header at ${header.top}")
        assertTrue(player.bottom <= header.bottom + 1.dp, "player ends at ${player.bottom}, below its header at ${header.bottom}")
    }
}
