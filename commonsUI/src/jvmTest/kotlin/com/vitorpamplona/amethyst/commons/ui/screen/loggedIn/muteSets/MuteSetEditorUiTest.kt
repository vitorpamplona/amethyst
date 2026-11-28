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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordCheck
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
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

/** What the mute set editor draws and which actions reach its callbacks, from plain data. */
class MuteSetEditorUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val set =
        OwnedMuteSet(
            address = MuteSetEvent.createAddress("460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c", "giveaway"),
            title = "Crypto giveaway spam",
            description = null,
            // A word with capitals and a short one, as another client could write them.
            words = listOf("claim-airdrop.xyz", "Doubled-Your-BTC", "xy"),
            createdAt = TimeUtils.now(),
        )

    private var refusal by mutableStateOf<MuteSetWordCheck.Refused?>(null)
    private val removed = mutableListOf<String>()
    private val switched = mutableListOf<Boolean>()
    private var adds = 0
    private var deletes = 0
    private var readOnlyNotices = 0
    private val shareActions = mutableListOf<String>()
    private val share = MuteSetShareActions(share = { shareActions += "share" }, copyLink = { shareActions += "copy" }, shareInNote = { shareActions += "note" })

    private fun show(
        set: OwnedMuteSet? = this.set,
        canSign: Boolean = true,
    ) {
        compose.setContent {
            var wordToAdd by remember { mutableStateOf("") }
            AmethystPreviewTheme(dark = false) {
                MuteSetEditor(
                    set = set,
                    isSubscribed = true,
                    isSwitching = false,
                    wordToAdd = wordToAdd,
                    onWordToAddChange = { wordToAdd = it },
                    refusal = refusal,
                    canAdd = wordToAdd.isNotBlank(),
                    canSign = canSign,
                    onReadOnly = { readOnlyNotices++ },
                    onAdd = { adds++ },
                    onRemove = { removed += it },
                    onSubscribedChange = { switched += it },
                    onRename = {},
                    onDelete = { deletes++ },
                    share = set?.let { share },
                    nav = EmptyNav(),
                )
            }
        }
        compose.waitForIdle()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun openMenuAndDelete() {
        compose.onNodeWithContentDescription("More Options").performClick()
        compose.onNodeWithText("Delete list").performClick()
        compose.waitForIdle()
    }

    @Test
    fun showsTheWordsAsTheSetHoldsThem() {
        show()
        assertTrue(shown("Crypto giveaway spam"))
        assertTrue(shown("Hide these for me too"))
        assertTrue(shown("3 words"))
        assertTrue(shown("Doubled-Your-BTC"), "capitals another client wrote stay")
        assertTrue(shown("xy"), "a word too short to add is still shown")

        compose.onAllNodesWithText("Remove")[1].performClick()
        assertEquals(listOf("Doubled-Your-BTC"), removed, "Remove passes the word exactly as the row shows it")

        compose.onNodeWithText("Hide these for me too").performClick()
        assertEquals(listOf(false), switched)
    }

    @Test
    fun eachRefusalShowsItsMessageUnderTheField() {
        show()
        assertFalse(shown("Words need at least"))

        refusal = MuteSetWordCheck.TooShort
        compose.waitForIdle()
        assertTrue(shown("Words need at least 3 characters."))

        refusal = MuteSetWordCheck.AlreadyThere
        compose.waitForIdle()
        assertTrue(shown("This word is already in the list."))
        assertFalse(shown("Words need at least"))

        refusal = MuteSetWordCheck.ListFull
        compose.waitForIdle()
        assertTrue(shown("This list is full. A list holds at most ${formatGrouped(1000)} words."))
    }

    @Test
    fun addAndDeleteReachTheirCallbacks() {
        show()
        compose.onAllNodes(hasSetTextAction()).onFirst().performTextInput("hwl-test-one.example")
        compose.onNodeWithText("Add").performClick()
        assertEquals(1, adds)

        openMenuAndDelete()
        assertTrue(shown("Delete this list?"), "delete asks first")
        assertEquals(0, deletes)
        compose.onNodeWithText("Delete").performClick()
        assertEquals(1, deletes)
    }

    @Test
    fun aReadOnlyAccountsActionsDoNotReachTheAccount() {
        show(canSign = false)

        compose.onAllNodesWithText("Remove").onFirst().performClick()
        compose.onNodeWithText("Hide these for me too").performClick()
        compose.onAllNodes(hasSetTextAction()).onFirst().performTextInput("hwl-test-one.example")
        compose.onNodeWithText("Add").performClick()
        openMenuAndDelete()

        assertEquals(emptyList(), removed)
        assertEquals(emptyList(), switched)
        assertEquals(0, adds)
        assertFalse(shown("Delete this list?"))
        assertEquals(0, deletes)
        assertEquals(4, readOnlyNotices)
    }

    @Test
    fun theShareActionsAreInTheTopBarAndTheMenu() {
        show()
        compose.onNodeWithContentDescription("Share").performClick()
        compose.onNodeWithContentDescription("More Options").performClick()
        assertTrue(shown("Rename or edit description"))
        compose.onNodeWithText("Copy link").performClick()
        compose.onNodeWithContentDescription("More Options").performClick()
        compose.onNodeWithText("Share in a note").performClick()
        compose.waitForIdle()

        assertEquals(listOf("share", "copy", "note"), shareActions)
    }

    @Test
    fun aRepeatedWordIsListedAndCountedOnce() {
        show(set = set.copy(words = listOf("claim-airdrop.xyz", "claim-airdrop.xyz", "Doubled-Your-BTC")))
        assertTrue(shown("2 words"))
        assertEquals(1, compose.onAllNodesWithText("claim-airdrop.xyz").fetchSemanticsNodes().size)
    }

    @Test
    fun aSetNotInTheAccountsSetsIsNotFound() {
        show(set = null)
        assertTrue(shown("Untitled list"))
        assertTrue(shown("This list was not found."))
        assertFalse(shown("Hide these for me too"))
        assertFalse(shown("Add a word or link"))
        assertTrue(compose.onAllNodesWithContentDescription("More Options").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithContentDescription("Share").fetchSemanticsNodes().isEmpty())
    }
}
