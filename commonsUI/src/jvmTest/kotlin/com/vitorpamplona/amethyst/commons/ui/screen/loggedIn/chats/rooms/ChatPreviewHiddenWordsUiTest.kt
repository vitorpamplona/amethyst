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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.rooms

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenWordsMatcher
import com.vitorpamplona.amethyst.commons.ui.screen.LocalHiddenWordsFlow
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class ChatPreviewHiddenWordsUiTest {
    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // The v2 runComposeUiTest queues effects on a StandardTestDispatcher, which this test was not written for.
    @Suppress("DEPRECATION")
    @Test
    fun hidesMatchingPreviewAndReactsToMuteListUpdates() =
        runComposeUiTest {
            val hiddenFlow = MutableStateFlow(LiveHiddenUsers.EMPTY)

            setContent {
                AmethystPreviewTheme(dark = true) {
                    CompositionLocalProvider(LocalHiddenWordsFlow provides hiddenFlow) {
                        Column {
                            ChannelName(
                                channelPicture = { Box {} },
                                channelTitle = { Text("General") },
                                channelLastTime = null,
                                channelLastContent = "Mallory: awful spamword here",
                                hasNewMessages = false,
                                onClick = {},
                            )
                            ChannelName(
                                channelPicture = { Box {} },
                                channelTitle = { Text("Friends") },
                                channelLastTime = null,
                                channelLastContent = "Alice: see you tonight",
                                hasNewMessages = false,
                                onClick = {},
                            )
                        }
                    }
                }
            }

            onNodeWithText("Mallory: awful spamword here").assertIsDisplayed()
            onNodeWithText("Alice: see you tonight").assertIsDisplayed()

            hiddenFlow.value =
                LiveHiddenUsers.EMPTY.copy(
                    hiddenWords = setOf("spamword"),
                    hiddenWordsMatcher = HiddenWordsMatcher.of(setOf("spamword")),
                )
            waitForIdle()

            onNodeWithText("Mallory: awful spamword here").assertDoesNotExist()
            onNodeWithText("Message hidden").assertIsDisplayed()
            onNodeWithText("Alice: see you tonight").assertIsDisplayed()

            hiddenFlow.value = LiveHiddenUsers.EMPTY
            waitForIdle()

            onNodeWithText("Mallory: awful spamword here").assertIsDisplayed()
            onNodeWithText("Message hidden").assertDoesNotExist()
        }
}
