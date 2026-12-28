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
package com.vitorpamplona.amethyst.commons.chats.privateDM.history

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The newest messages come out right while the older wraps stay shut. */
class DmInboxReaderTest {
    private val friend = NostrSignerInternal(KeyPair())
    private val me = CountingSigner(NostrSignerInternal(KeyPair()))
    private val now = 1_700_000_000L

    /** Counts what reading costs: a remote signer pays a round trip for each. */
    private class CountingSigner(
        private val inner: NostrSigner,
    ) : NostrSigner(inner.pubKey) {
        var decryptions = 0

        override fun isWriteable() = inner.isWriteable()

        override suspend fun <T : Event> sign(
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
        ): T = inner.sign(createdAt, kind, tags, content)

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
        ): String {
            decryptions++
            return inner.nip44Decrypt(ciphertext, fromPublicKey)
        }

        override suspend fun decryptZapEvent(event: ZapRequestEvent) = inner.decryptZapEvent(event)

        override suspend fun deriveKey(nonce: HexKey) = inner.deriveKey(nonce)

        override suspend fun signPsbt(psbtHex: String) = inner.signPsbt(psbtHex)

        override fun hasForegroundSupport() = inner.hasForegroundSupport()
    }

    private suspend fun wrap(
        rumor: Event,
        at: Long,
    ): GiftWrapEvent = GiftWrapEvent.create(SealEvent.create(event = rumor, encryptTo = me.pubKey, signer = friend, createdAt = at), me.pubKey, createdAt = at)

    private fun message(
        text: String,
        at: Long,
    ): Event = RumorAssembler.assembleRumor(friend.pubKey, ChatMessageEvent.build(text, listOf(PTag(me.pubKey)), createdAt = at))

    private fun texts(found: List<OpenedDm>) = found.map { it.rumor.content }

    @Test
    fun theNewestComeOldestFirst() =
        runTest {
            val wraps = (1..5).map { wrap(message("m$it", now + it), now + it) }.shuffled()
            assertEquals(listOf("m4", "m5"), texts(DmInboxReader(me).newest(wraps, limit = 2)))
        }

    @Test
    fun aWrapBackdatedByTwoDaysStillCounts() =
        runTest {
            // The newest message, in the wrap that looks oldest: NIP-59 lets it be dated two days back.
            val newest = wrap(message("newest", now + 10), now + 10 - DmInboxReader.BACKDATE_SECS)
            val others = (1..200).map { wrap(message("m$it", now - it), now - it) }
            assertEquals(listOf("m1", "newest"), texts(DmInboxReader(me).newest(others + newest, limit = 2)))
        }

    @Test
    fun whatTheAnswerCannotNeedStaysShut() =
        runTest {
            val recent = (1..120).map { wrap(message("m$it", now - it), now - it) }
            val old = (1..300).map { wrap(message("old$it", now - 10 * DmInboxReader.BACKDATE_SECS - it), now - 10 * DmInboxReader.BACKDATE_SECS - it) }
            assertEquals(3, DmInboxReader(me).newest(recent + old, limit = 3).size)
            // Two decryptions a wrap, and wraps are opened by the batch: the 120 of the last two days take two.
            assertTrue(me.decryptions <= 2 * 2 * DmInboxReader.BATCH, "opened ${me.decryptions / 2} wraps of 420 for 3 messages")
        }

    @Test
    fun aDeletedMessageIsNotAnAnswer() =
        runTest {
            val kept = message("kept", now)
            val gone = message("gone", now + 1)
            val deletion = RumorAssembler.assembleRumor(friend.pubKey, DeletionRequestEvent.build(listOf(gone), createdAt = now + 2))
            val wraps = listOf(wrap(kept, now), wrap(gone, now + 1), wrap(deletion, now + 2))
            assertEquals(listOf("kept"), texts(DmInboxReader(me).newest(wraps, limit = 1)))
        }

    @Test
    fun aMessageWrappedTwiceComesOnce() =
        runTest {
            val message = message("once", now)
            assertEquals(listOf("once"), texts(DmInboxReader(me).newest(listOf(wrap(message, now), wrap(message, now - 5)))))
        }

    @Test
    fun sinceIsAboutTheMessageNotItsWrap() =
        runTest {
            val wraps = listOf(wrap(message("before", now - 10), now - 10), wrap(message("after", now + 10), now - 60))
            assertEquals(listOf("after"), texts(DmInboxReader(me).newest(wraps, since = now)))
        }
}
