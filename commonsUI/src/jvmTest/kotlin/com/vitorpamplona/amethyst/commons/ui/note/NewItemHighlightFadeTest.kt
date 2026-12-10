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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.ui.theme.newItemBackgroundColor
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import io.mockk.every
import io.mockk.mockk
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * An unseen post's highlight holds for five seconds, then fades back into the feed: through
 * colors between the highlight and the page (never darker, as a fade toward Transparent would
 * be), ending on the card's resting Transparent, without recomposing the card on the way.
 */
class NewItemHighlightFadeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun highlightFadesOutWithoutRecomposingTheCard() {
        val accountViewModel = mockk<AccountViewModel>(relaxed = true)
        every { accountViewModel.loadAndMarkAsRead(any(), any(), any()) } returns true

        lateinit var bg: MutableState<Color>
        var highlight = Color.Unspecified
        var page = Color.Unspecified
        var cardCompositions = 0
        var draws = 0

        compose.mainClock.autoAdvance = false
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                page = MaterialTheme.colorScheme.background
                highlight = MaterialTheme.colorScheme.newItemBackgroundColor.compositeOver(page)
                bg = calculateBackgroundColor(createdAt = 1L, routeForLastRead = "test-feed", accountViewModel = accountViewModel)
                Box(
                    Modifier.size(40.dp).drawBehind {
                        draws++
                        drawRect(bg.value)
                    },
                ) {
                    SideEffect { cardCompositions++ }
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(highlight, bg.value, "a new post starts highlighted")

        compose.mainClock.advanceTimeBy(4_900)
        assertEquals(highlight, bg.value, "and holds for five seconds")
        val compositionsBeforeFade = cardCompositions
        val drawsBeforeFade = draws

        compose.mainClock.advanceTimeBy(400)
        val midway = bg.value
        assertNotEquals(highlight, midway, "the fade has started")
        assertNotEquals(page, midway, "and has not finished")
        assertTrue(midway.luminance() >= highlight.luminance() - 0.001f, "the fade never dims the card: $midway")

        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(Color.Transparent, bg.value, "it ends on the card's resting color")

        assertEquals(compositionsBeforeFade, cardCompositions, "the fade recomposed the card")
        assertTrue(draws > drawsBeforeFade + 5, "the fade redraws frame by frame (${draws - drawsBeforeFade} draws)")
    }
}
