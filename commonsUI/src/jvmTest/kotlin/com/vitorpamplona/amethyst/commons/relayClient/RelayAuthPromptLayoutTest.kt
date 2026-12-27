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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.relayClient.authCommand.compose.RelayAuthPromptActions
import com.vitorpamplona.amethyst.commons.relayClient.authCommand.compose.RelayAuthPromptLayout
import com.vitorpamplona.amethyst.commons.relayClient.authCommand.compose.shortenedForTitle
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class RelayAuthPromptLayoutTest {
    /** A phone on its side: the reason and the main answer show at once, the rest by scrolling. */
    @Test
    fun everythingIsReachableOnAPhoneOnItsSide() =
        runSkikoComposeUiTest(size = Size(800f, 360f)) {
            val answers = mutableListOf<String>()
            setContent {
                RelayAuthPromptLayout(
                    onDismissRequest = {},
                    icon = { Box(Modifier.size(48.dp)) },
                    title = { Text("relay.example.com wants to know who you are", style = MaterialTheme.typography.titleLarge) },
                    reason = { Text(REASON) },
                    actions = {
                        RelayAuthPromptActions(
                            hasOtherAccounts = true,
                            askingAccountName = "Alice",
                            onAlways = { answers += "always" },
                            onOnlyThisRelay = { answers += "this relay" },
                            onNotNow = { answers += "not now" },
                            onSettings = { answers += "settings" },
                        )
                    },
                )
            }

            onNodeWithText(REASON).assertIsDisplayed()
            onNodeWithText("Log in to all relays").assertIsDisplayed().performClick()
            listOf("Only this relay", "Not now", "Settings").forEach {
                onNodeWithText(it).performScrollTo().assertIsDisplayed().performClick()
            }
            assertEquals(listOf("always", "this relay", "not now", "settings"), answers)
        }

    @Test
    fun aLongAddressKeepsTheDomainInSight() {
        assertEquals("relay.example.com/inbox", "relay.example.com/inbox".shortenedForTitle())
        assertEquals(
            "\u2026" + "ount-verification.secure-login.evil.example.com",
            "relay.damus.io.account-verification.secure-login.evil.example.com".shortenedForTitle(),
        )
        assertEquals(
            "\u2026" + "ount-verification.secure-login.evil.example.com",
            "relay.damus.io.account-verification.secure-login.evil.example.com/relay.damus.io".shortenedForTitle(),
        )
        assertEquals(
            "relay.example.com/a/very/long/path/that/goes/on" + "\u2026",
            "relay.example.com/a/very/long/path/that/goes/on/for/a/while".shortenedForTitle(),
        )
    }

    private companion object {
        const val REASON = "It won't serve posts from Alice unless you log in."
    }
}
