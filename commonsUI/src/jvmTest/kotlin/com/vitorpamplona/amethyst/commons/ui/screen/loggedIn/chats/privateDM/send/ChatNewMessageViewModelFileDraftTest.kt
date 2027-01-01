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
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.viewmodels.previewAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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

@OptIn(ExperimentalCoroutinesApi::class)
class ChatNewMessageViewModelFileDraftTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @BeforeTest
    fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        scope.cancel()
    }

    @Test
    fun anAttachmentOnlySendCannotDeleteAnEditMadeDuringDeletionSigning() =
        runBlocking {
            val keyPair = KeyPair()
            lateinit var account: Account
            lateinit var draftTag: String
            var editedDraftId: HexKey? = null
            val editFinished = CompletableDeferred<Unit>()
            val signer =
                EditingSigner(NostrSignerInternal(keyPair)) { deletedAt ->
                    // The user edits the reopened draft while the deletion waits on the signer. The
                    // edit runs on its own coroutine, as the autosave does, not inside the deletion.
                    scope.launch {
                        account.createAndSendDraftInner(draftTag, TextNoteEvent.build("new edit", createdAt = deletedAt - 1))
                        editedDraftId = account.getOrCreateDraftNote(draftTag).event?.id
                        editFinished.complete(Unit)
                    }
                }
            val accountViewModel = previewAccountViewModel(keyPair, scope, signer)
            account = accountViewModel.account
            val composer = ChatNewMessageViewModel()
            composer.init(accountViewModel)
            composer.load(ChatroomKey(persistentSetOf(KeyPair().pubKey.toHexKey())))
            draftTag = composer.draftTag.current
            account.createAndSendDraftInner(draftTag, TextNoteEvent.build("old draft", createdAt = TimeUtils.now() - 10))

            // No held uploads are needed to reach the attachment-only path: the file sender simply
            // has nothing to publish. The composer has no text, so its forced pre-send flush must
            // not delete the existing attachment draft. Edit during that first deletion signature.
            composer.sendPostSync()
            withTimeout(10_000) { editFinished.await() }
            // The signer signals inside deletion signing; let the deletion completion finish its
            // cache writes before checking which draft survived.
            delay(200)

            val saved = assertNotNull(account.cache.getAddressableNoteIfExists(DraftWrapEvent.createAddressTag(account.signer.pubKey, draftTag)))
            val current = assertIs<DraftWrapEvent>(saved.event)
            assertFalse(current.isDeleted(), "the attachment-only send deleted the newer draft edit")
            assertEquals(editedDraftId, current.id)
        }

    @Test
    fun aForcedDraftSigningFailureStillSendsTheDm() =
        runBlocking {
            // A draft is a safety copy: a signer that refuses it (a bunker without the NIP-37
            // permission) must not block every DM while drafts are on.
            val keyPair = KeyPair()
            val signer = EditingSigner(NostrSignerInternal(keyPair), rejectDraftSaves = true) { }
            val accountViewModel = previewAccountViewModel(keyPair, scope, signer)
            val account = accountViewModel.account
            val group = ChatroomKey(persistentSetOf(KeyPair().pubKey.toHexKey()))
            val composer = ChatNewMessageViewModel()
            composer.init(accountViewModel)
            composer.load(group)
            composer.message.setTextAndPlaceCursorAtEnd("sent even though its draft was refused")

            composer.sendPostSync()

            val chat = account.chatroomList.getOrCreatePrivateChatroom(group)
            withTimeout(10_000) { while (chat.messages.isEmpty()) delay(10) }
            assertEquals(
                "sent even though its draft was refused",
                chat.messages
                    .single()
                    .event
                    ?.content,
            )
        }

    private class EditingSigner(
        private val inner: NostrSignerInternal,
        private val rejectDraftSaves: Boolean = false,
        private val editDraft: suspend (Long) -> Unit,
    ) : NostrSigner(inner.pubKey) {
        private var deletionAttempts = 0

        private var draftVersions = 0

        override fun isWriteable() = true

        override suspend fun <T : Event> sign(
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
        ): T {
            if (kind == DraftWrapEvent.KIND && content.isNotEmpty() && deletionAttempts == 0) {
                if (rejectDraftSaves) throw IllegalStateException("draft signature rejected")
                // The wrapper has its own timestamp, independent of the inner rumor. Successive
                // edits must replace the old wrapper but remain older than the deleted wrapper.
                return inner.sign(TimeUtils.now() - 10 + draftVersions++, kind, tags, content)
            }
            if (kind == DraftWrapEvent.KIND && content.isEmpty() && deletionAttempts++ == 0) {
                editDraft(createdAt)
            }
            return inner.sign(createdAt, kind, tags, content)
        }

        override suspend fun nip04Encrypt(
            plaintext: String,
            toPublicKey: HexKey,
        ) = inner.nip04Encrypt(plaintext, toPublicKey)

        override suspend fun nip04Decrypt(
            ciphertext: String,
            fromPublicKey: HexKey,
        ) = inner.nip04Decrypt(ciphertext, fromPublicKey)

        override suspend fun nip44Encrypt(
            plaintext: String,
            toPublicKey: HexKey,
        ) = inner.nip44Encrypt(plaintext, toPublicKey)

        override suspend fun nip44Decrypt(
            ciphertext: String,
            fromPublicKey: HexKey,
        ) = inner.nip44Decrypt(ciphertext, fromPublicKey)

        override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent = inner.decryptZapEvent(event)

        override suspend fun deriveKey(nonce: HexKey) = inner.deriveKey(nonce)

        override suspend fun signPsbt(psbtHex: String) = inner.signPsbt(psbtHex)

        override fun hasForegroundSupport() = false
    }
}
