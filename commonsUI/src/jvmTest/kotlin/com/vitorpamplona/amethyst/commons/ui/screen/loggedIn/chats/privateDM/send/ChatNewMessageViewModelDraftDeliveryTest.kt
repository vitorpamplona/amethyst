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
import com.vitorpamplona.amethyst.commons.model.BooleanType
import com.vitorpamplona.amethyst.commons.relayClient.chatDelivery.ChatSendState
import com.vitorpamplona.amethyst.commons.viewmodels.previewAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ChatNewMessageViewModelDraftDeliveryTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val accountViewModel = previewAccountViewModel(KeyPair(), scope)
    private val account = accountViewModel.account
    private val group = ChatroomKey(persistentSetOf(KeyPair().pubKey.toHexKey()))

    @BeforeTest
    fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        scope.cancel()
    }

    private fun composer(message: String): ChatNewMessageViewModel {
        val composer = ChatNewMessageViewModel()
        composer.init(accountViewModel)
        composer.load(group)
        composer.message.setTextAndPlaceCursorAtEnd(message)
        return composer
    }

    @Test
    fun anOrdinaryMessageKeepsItsDraftWithoutRelayAcceptance() =
        runBlocking {
            val composer = composer("keep me until a relay accepts")
            composer.sendDraftSync()
            val draftTag = composer.draftTag.current
            val beforeSend = assertNotNull(account.cache.getAddressableNoteIfExists(DraftWrapEvent.createAddressTag(account.signer.pubKey, draftTag)))
            assertFalse(assertIs<DraftWrapEvent>(beforeSend.event).isDeleted())

            composer.sendPostSync()

            val chat = account.chatroomList.getOrCreatePrivateChatroom(group)
            withTimeout(10_000) { while (chat.messages.none { it.event is ChatMessageEvent }) delay(10) }
            val sent = chat.messages.single { it.event is ChatMessageEvent }
            // EmptyNostrClient accepts the wraps into the relay pool but emits no relay OK. Wait
            // for that handoff; checking when the optimistic bubble first appears would be too early.
            withTimeout(10_000) {
                while (account.chatDeliveryTracker.currentFor(sent.idHex)?.sendState != ChatSendState.SENT) delay(10)
            }
            val delivery = assertNotNull(account.chatDeliveryTracker.currentFor(sent.idHex))
            assertFalse(delivery.isFullyAccepted)
            assertTrue(delivery.otherRecipients?.isNotEmpty() == true)
            assertTrue(delivery.otherRecipients.orEmpty().all { it.acceptedRelays.isEmpty() })
            // The former implementation launched draft deletion from this same handoff callback.
            delay(200)

            val saved = assertNotNull(account.cache.getAddressableNoteIfExists(DraftWrapEvent.createAddressTag(account.signer.pubKey, draftTag)))
            val draft = assertIs<DraftWrapEvent>(saved.event)
            assertFalse(draft.isDeleted(), "handing the wraps to the relay pool deleted the only durable copy")
            val inner = assertIs<ChatMessageEvent>(accountViewModel.createTempDraftNote(draft)?.event)
            assertEquals("keep me until a relay accepts", inner.content)
        }

    @Test
    fun withAutoDraftsOffASendPublishesNoDraft() =
        runBlocking {
            accountViewModel.settings.uiSettingsFlow.automaticallyCreateDrafts.value = BooleanType.NEVER
            val composer = composer("no draft for this one")
            val draftTag = composer.draftTag.current

            composer.sendPostSync()

            val chat = account.chatroomList.getOrCreatePrivateChatroom(group)
            withTimeout(10_000) { while (chat.messages.none { it.event is ChatMessageEvent }) delay(10) }
            delay(200)
            // The user turned drafts off: the send must not sign and publish one anyway.
            val saved = account.cache.getAddressableNoteIfExists(DraftWrapEvent.createAddressTag(account.signer.pubKey, draftTag))
            assertNull(saved?.event, "a draft was published although automatic drafts are off")
        }
}
