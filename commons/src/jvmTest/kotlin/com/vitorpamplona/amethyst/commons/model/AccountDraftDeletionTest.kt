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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

class AccountDraftDeletionTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun tearDown() = scope.cancel()

    @Test
    fun anEditDuringDeletionSigningSurvivesTheOlderSend() =
        runBlocking {
            val keyPair = KeyPair()
            lateinit var account: Account
            var editedDraftId: HexKey? = null
            val signer =
                EditingSigner(NostrSignerInternal(keyPair)) { deletedAt ->
                    // A remote signer can suspend here. Reopening and editing the same draft must
                    // invalidate both the emptied draft and the deletion request being signed.
                    account.createAndSendDraftInner("draft", TextNoteEvent.build("new text", createdAt = deletedAt - 1))
                    editedDraftId = account.getOrCreateDraftNote("draft").event?.id
                }
            account = testAccount(AccountSettings(keyPair), signer, EmptyNostrClient(), scope)
            account.createAndSendDraftInner("draft", TextNoteEvent.build("text being sent", createdAt = TimeUtils.now() - 10))
            val draftNote = account.getOrCreateDraftNote("draft")
            val savedDraftId = assertIs<DraftWrapEvent>(draftNote.event).id

            account.deleteDraftInner(draftNote, expectedDraftId = savedDraftId)

            val current = assertIs<DraftWrapEvent>(draftNote.event)
            assertFalse(current.isDeleted())
            assertEquals(editedDraftId, current.id, "the old send replaced or deleted the newer edit")
        }

    private class EditingSigner(
        private val inner: NostrSignerInternal,
        private val editDraft: suspend (Long) -> Unit,
    ) : NostrSigner(inner.pubKey) {
        private var draftVersions = 0

        override fun isWriteable() = true

        override suspend fun <T : Event> sign(
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
        ): T {
            if (kind == DraftWrapEvent.KIND && content.isNotEmpty()) {
                // Control the wrapper's timestamp, which is independent of the inner rumor's.
                return inner.sign(TimeUtils.now() - 10 + draftVersions++, kind, tags, content)
            }
            if (kind == DraftWrapEvent.KIND && content.isEmpty()) {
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
