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
package com.vitorpamplona.amethyst.commons.ui.note.types

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.vitorpamplona.amethyst.commons.model.nip88Polls.TallyResults
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.quartz.nip88Polls.poll.tags.PollType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Rule
import org.junit.rules.ExternalResource
import kotlin.test.Test

/**
 * A poll card already on screen when its poll closes stops offering to vote: nothing else
 * recomposes it at the deadline, so the card must notice on its own (round-5 Marmot bug 1).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PollCardClosesOnScreenUiTest {
    /** Around the Compose rule: the results collect with the lifecycle, which reads Main. */
    @get:Rule(order = 0)
    val mainDispatcher =
        object : ExternalResource() {
            override fun before() = Dispatchers.setMain(Dispatchers.Unconfined)

            override fun after() = Dispatchers.resetMain()
        }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val start = 1_800_000_000L

    /** The card's clock follows the test's virtual clock, so the deadline arrives when the test says. */
    private fun card(endsAt: Long?) =
        PollCard(
            options =
                listOf("alpha", "beta").map {
                    PollItemCard(it, it, flowOf(TallyResults()), { TallyResults() })
                },
            type = PollType.SINGLE_CHOICE,
            endsAt = endsAt,
            haveIVotedFlow = flowOf(true),
            haveIVoted = { true },
            nowSeconds = { start + compose.mainClock.currentTime / 1000 },
        )

    private fun show(card: PollCard) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                Column {
                    RenderPollCard(
                        card = card,
                        onRespond = {},
                        onWithdraw = {},
                        resultContent = {},
                        labelContent = { _, label -> Text(label) },
                    )
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
    }

    @Test
    fun changeVoteDisappearsAtTheDeadline() {
        show(card(endsAt = start + 5))
        compose.onAllNodesWithText("Change vote").assertCountEquals(1)

        compose.mainClock.advanceTimeBy(3_000)
        compose.onAllNodesWithText("Change vote").assertCountEquals(1)

        compose.mainClock.advanceTimeBy(4_000)
        compose.onAllNodesWithText("Change vote").assertCountEquals(0)
    }

    @Test
    fun aVoteHalfChangedFallsBackToResultsAtTheDeadline() {
        show(card(endsAt = start + 5))
        compose.onNodeWithText("Change vote").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onAllNodesWithText("Withdraw vote").assertCountEquals(1)

        compose.mainClock.advanceTimeBy(7_000)
        compose.onAllNodesWithText("Withdraw vote").assertCountEquals(0)
        compose.onAllNodesWithText("Change vote").assertCountEquals(0)
    }

    @Test
    fun aPollWithoutADeadlineStaysOpen() {
        show(card(endsAt = null))
        compose.mainClock.advanceTimeBy(60_000)
        compose.onAllNodesWithText("Change vote").assertCountEquals(1)
    }
}
