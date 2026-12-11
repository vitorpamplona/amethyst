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

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.muteSets.awaitValue
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.BookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.EventBookmark
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.WordTag
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A private list edit asks the signer to encrypt and sign, not to decrypt what the screen already
 * decrypted (S3 of `2026-12-10-instant-ui-feedback.md`). Each decryption is a round trip to a
 * remote signer.
 */
class AccountPrivateListEditsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val keyPair = KeyPair()
    private val signer = CountingSigner(NostrSignerInternal(keyPair))
    private val client = MuteSetScreenHarness.RecordingClient(scope = scope)
    private val pins = mutableListOf<Note>()

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun consume(event: Event) {
        pins.add(LocalCache.getOrCreateAddressableNote((event as AddressableEvent).address()))
        LocalCache.justConsumeMyOwnEvent(event)
    }

    @Test
    fun mutingSomeoneDecryptsNothingMore() =
        runBlocking {
            consume(MuteListEvent.create(WordTag("airdrop"), isPrivate = true, signer = signer))
            val account = testAccount(AccountSettings(keyPair), signer, client, scope)
            account.muteList.flow.awaitValue { it.any { tag -> tag is WordTag } }
            signer.decrypted.set(0)

            val spammer = KeyPair().pubKey.toHexKey()
            account.hideUser(spammer)
            account.muteList.flow.awaitValue { it.any { tag -> tag is UserTag && tag.pubKey == spammer } }
            account.hideWord("giveaway")
            account.muteList.flow.awaitValue { it.any { tag -> tag is WordTag && tag.word == "giveaway" } }

            assertEquals(0, signer.decrypted.get(), "both edits and the screen after them built on the decrypted list")
            val mutes = account.muteList.flow.value
            assertEquals(3, mutes.size, "nothing private was lost: $mutes")
        }

    @Test
    fun aPrivateBookmarkDecryptsTheListOnce() =
        runBlocking {
            consume(BookmarkListEvent.create(EventBookmark("a".repeat(64)), isPrivate = true, signer = signer))
            val account = testAccount(AccountSettings(keyPair), signer, client, scope)
            account.bookmarkState.privateBookmarks.awaitValue { it.size == 1 }
            assertEquals(1, signer.decrypted.get(), "the screen decrypts the saved list once")

            val note = LocalCache.getOrCreateNote("b".repeat(64))
            account.addBookmark(note, isPrivate = true)
            account.bookmarkState.privateBookmarks.awaitValue { it.size == 2 }
            account.removeBookmark(note, isPrivate = true)
            account.bookmarkState.privateBookmarks.awaitValue { it.size == 1 }

            assertEquals(1, signer.decrypted.get(), "the edits and the screen after them decrypted nothing more")
        }

    /** Counts the decryptions a remote signer would be asked for. */
    private class CountingSigner(
        private val inner: NostrSignerInternal,
    ) : NostrSigner(inner.pubKey) {
        val decrypted = AtomicInteger()

        override fun isWriteable() = true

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
        ): String {
            decrypted.incrementAndGet()
            return inner.nip04Decrypt(ciphertext, fromPublicKey)
        }

        override suspend fun nip44Encrypt(
            plaintext: String,
            toPublicKey: HexKey,
        ) = inner.nip44Encrypt(plaintext, toPublicKey)

        override suspend fun nip44Decrypt(
            ciphertext: String,
            fromPublicKey: HexKey,
        ): String {
            decrypted.incrementAndGet()
            return inner.nip44Decrypt(ciphertext, fromPublicKey)
        }

        override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent = inner.decryptZapEvent(event)

        override suspend fun deriveKey(nonce: HexKey) = inner.deriveKey(nonce)

        override suspend fun signPsbt(psbtHex: String) = inner.signPsbt(psbtHex)

        override fun hasForegroundSupport() = false
    }
}
