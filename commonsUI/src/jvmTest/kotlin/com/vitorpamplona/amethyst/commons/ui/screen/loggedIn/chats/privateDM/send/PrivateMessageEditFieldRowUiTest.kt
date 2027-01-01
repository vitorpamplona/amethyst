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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.privateDM.send

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.AfterClass
import org.junit.BeforeClass
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PrivateMessageEditFieldRowUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun enterSendsAndShiftEnterStartsANewLine() {
        var sent = 0
        lateinit var model: ChatNewMessageViewModel

        compose.setContent {
            val accountViewModel = mockAccountViewModel()
            model =
                remember(accountViewModel) {
                    ChatNewMessageViewModel().also {
                        it.init(accountViewModel)
                        it.toUsers.setTextAndPlaceCursorAtEnd("@recipient")
                        // Send needs a room, as a picked recipient sets it.
                        it.room.value = ChatroomKey(persistentSetOf("a".repeat(64)))
                        it.message.setTextAndPlaceCursorAtEnd("gm")
                    }
                }
            AmethystPreviewTheme(dark = false) {
                EditField(model, { sent++ }, accountViewModel)
            }
        }

        assertTrue(model.canPost())
        val field = compose.onNodeWithTag("private-dm-message")
        field.performClick()
        field.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Enter) } }
        compose.waitForIdle()

        assertEquals(0, sent)
        assertTrue(
            model.message.text
                .toString()
                .endsWith("\n"),
        )

        assertTrue(model.canPost())
        field.performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        assertEquals("gm\n", model.message.text.toString())
        compose.waitUntil(timeoutMillis = 5_000) { sent == 1 }
        assertEquals(1, sent)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    companion object {
        // Setting the room wakes the composer's room collectors, which run on Dispatchers.Main,
        // and a headless JVM has none. Set for the whole class: the compose rule closes its
        // scene after per-test @After methods run.
        @JvmStatic
        @BeforeClass
        fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

        @JvmStatic
        @AfterClass
        fun resetMainDispatcher() = Dispatchers.resetMain()
    }
}
