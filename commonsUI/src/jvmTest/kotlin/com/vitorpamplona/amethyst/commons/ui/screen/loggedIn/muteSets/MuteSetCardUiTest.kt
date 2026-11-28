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
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordRules
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetDetail
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.note.types.lists.MuteSetCard
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The mute set card, from plain data, and the word count every screen shows for a set that repeats
 * a word: the hub, the editor, the card and the detail screen.
 */
class MuteSetCardUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val words = listOf("nostr-rewards.example", "claim-airdrop.example", "wallet-verify.example")

    private val set =
        OwnedMuteSet(
            address = MuteSetEvent.createAddress("7fa56f5d6962ab1e3cd424e758c3002b8665f7b0d8dcee9fe9e288d7751ac194", "phishing"),
            title = "Phishing domains",
            description = "Domains used in wallet-drainer posts.",
            words = words,
            createdAt = TimeUtils.now(),
        )

    /** Another client wrote one word twice: two distinct words. */
    private val repeated = set.copy(words = listOf("claim-airdrop.example", "claim-airdrop.example", "wallet-verify.example"))

    private val switched = mutableListOf<Boolean>()
    private var readOnlyNotices = 0

    private fun showCard(
        set: OwnedMuteSet? = this.set,
        isSubscribed: Boolean? = false,
        canSign: Boolean = true,
    ) {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                MuteSetCard(
                    set = set,
                    curatorName = { "hwl curator" },
                    curatorPicture = {},
                    isSubscribed = isSubscribed,
                    isSwitching = false,
                    canSign = canSign,
                    onReadOnly = { readOnlyNotices++ },
                    onSubscribedChange = { switched += it },
                )
            }
        }
        compose.waitForIdle()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun assertNoWordShown() = words.forEach { assertFalse(shown(it), "the card shows no word: $it") }

    @Test
    fun theCardShowsTheListButNoWordNotSubscribed() {
        showCard()
        assertTrue(shown("Hidden words list"))
        assertTrue(shown("Phishing domains"))
        assertTrue(shown("by hwl curator"))
        assertTrue(shown("Domains used in wallet-drainer posts."))
        assertTrue(shown("3 words · updated"))
        assertNoWordShown()

        compose.onNodeWithText("Subscribe").performClick()
        assertEquals(listOf(true), switched)
    }

    @Test
    fun theCardShowsNoWordSubscribed() {
        showCard(isSubscribed = true)
        assertNoWordShown()
        compose.onNodeWithText("Unsubscribe").performClick()
        assertEquals(listOf(false), switched)
    }

    @Test
    fun theCardOfTheAccountsOwnListHasNoButtonAndNoWord() {
        showCard(isSubscribed = null)
        assertNoWordShown()
        assertTrue(shown("Phishing domains"))
        assertFalse(shown("Subscribe"))
    }

    @Test
    fun aCardThatHasNotLoadedSaysSoWithNoButtonAndNoWord() {
        showCard(set = null, isSubscribed = null)
        assertTrue(shown("Hidden words list"))
        assertTrue(shown("This list was not found."))
        assertFalse(shown("Subscribe"))
        assertNoWordShown()
    }

    @Test
    fun aReadOnlyAccountsSubscribeDoesNotReachTheAccount() {
        showCard(canSign = false)
        compose.onNodeWithText("Subscribe").performClick()
        assertEquals(emptyList(), switched)
        assertEquals(1, readOnlyNotices)
    }

    @Test
    fun theCardCountsARepeatedWordOnce() {
        showCard(set = repeated)
        assertTrue(shown("2 words · updated"))
    }

    @Test
    fun theHubCountsARepeatedWordOnce() {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                MuteSetsList(owned = persistentListOf(repeated), subscribed = persistentListOf(), onOpenOwned = {}) {}
            }
        }
        compose.waitForIdle()
        assertTrue(shown("2 words · updated"))
    }

    @Test
    fun theEditorCountsARepeatedWordOnce() {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                MuteSetEditor(
                    set = repeated,
                    isSubscribed = false,
                    isSwitching = false,
                    wordToAdd = "",
                    onWordToAddChange = {},
                    refusal = null,
                    canAdd = false,
                    canSign = true,
                    onReadOnly = {},
                    onAdd = {},
                    onRemove = {},
                    onSubscribedChange = {},
                    onRename = {},
                    onDelete = {},
                    share = null,
                    nav = EmptyNav(),
                )
            }
        }
        compose.waitForIdle()
        assertTrue(shown("2 words"))
    }

    @Test
    fun theDetailScreenCountsARepeatedWordOnce() {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                MuteSetDetailView(
                    detail = MuteSetDetail(repeated, isSubscribed = true, wordsThatApply = MuteSetWordRules.wordsThatApply(repeated.words).size, isOverLimit = false),
                    curatorName = { "hwl curator" },
                    curatorPicture = {},
                    isSwitching = false,
                    canSign = true,
                    onReadOnly = {},
                    onSubscribedChange = {},
                    share = null,
                    nav = EmptyNav(),
                )
            }
        }
        compose.waitForIdle()
        assertTrue(shown("2 words"))
        assertTrue(shown("Subscribed · hiding 2 words"))
    }
}
