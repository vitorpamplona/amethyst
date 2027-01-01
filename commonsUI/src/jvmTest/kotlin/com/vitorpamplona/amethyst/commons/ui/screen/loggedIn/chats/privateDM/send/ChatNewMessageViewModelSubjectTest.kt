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
import com.vitorpamplona.amethyst.commons.viewmodels.previewAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip14Subject.subject
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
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
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/**
 * The subject typed when starting a new group DM is the room subject (NIP-14) of the message the
 * composer sends, and a draft of that message brings the subject back into the field.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatNewMessageViewModelSubjectTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Its own keys: the preview account's cannot encrypt a draft to itself.
    private val accountViewModel = previewAccountViewModel(KeyPair(), scope)
    private val account = accountViewModel.account
    private val group = ChatroomKey(persistentSetOf(KeyPair().pubKey.toHexKey(), KeyPair().pubKey.toHexKey()))

    @BeforeTest
    fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        scope.cancel()
    }

    private fun composer(
        message: String,
        subject: String,
    ): ChatNewMessageViewModel {
        // Not inside apply: the model's own accountViewModel and account would shadow the test's.
        val composer = ChatNewMessageViewModel()
        composer.init(accountViewModel)
        composer.load(group)
        composer.message.setTextAndPlaceCursorAtEnd(message)
        composer.subject.setTextAndPlaceCursorAtEnd(subject)
        return composer
    }

    @Test
    fun theSubjectOfANewGroupIsTheSentMessagesRoomSubject() =
        runBlocking {
            composer("who is in?", "Weekend trip").sendPostSync()

            val chat = account.chatroomList.getOrCreatePrivateChatroom(group)
            // The send-time draft is indexed into the room alongside the outgoing message until
            // every recipient's wrap has a relay OK. Assert on the message, not that transient pair.
            withTimeout(10_000) { while (chat.messages.none { it.event is ChatMessageEvent }) delay(10) }
            val sent = chat.messages.single { it.event is ChatMessageEvent }
            val event = assertIs<ChatMessageEvent>(sent.event)
            assertEquals("who is in?", event.content)
            assertEquals("Weekend trip", event.subject())
        }

    @Test
    fun aDraftKeepsTheSubjectAndRestoresIt() =
        runBlocking {
            val composer = composer("see you there", "Saturday")
            composer.sendDraftSync()

            val draft =
                assertNotNull(
                    account.cache.getAddressableNoteIfExists(DraftWrapEvent.createAddressTag(account.signer.pubKey, composer.draftTag.current)),
                    "the composer saved no draft",
                )
            val inner = assertIs<ChatMessageEvent>(accountViewModel.createTempDraftNote(assertIs<DraftWrapEvent>(draft.event))?.event)
            assertEquals("Saturday", inner.subject())

            // Opening the draft in a fresh composer fills the subject field again.
            val reopened = ChatNewMessageViewModel()
            reopened.init(accountViewModel)
            reopened.editFromDraft(draft)
            // The message is what the composer fills last, on another thread here.
            withTimeout(10_000) {
                while (reopened.message.text.toString() != "see you there") delay(10)
            }
            assertEquals("Saturday", reopened.subject.text.toString())
        }
}
