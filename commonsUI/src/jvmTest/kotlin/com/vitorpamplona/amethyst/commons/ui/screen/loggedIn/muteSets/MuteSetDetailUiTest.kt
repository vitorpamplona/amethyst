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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.muteSets

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordRules
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetDetail
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the mute set detail screen draws in each state, and which taps reach its callbacks. */
class MuteSetDetailUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val words = listOf("nostr-rewards.example", "claim-airdrop.example", "wallet-verify.example")

    private fun detail(
        words: List<String> = this.words,
        isSubscribed: Boolean = false,
        isOverLimit: Boolean = false,
    ) = MuteSetDetail(
        set =
            OwnedMuteSet(
                address = MuteSetEvent.createAddress("7fa56f5d6962ab1e3cd424e758c3002b8665f7b0d8dcee9fe9e288d7751ac194", "phishing"),
                title = "Phishing domains",
                description = "Domains used in wallet-drainer posts.",
                words = words,
                createdAt = TimeUtils.now(),
            ),
        isSubscribed = isSubscribed,
        isOverLimit = isOverLimit,
    )

    private val switched = mutableListOf<Boolean>()
    private val shareActions = mutableListOf<String>()
    private var readOnlyNotices = 0

    private fun show(
        detail: MuteSetDetail?,
        canSign: Boolean = true,
    ) {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                MuteSetDetailView(
                    detail = detail,
                    curatorName = { "hwl curator" },
                    curatorPicture = {},
                    isSwitching = false,
                    canSign = canSign,
                    onReadOnly = { readOnlyNotices++ },
                    onSubscribedChange = { switched += it },
                    share = MuteSetShareActions({ shareActions += "share" }, { shareActions += "copy" }, { shareActions += "note" }),
                    nav = EmptyNav(),
                )
            }
        }
        compose.waitForIdle()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun notSubscribedShowsSubscribeTheSentenceAndTheWords() {
        show(detail())
        assertTrue(shown("Phishing domains"))
        assertTrue(shown("by hwl curator · updated"))
        assertTrue(shown("Domains used in wallet-drainer posts."))
        assertTrue(shown("Posts containing any of these words will be hidden. hwl curator can change the list at any time, and you'll get each change automatically."))
        assertTrue(shown("3 words"))
        words.forEach { assertTrue(shown(it), it) }
        assertFalse(shown("Subscribed"))
        assertFalse(shown("too long"))

        compose.onNodeWithText("Subscribe").performClick()
        assertEquals(listOf(true), switched)
    }

    @Test
    fun subscribedAndAppliedSaysHowManyWordsItHides() {
        show(detail(isSubscribed = true))
        assertTrue(shown("Subscribed · hiding 3 words"))
        assertFalse(shown("word limit reached"))

        compose.onNodeWithText("Unsubscribe").performClick()
        assertEquals(listOf(false), switched)
    }

    @Test
    fun subscribedOverTheLimitSaysItIsNotApplied() {
        show(detail(isSubscribed = true, isOverLimit = true))
        assertTrue(shown("Subscribed, but not applied: word limit reached"))
        assertFalse(shown("hiding"))
        assertTrue(shown("Unsubscribe"))
    }

    @Test
    fun aSetLongerThanTheCapSaysHowManyApply() {
        val max = MuteSetWordRules.MAX_WORDS_PER_SET
        show(detail(words = List(max + 1) { "hwl-long-$it.example" }, isSubscribed = true))
        assertTrue(shown("This list is too long to apply in full: only its first ${formatGrouped(max.toLong())} words apply."))
        assertTrue(shown("Subscribed · hiding $max words"))
        assertTrue(shown("${max + 1} words"), "the header counts every word the screen lists")
    }

    @Test
    fun aSetThatHasNotLoadedShowsNoSubscribeAndNoShare() {
        show(null)
        assertTrue(shown("This list was not found."))
        assertFalse(shown("Subscribe"))
        assertTrue(compose.onAllNodesWithContentDescription("Share").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithContentDescription("More Options").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aReadOnlyAccountsSubscribeDoesNotReachTheAccount() {
        show(detail(), canSign = false)
        compose.onNodeWithText("Subscribe").performClick()
        assertEquals(emptyList(), switched)
        assertEquals(1, readOnlyNotices)
    }

    @Test
    fun aRepeatedWordIsListedAndCountedOnce() {
        show(detail(words = listOf("claim-airdrop.example", "claim-airdrop.example", "wallet-verify.example"), isSubscribed = true))
        assertTrue(shown("2 words"))
        assertTrue(shown("Subscribed · hiding 2 words"))
        assertEquals(1, compose.onAllNodesWithText("claim-airdrop.example").fetchSemanticsNodes().size)
    }

    @Test
    fun theShareActionsAreInTheTopBarAndTheMenu() {
        show(detail())
        compose.onNodeWithContentDescription("Share").performClick()
        compose.onNodeWithContentDescription("More Options").performClick()
        compose.onNodeWithText("Copy link").performClick()
        compose.onNodeWithContentDescription("More Options").performClick()
        compose.onNodeWithText("Share in a note").performClick()
        compose.waitForIdle()
        assertEquals(listOf("share", "copy", "note"), shareActions)
    }
}
