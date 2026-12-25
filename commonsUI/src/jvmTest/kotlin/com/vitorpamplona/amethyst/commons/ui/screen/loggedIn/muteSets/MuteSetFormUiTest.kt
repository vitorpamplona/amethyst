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
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the mute set form draws and which buttons answer, from plain data. */
class MuteSetFormUiTest {
    @get:Rule
    val compose = createComposeRule()

    private var saves = 0
    private var readOnlyNotices = 0

    private fun show(
        isNewList: Boolean = true,
        wordsToCopy: Int = 0,
        canSign: Boolean = true,
        initialName: String = "",
    ) {
        compose.setContent {
            var name by remember { mutableStateOf(initialName) }
            var description by remember { mutableStateOf("") }
            var startFromHiddenWords by remember { mutableStateOf(false) }
            AmethystPreviewTheme(dark = false) {
                MuteSetForm(
                    isNewList = isNewList,
                    name = name,
                    onNameChange = { name = it },
                    description = description,
                    onDescriptionChange = { description = it },
                    wordsToCopy = wordsToCopy,
                    startFromHiddenWords = startFromHiddenWords,
                    onStartFromHiddenWordsChange = { startFromHiddenWords = it },
                    canSave = name.isNotBlank(),
                    isSaving = false,
                    canSign = canSign,
                    onReadOnly = { readOnlyNotices++ },
                    onCancel = {},
                    onSave = { saves++ },
                )
            }
        }
        compose.waitForIdle()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun createIsOffUntilThereIsAName() {
        show()
        assertTrue(shown("New list"))
        compose.onNodeWithText("Create").assertIsNotEnabled()

        compose.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Crypto giveaway spam")
        compose.onNodeWithText("Create").assertIsEnabled().performClick()
        assertEquals(1, saves)
        assertTrue(shown("Lists are public."))
    }

    @Test
    fun theSwitchIsLeftOutWithNoOwnWords() {
        show(wordsToCopy = 0)
        assertFalse(shown("Start from my hidden words"))
    }

    @Test
    fun theSwitchSaysHowManyWordsItCopies() {
        show(wordsToCopy = 18)
        assertTrue(shown("Start from my hidden words"))
        assertTrue(shown("Copies your 18 hidden words into the list."))
    }

    @Test
    fun oneWordToCopyTakesTheSingular() {
        show(wordsToCopy = 1)
        assertTrue(shown("Copies your 1 hidden word into the list."))
    }

    @Test
    fun renameHasNoSwitchAndSaves() {
        show(isNewList = false, wordsToCopy = 18, initialName = "Crypto giveaway spam")
        assertTrue(shown("Edit list"))
        assertFalse(shown("Start from my hidden words"))
        assertFalse(shown("Lists are public."))
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        assertEquals(1, saves)
    }

    @Test
    fun theDescriptionAsksWhatTheListHidesOnANewList() {
        show()
        assertTrue(shown(DESCRIPTION_HINT))
    }

    @Test
    fun theDescriptionAsksWhatTheListHidesOnARename() {
        show(isNewList = false, initialName = "Crypto giveaway spam")
        assertTrue(shown(DESCRIPTION_HINT))
    }

    @Test
    fun theHintStaysOnceADescriptionIsTyped() {
        show(initialName = "Crypto giveaway spam")
        compose.onNode(hasSetTextAction() and hasContentDescription("Description (optional)")).performTextInput("Fake airdrops and wallet drainers, added when three people report one.")
        assertTrue(shown("Fake airdrops and wallet drainers"))
        assertTrue(shown(DESCRIPTION_HINT))
    }

    @Test
    fun aReadOnlyAccountCannotCreate() {
        show(canSign = false, initialName = "Spam")
        compose.onNodeWithText("Create").performClick()
        assertEquals(0, saves)
        assertEquals(1, readOnlyNotices)
    }

    private companion object {
        const val DESCRIPTION_HINT = "Say what this list hides and how a word gets added to it."
    }
}
