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
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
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

/** What Send does around the message itself: the draft it flushes, and a To field that names no one. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatNewMessageViewModelSendGuardsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val keys = KeyPair()
    private val signer = CountingSigner(NostrSignerInternal(keys))
    private val accountViewModel = previewAccountViewModel(keys, scope, signer = signer)
    private val account = accountViewModel.account
    private val peerKey = KeyPair()
    private val group = ChatroomKey(persistentSetOf(peerKey.pubKey.toHexKey()))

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

    private fun composer(message: String): ChatNewMessageViewModel {
        val composer = composers.track(ChatNewMessageViewModel())
        composer.init(accountViewModel)
        composer.load(group)
        composer.message.setTextAndPlaceCursorAtEnd(message)
        return composer
    }

    private suspend fun awaitSent(text: String) {
        val chat = account.chatroomList.getOrCreatePrivateChatroom(group)
        withTimeout(10_000) { while (chat.messages.none { (it.event as? ChatMessageEvent)?.content == text }) delay(10) }
    }

    @Test
    fun aSignerThatRefusesDraftsStillSendsTheMessage() =
        runBlocking {
            // A bunker without the NIP-37 permission refuses every draft. The draft is a safety copy;
            // the message must still go out.
            signer.refuseKind = DraftWrapEvent.KIND
            val composer = composer("sent though the draft was refused")

            composer.sendPostSync()

            awaitSent("sent though the draft was refused")
        }

    @Test
    fun anUnchangedAutosaveIsNotSignedAgainAtSend() =
        runBlocking {
            val composer = composer("saved once")
            composer.sendDraftSync()
            assertEquals(1, signer.signed(DraftWrapEvent.KIND))

            composer.sendPostSync()
            awaitSent("saved once")

            assertEquals(1, signer.signed(DraftWrapEvent.KIND), "Send re-signed a draft the autosave already held")
        }

    @Test
    fun anEditAfterTheAutosaveIsSavedAtSend() =
        runBlocking {
            val composer = composer("first words")
            composer.sendDraftSync()
            composer.message.setTextAndPlaceCursorAtEnd("first words, then more")

            composer.sendPostSync()
            awaitSent("first words, then more")

            assertEquals(2, signer.signed(DraftWrapEvent.KIND))
        }

    @Test
    fun aToFieldThatNoLongerNamesAnyoneKeepsTheComposer() =
        runBlocking {
            val composer = composers.track(ChatNewMessageViewModel())
            composer.init(accountViewModel)
            composer.toUsers.setTextAndPlaceCursorAtEnd(peerKey.pubKey.toNpub())
            composer.onToUsersChanged()
            withTimeout(10_000) { while (composer.room.value == null) delay(10) }
            composer.message.setTextAndPlaceCursorAtEnd("who gets this?")

            // Send pressed inside the debounce, after the npub was cut short: it names no one now.
            composer.toUsers.setTextAndPlaceCursorAtEnd("npub1xyz")
            composer.onToUsersChanged()
            composer.sendPostSync()

            assertNull(composer.room.value)
            assertEquals("who gets this?", composer.message.text.toString(), "the composer was cleared for a message that went nowhere")
        }

    /** Signs with [inner], counting signatures per kind, and refuses [refuseKind] like a bunker would. */
    private class CountingSigner(
        private val inner: NostrSignerInternal,
    ) : NostrSigner(inner.pubKey) {
        @Volatile
        var refuseKind: Int? = null
        private val counts = HashMap<Int, Int>()

        fun signed(kind: Int) = synchronized(counts) { counts[kind] ?: 0 }

        override fun isWriteable(): Boolean = true

        override suspend fun <T : Event> sign(
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
        ): T {
            if (kind == refuseKind) throw SignerExceptions.ManuallyUnauthorizedException("User has rejected the request.")
            synchronized(counts) { counts[kind] = (counts[kind] ?: 0) + 1 }
            return inner.sign(createdAt, kind, tags, content)
        }

        override suspend fun nip04Encrypt(
            plaintext: String,
            toPublicKey: HexKey,
        ): String = inner.nip04Encrypt(plaintext, toPublicKey)

        override suspend fun nip04Decrypt(
            ciphertext: String,
            fromPublicKey: HexKey,
        ): String = inner.nip04Decrypt(ciphertext, fromPublicKey)

        override suspend fun nip44Encrypt(
            plaintext: String,
            toPublicKey: HexKey,
        ): String = inner.nip44Encrypt(plaintext, toPublicKey)

        override suspend fun nip44Decrypt(
            ciphertext: String,
            fromPublicKey: HexKey,
        ): String = inner.nip44Decrypt(ciphertext, fromPublicKey)

        override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent = inner.decryptZapEvent(event)

        override suspend fun deriveKey(nonce: HexKey): HexKey = inner.deriveKey(nonce)

        override suspend fun signPsbt(psbtHex: String): String = inner.signPsbt(psbtHex)

        override fun hasForegroundSupport(): Boolean = true
    }
}
