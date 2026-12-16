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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.wallet

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import com.vitorpamplona.amethyst.commons.onchain.OnchainWithdrawPlanner
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The withdraw destination: an address typed or pasted into the field stays there while the field
 * is being edited, and turns into the destination card once the user moves on.
 */
class WithdrawDestinationSectionUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aCompletedAddressStaysInTheFocusedFieldThenBecomesTheCard() {
        var input by mutableStateOf("")
        lateinit var focusManager: FocusManager
        compose.setContent {
            focusManager = LocalFocusManager.current
            AmethystPreviewTheme(dark = true) {
                Column {
                    val request = remember(input) { OnchainWithdrawPlanner.parseDestination(input) }
                    DestinationSection(
                        addressInput = input,
                        onAddressChange = { input = it },
                        check = OnchainWithdrawPlanner.check(input, null, null, SENDER, null),
                        requestLabel = request?.label,
                        destination = request?.let { OnchainWithdrawPlanner.destinationOf(it, false) },
                    )
                    Text(input, modifier = Modifier.testTag("input"))
                }
            }
        }

        compose.onNode(hasSetTextAction()).performTextInput(ADDRESS)
        compose.waitForIdle()
        assertEquals(ADDRESS, input)
        compose.onNode(hasSetTextAction()).assertTextEquals(ADDRESS)

        compose.runOnIdle { focusManager.clearFocus() }
        compose.waitForIdle()
        assertEquals(ADDRESS, input)
        compose.onNodeWithText("SegWit address").assertExists()
        compose.onNodeWithTag("input").assertTextEquals(ADDRESS)
    }

    private companion object {
        const val ADDRESS = "bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq"
        const val SENDER = "7e7e9c42a91bfef19fa929e5fda1b72e0ebc1a4c1141673e2794234d86addf4e"
    }
}
