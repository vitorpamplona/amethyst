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
import androidx.lifecycle.ViewModelStore
import com.vitorpamplona.amethyst.commons.viewmodels.previewAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The To field of a new conversation: a typed or pasted npub must become the room, not only a
 * clicked suggestion. It used to stay null, Send stayed enabled, and sendPostSync dropped the message.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatNewMessageViewModelToUsersTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ownKey = KeyPair()
    private val accountViewModel = previewAccountViewModel(ownKey, scope)
    private val account = accountViewModel.account
    private val peerKey = KeyPair()
    private val peer = peerKey.pubKey.toHexKey()

    @BeforeTest
    fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

    // Clearing them cancels their view model scopes, which run on Dispatchers.Main: a debounced
    // autosave or To-field lookup left running would fire after resetMain and fail a later test.
    private val composers = ViewModelStore()

    private fun ViewModelStore.track(composer: ChatNewMessageViewModel) = composer.also { put("composer-${keys().size}", it) }

    @AfterTest
    fun tearDown() {
        composers.clear()
        Dispatchers.resetMain()
        scope.cancel()
    }

    private fun composer() = composers.track(ChatNewMessageViewModel()).also { it.init(accountViewModel) }

    private fun ChatNewMessageViewModel.type(to: String) {
        toUsers.setTextAndPlaceCursorAtEnd(to)
        onToUsersChanged()
    }

    @Test
    fun aTypedNpubBecomesTheRoom() =
        runBlocking {
            val composer = composer()
            assertNull(composer.room.value)

            composer.type(peerKey.pubKey.toNpub())

            withTimeout(10_000) { while (composer.room.value == null) delay(10) }
            assertEquals(ChatroomKey(persistentSetOf(peer)), composer.room.value)
        }

    @Test
    fun theOwnKeyOfARestoredDraftIsNotPartOfTheRoom() =
        runBlocking {
            val composer = composer()
            composer.type("@${ownKey.pubKey.toNpub()}, @${peerKey.pubKey.toNpub()}")

            withTimeout(10_000) { while (composer.room.value == null) delay(10) }
            assertEquals(ChatroomKey(persistentSetOf(peer)), composer.room.value)
        }

    @Test
    fun sendingRightAfterTypingUsesTheTypedRecipient() =
        runBlocking {
            val composer = composer()
            composer.type(peerKey.pubKey.toNpub())
            composer.message.setTextAndPlaceCursorAtEnd("sent without clicking a suggestion")

            // Inside the To field's debounce: the send must settle it instead of dropping the message.
            composer.sendPostSync()

            val chat = account.chatroomList.getOrCreatePrivateChatroom(ChatroomKey(persistentSetOf(peer)))
            withTimeout(10_000) { while (chat.messages.none { it.event is ChatMessageEvent }) delay(10) }
            assertEquals(
                "sent without clicking a suggestion",
                chat.messages
                    .single { it.event is ChatMessageEvent }
                    .event
                    ?.content,
            )
        }
}
