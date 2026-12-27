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
package com.vitorpamplona.amethyst.commons.relayClient

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.vitorpamplona.amethyst.commons.relayClient.authCommand.compose.RelayAuthPromptActions
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

/** What each answer of the relay login prompt sends. */
class RelayAuthPromptActionsTest {
    @get:Rule
    val compose = createComposeRule()

    private val answers = mutableListOf<String>()

    private fun show(
        hasOtherAccounts: Boolean = false,
        hasSettings: Boolean = true,
    ) = compose.setContent {
        RelayAuthPromptActions(
            hasOtherAccounts = hasOtherAccounts,
            askingAccountName = "Alice",
            onAlways = { answers += "always all=$it" },
            onOnlyThisRelay = { answers += "this relay" },
            onNotNow = { answers += "not now" },
            onSettings = if (hasSettings) ({ answers += "settings" }) else null,
        )
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    @Test
    fun eachButtonSendsItsOwnAnswer() {
        show()
        compose.onNodeWithText(ALL_ACCOUNTS).assertDoesNotExist()

        tap(ALWAYS)
        tap("Only this relay")
        tap("Not now")
        tap("Settings")

        assertEquals(listOf("always all=false", "this relay", "not now", "settings"), answers)
    }

    /** Naming the user's other accounts to every relay is theirs to ask for, so the switch starts off. */
    @Test
    fun otherAccountsAreIncludedOnlyWhenTurnedOn() {
        show(hasOtherAccounts = true)
        compose.onNodeWithText(ALL_ACCOUNTS).assertIsOff()

        tap(ALWAYS)
        tap(ALL_ACCOUNTS)
        tap(ALWAYS)

        assertEquals(listOf("always all=false", "always all=true"), answers)
    }

    /** "Only this relay" answers for one account, so it can't be offered while all of them are chosen. */
    @Test
    fun onlyThisRelayIsOffWhileAllAccountsAreIncluded() {
        show(hasOtherAccounts = true)
        tap(ALL_ACCOUNTS)

        compose.onNodeWithText("Only this relay").assertIsNotEnabled()
        tap(ALL_ACCOUNTS)
        tap("Only this relay")

        assertEquals(listOf("this relay"), answers)
    }

    @Test
    fun aPromptAboutAnotherAccountHasNoSettingsLink() {
        show(hasSettings = false)
        compose.onNodeWithText("Settings").assertDoesNotExist()
    }

    private companion object {
        const val ALWAYS = "Log in to all relays"
        const val ALL_ACCOUNTS = "All accounts"
    }
}
