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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.ui.theme.Size40dp
import org.junit.Rule
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CollapsedNoteRowLayoutUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun replyCountSitsSingleLineOnAuthorHeaderAndPreviewUsesFullWidth() {
        var expanded = 0
        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                Box(modifier = Modifier.width(420.dp)) {
                    CollapsedNoteRowLayout(
                        hiddenReplyCount = 3,
                        onExpand = { expanded++ },
                        avatar = { Box(modifier = Modifier.size(Size40dp)) },
                        author = {
                            Text(
                                text = "alphakamp",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("author"),
                            )
                        },
                        preview = {
                            Text(
                                text = "That's a dumb argument, just because 'he' didn't use their encryption doesn't mean they weren't part of its creation",
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.testTag("preview"),
                            )
                        },
                    )
                }
            }
        }

        val authorBounds = compose.onNodeWithTag("author", useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()
        val countBounds = compose.onNodeWithText("+3 replies", useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()
        val previewBounds = compose.onNodeWithTag("preview", useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()

        // Single-line count aligned vertically with the author header row.
        val authorCenterY = (authorBounds.top.value + authorBounds.bottom.value) / 2f
        val countCenterY = (countBounds.top.value + countBounds.bottom.value) / 2f
        assertTrue(
            abs(authorCenterY - countCenterY) <= 4f,
            "Expected reply count ($countCenterY) to align with author row ($authorCenterY)",
        )
        assertTrue(
            countBounds.height < 24.dp,
            "Expected single-line reply count height, got ${countBounds.height}",
        )

        // Preview spans underneath the count rather than being squeezed beside it.
        assertTrue(
            previewBounds.right > countBounds.left,
            "Expected preview right (${previewBounds.right}) to extend past count left (${countBounds.left})",
        )

        compose.onNodeWithText("+3 replies").performClick()
        assertEquals(1, expanded)
    }

    @Test
    fun singularReplyCountRendersOnOneLine() {
        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                Box(modifier = Modifier.width(360.dp)) {
                    CollapsedNoteRowLayout(
                        hiddenReplyCount = 1,
                        onExpand = {},
                        avatar = { Box(modifier = Modifier.size(Size40dp)) },
                        author = {
                            Text(
                                text = "averylongauthornamethatshouldellipsizecleanly",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        preview = { Text("Short reply") },
                    )
                }
            }
        }

        val countBounds = compose.onNodeWithText("+1 reply", useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(
            countBounds.height < 24.dp,
            "Expected single-line singular reply count height, got ${countBounds.height}",
        )
    }
}
