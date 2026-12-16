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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.wallet

import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import org.junit.Rule
import kotlin.test.Test

/** A copy says so right away and goes back to its label once the moment has passed. */
class CopyFeedbackUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun copyShowsCopiedThenReverts() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val feedback = rememberCopyFeedback()
            Text(
                text = if (feedback.copied) "copied" else "copy",
                modifier = Modifier.clickable { feedback.copy("bc1p") },
            )
        }
        compose.onNodeWithText("copy").performClick()
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("copied").assertExists()
        compose.mainClock.advanceTimeBy(COPIED_FEEDBACK_MS + 100)
        compose.onNodeWithText("copy").assertExists()
    }

    @Test
    fun receiveSheetSaysCopiedOnItsButton() {
        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                OnchainReceiveDialog(address = ADDRESS, onDismiss = {})
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Copy payment link").performClick()
        compose.waitUntil(2_000) { compose.onAllNodesWithText("Copied").fetchSemanticsNodes().isNotEmpty() }
    }

    private companion object {
        const val ADDRESS = "bc1p5cyxnuxmeuwuvkwfem96lqzszd02n6xdcjrs20cac6yqjjwudpxqkedrcr"
    }
}
