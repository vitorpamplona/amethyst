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

import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.vitorpamplona.amethyst.commons.model.nip88Polls.TallyResults
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.quartz.nip88Polls.poll.tags.PollType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/** A poll may list thousands of options, and each one drawn collects its own tally: a card draws the first few. */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class PollOptionsUiTest {
    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun card(
        options: Int,
        type: PollType,
        isMyPoll: Boolean,
    ) = PollCard(
        options =
            (1..options).map { i ->
                PollItemCard(
                    code = "$i",
                    label = "Option $i",
                    results = flowOf(TallyResults()),
                    currentResults = { TallyResults() },
                )
            },
        type = type,
        endsAt = null,
        isMyPoll = isMyPoll,
        haveIVotedFlow = flowOf(false),
        haveIVoted = { false },
    )

    private fun checkShowsTheFirstOptions(
        type: PollType,
        isMyPoll: Boolean,
    ) = runComposeUiTest {
        setContent {
            AmethystPreviewTheme(dark = false) {
                RenderPollCard(card(500, type, isMyPoll), onRespond = {}, resultContent = {}) { _, label -> Text(label) }
            }
        }
        onNodeWithText("Option 1").assertExists()
        onNodeWithText("Option 10").assertExists()
        onAllNodesWithText("Option 11").assertCountEquals(0)
        onAllNodesWithText("Option 500").assertCountEquals(0)

        onNodeWithText("Show all 500 options").performClick()
        onNodeWithText("Option 500").assertExists()
    }

    @Test
    fun singleChoiceOptions() = checkShowsTheFirstOptions(PollType.SINGLE_CHOICE, isMyPoll = false)

    @Test
    fun multiChoiceOptions() = checkShowsTheFirstOptions(PollType.MULTI_CHOICE, isMyPoll = false)

    @Test
    fun results() = checkShowsTheFirstOptions(PollType.SINGLE_CHOICE, isMyPoll = true)

    @Test
    fun aShortPollShowsEveryOption() =
        runComposeUiTest {
            setContent {
                AmethystPreviewTheme(dark = false) {
                    RenderPollCard(card(10, PollType.SINGLE_CHOICE, false), onRespond = {}, resultContent = {}) { _, label -> Text(label) }
                }
            }
            onNodeWithText("Option 10").assertExists()
            onAllNodesWithText("Show all", substring = true).assertCountEquals(0)
        }
}
