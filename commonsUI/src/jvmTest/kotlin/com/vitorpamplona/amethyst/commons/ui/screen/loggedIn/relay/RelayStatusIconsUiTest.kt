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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relay

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import org.junit.Rule
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/**
 * The relay page's star (favorite) and shield (trusted) are toggles that say what a tap does,
 * and each tap flips only its own state. With RELAY_STATUS_ICONS_PNG set, the four states are
 * also drawn to that file, for a design review.
 */
class RelayStatusIconsUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun eachIconTogglesItsOwnState() {
        compose.setContent {
            var favorite by remember { mutableStateOf(false) }
            var trusted by remember { mutableStateOf(false) }
            AmethystPreviewTheme(dark = false) {
                RelayStatusIcons(favorite, trusted, { favorite = it }, { trusted = it })
            }
        }

        // A screen reader hears the list's name and the toggle's own state, never the action.
        compose.onNodeWithContentDescription("Favorites").assertIsOff().performClick()
        compose.onNodeWithContentDescription("Favorites").assertIsOn()
        compose.onNodeWithContentDescription("Trusted").assertIsOff().performClick()
        compose.onNodeWithContentDescription("Trusted").assertIsOn().performClick()
        compose.onNodeWithContentDescription("Trusted").assertIsOff()
        compose.onNodeWithContentDescription("Favorites").assertIsOn()
    }

    @Test
    fun drawsTheFourStates() {
        val out = System.getenv("RELAY_STATUS_ICONS_PNG") ?: return
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                Surface {
                    Column {
                        listOf(false to false, true to false, false to true, true to true).forEach { (favorite, trusted) ->
                            Text("favorite=$favorite trusted=$trusted", style = MaterialTheme.typography.labelSmall)
                            RelayStatusIcons(favorite, trusted, {}, {})
                        }
                    }
                }
            }
        }
        ImageIO.write(compose.onRoot().captureToImage().toAwtImage(), "png", File(out))
    }
}
