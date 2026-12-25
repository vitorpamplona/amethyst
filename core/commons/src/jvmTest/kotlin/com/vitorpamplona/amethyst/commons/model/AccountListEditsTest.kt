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
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Edits of one list run one at a time and never tie (S2 of `2026-12-10-instant-ui-feedback.md`). */
class AccountListEditsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val keyPair = KeyPair()
    private val client = MuteSetScreenHarness.RecordingClient(scope = scope)

    // LocalCache holds notes weakly; this keeps the follow list alive while the test reads it.
    private val followList = LocalCache.getOrCreateAddressableNote(ContactListEvent.createAddress(keyPair.pubKey.toHexKey()))

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun someone() = LocalCache.getOrCreateUser(KeyPair().pubKey.toHexKey())

    private fun follows() = (followList.event as ContactListEvent).verifiedFollowKeySet()

    private fun publishedFollowLists() = client.published.filterIsInstance<ContactListEvent>()

    @Test
    fun twoFollowsTappedWhileTheSignerIsSlowBothLand() =
        runBlocking {
            val account = testAccount(AccountSettings(keyPair), SlowSigner(NostrSignerInternal(keyPair)), client, scope)
            val alice = someone()
            val bob = someone()

            listOf(alice, bob).map { async(Dispatchers.Default) { account.follow(it) } }.awaitAll()

            assertEquals(setOf(alice.pubkeyHex, bob.pubkeyHex), follows())
            val sent = publishedFollowLists()
            assertEquals(2, sent.size)
            assertEquals(1, sent[0].verifiedFollowKeySet().size, "the first edit adds one")
            assertEquals(2, sent[1].verifiedFollowKeySet().size, "the second builds on it")
        }

    @Test
    fun twoFollowsInOneSecondBothSurvive() =
        runBlocking {
            val account = testAccount(AccountSettings(keyPair), NostrSignerInternal(keyPair), client, scope)
            val alice = someone()
            val bob = someone()

            account.follow(alice)
            account.follow(bob)

            assertEquals(setOf(alice.pubkeyHex, bob.pubkeyHex), follows())
            val (first, second) = publishedFollowLists()
            assertTrue(second.createdAt > first.createdAt, "a tie lets NIP-01 keep either one: ${first.createdAt} vs ${second.createdAt}")
            assertEquals(second.id, followList.event?.id)
        }

    /** A remote signer: each follow-list signature takes a while. */
    private class SlowSigner(
        private val inner: NostrSignerInternal,
    ) : NostrSigner(inner.pubKey) {
        val signed = AtomicInteger()

        override fun isWriteable() = true

        override suspend fun <T : Event> sign(
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
        ): T {
            if (kind == ContactListEvent.KIND) delay(300)
            signed.incrementAndGet()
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
