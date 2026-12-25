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
package com.vitorpamplona.amethyst.commons.ui.note

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.vitorpamplona.amethyst.commons.model.cache.RepeatedPost
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.SpamFlaggedFeed
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

/** A flagged user's profile says why they are hidden, shows the repeated post once, and unblocks. */
class SpamFlaggedFeedUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun showsTheRepeatedPostAndUnblocks() {
        val sample = TextNoteEvent("1".repeat(64), "a".repeat(64), 1L, emptyArray(), "good morning, again", "")
        var unblocked = 0

        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                SpamFlaggedFeed(
                    posts = listOf(RepeatedPost(sample, listOf(5L, 4L, 3L, 2L, 1L))),
                    onUnblock = { unblocked++ },
                ) { Text(it.sample.content) }
            }
        }

        compose.onNodeWithText("Flagged as spam").assertExists()
        compose.onNodeWithText("Seen 5 times").assertExists()
        compose.onNodeWithText("good morning, again").assertExists()
        compose.onNodeWithText("Unblock User").performClick()
        compose.runOnIdle { assertEquals(1, unblocked) }
    }
}
