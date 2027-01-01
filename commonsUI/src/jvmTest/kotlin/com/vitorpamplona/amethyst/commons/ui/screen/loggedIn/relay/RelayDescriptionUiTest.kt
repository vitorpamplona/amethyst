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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import org.junit.Rule
import kotlin.test.Test

/**
 * A relay's description shows four lines; one that runs longer offers "Show More", which opens
 * the rest and turns into "Show Less". A short one offers nothing.
 */
class RelayDescriptionUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val relay = NormalizedRelayUrl("wss://relay.example/")

    @Test
    fun longDescriptionExpandsAndCollapses() {
        val rules = (1..30).joinToString(" ") { "Rule $it: pay the admission fee before you post." }
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                Box(Modifier.width(300.dp)) { RelayDescription(relay, rules) }
            }
        }

        compose.onNodeWithText("Show More").assertExists().performClick()
        compose.onNodeWithText("Show Less").assertExists().performClick()
        compose.onNodeWithText("Show More").assertExists()
    }

    @Test
    fun shortDescriptionOffersNothing() {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                Box(Modifier.width(300.dp)) { RelayDescription(relay, "A small relay.") }
            }
        }

        compose.onNodeWithText("A small relay.").assertExists()
        compose.onNodeWithText("Show More").assertDoesNotExist()
    }
}
