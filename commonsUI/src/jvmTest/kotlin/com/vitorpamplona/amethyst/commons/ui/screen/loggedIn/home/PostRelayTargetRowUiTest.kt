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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.PostRelayTarget
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import org.junit.Rule
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The composer row of a post started from a relay's feed names the relay, and its "Add your
 * relays" switch starts on (the outbox gets it too); turning it off makes the post go to that
 * relay only. With POST_RELAY_TARGET_PNG set, both states are drawn to that file.
 */
class PostRelayTargetRowUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val relay = NormalizedRelayUrl("wss://nostr.wine/")

    private var target by mutableStateOf(PostRelayTarget(NormalizedRelayUrl("wss://nostr.wine/")))

    @Test
    fun turningOffAddYourRelaysMakesThePostExclusive() {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                PostRelayTargetRow(target, onExclusiveChange = { target = target.copy(exclusive = it) })
            }
        }

        compose.onNodeWithText("Posting to nostr.wine").assertExists()
        compose.onNodeWithText("Your outbox relays get it too").assertExists()
        compose.onNodeWithText("Add your relays").assertExists()
        val row = compose.onNode(isToggleable())
        row.assertIsOn().performClick()
        row.assertIsOff()
        assertTrue(target.exclusive)
        compose.onNodeWithText("Only people reading this relay will see it").assertExists()
        row.performClick()
        row.assertIsOn()
        assertFalse(target.exclusive)
    }

    @Test
    fun drawsBothStates() {
        val out = System.getenv("POST_RELAY_TARGET_PNG") ?: return
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                Surface {
                    Column(Modifier.width(420.dp)) {
                        PostRelayTargetRow(PostRelayTarget(relay), onExclusiveChange = {})
                        PostRelayTargetRow(PostRelayTarget(relay, exclusive = true), onExclusiveChange = {})
                    }
                }
            }
        }
        ImageIO.write(compose.onRoot().captureToImage().toAwtImage(), "png", File(out))
    }
}
