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
package com.vitorpamplona.amethyst.commons.chats.privateDM

import com.vitorpamplona.amethyst.commons.chats.privateDM.send.dmMessageTemplate
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.amethyst.commons.service.pow.PoWCategory
import com.vitorpamplona.amethyst.commons.service.pow.PoWPublishQueue
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [LocalCache] holds people weakly. A private message to someone no screen shows (the assistant's, an app
 * function's, a notification's reply) must still find their DM relays after a garbage collection
 * that runs between the start of the send and the routing of its wraps.
 */
class PrivateSendHoldsRecipientsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val me = KeyPair()
    private val friend = KeyPair()
    private val friendHex = friend.pubKey.toHexKey()
    private val stranger = KeyPair()
    private val friendDm = RelayUrlNormalizer.normalizeOrNull("wss://friend-dm.example.com")!!

    /** Where the friend's copy went. */
    private val toFriend = CompletableDeferred<Set<NormalizedRelayUrl>>()

    @AfterTest
    fun tearDown() = scope.cancel()

    private inner class Routes(
        private val inner: INostrClient,
    ) : INostrClient by inner {
        override fun publish(
            event: Event,
            relayList: Set<NormalizedRelayUrl>,
        ) {
            if ((event is GiftWrapEvent && event.recipientPubKey() == friendHex) || event is EncryptedDmEvent) toFriend.complete(relayList)
            inner.publish(event, relayList)
        }
    }

    private suspend fun consumeDmRelaysOf(keys: KeyPair): WeakReference<User> {
        LocalCache.justConsume(DmRelayListEvent.create(listOf(friendDm), NostrSignerInternal(keys)), null, true)
        return WeakReference(LocalCache.getOrCreateUser(keys.pubKey.toHexKey()))
    }

    /**
     * Collects until [unheld], as loaded and as unheld as the friend was, is gone. The friend is then
     * gone too unless held; work still running may keep them a moment longer, so it collects on for a while.
     */
    private fun collectUntilGone(unheld: WeakReference<User>) {
        var rounds = 0
        while (!unheld.refersTo(null)) {
            if (rounds++ >= 400) error("the person nothing holds was never collected")
            System.gc()
            Thread.sleep(25)
        }
        repeat(20) {
            System.gc()
            Thread.sleep(25)
        }
    }

    private fun account(
        signer: NostrSigner,
        queue: PoWPublishQueue? = null,
    ): Account = testAccount(AccountSettings(me), signer, Routes(MuteSetScreenHarness.RecordingClient(scope = scope)), scope, queue)

    private fun sendWhileCollecting(send: suspend (Account) -> Unit) =
        runBlocking {
            lateinit var control: WeakReference<User>
            val account = account(BusySigner(NostrSignerInternal(me)) { collectUntilGone(control) })
            consumeDmRelaysOf(friend)
            control = consumeDmRelaysOf(stranger)
            (account.signer as BusySigner).armed.set(true)
            send(account)
            assertEquals(setOf(friendDm), withTimeout(20_000) { toFriend.await() })
        }

    @Test
    fun aMessageKeepsItsRecipientsWhileTheSignerWorks() = sendWhileCollecting { it.sendNip17PrivateMessage(dmMessageTemplate("hi", listOf(PTag(friendHex)))) }

    @Test
    fun aPrivateNoteKeepsItsRecipientsWhileTheSignerWorks() = sendWhileCollecting { it.sendPrivateNote(TextNoteEvent.build("hi") { add(PTag(friendHex).toTagArray()) }) }

    @Test
    fun aNip04MessageKeepsItsRecipientWhileTheSignerWorks() =
        runBlocking {
            lateinit var control: WeakReference<User>
            val signer = BusySigner(NostrSignerInternal(me)) { collectUntilGone(control) }
            val account = account(signer)
            consumeDmRelaysOf(friend)
            control = consumeDmRelaysOf(stranger)
            val template = EncryptedDmEvent.build(PTag(friendHex), "hi", signer = signer)
            signer.armedToSign.set(true)
            account.sendNip04PrivateMessage(template)
            assertTrue(friendDm in withTimeout(20_000) { toFriend.await() })
        }

    @Test
    fun aMinedMessageKeepsItsRecipientsUntilItsWrapsGoOut() =
        runBlocking {
            val queue = PoWPublishQueue(scope)
            val account = account(NostrSignerInternal(me), queue)
            account.settings.updatePowDifficulty(1)
            PoWCategory.entries.forEach { account.settings.updatePowCategory(it, true) }
            assertEquals(1, account.powDifficultyFor(GiftWrapEvent.KIND))

            // The one worker is busy, so the wraps wait.
            val busy = CompletableDeferred<Unit>()
            queue.enqueueWork(TextNoteEvent.KIND, 1) { busy.await() }

            consumeDmRelaysOf(friend)
            val control = consumeDmRelaysOf(stranger)
            assertNull(account.sendNip17PrivateMessage(dmMessageTemplate("hi", listOf(PTag(friendHex)))) {}, "mining in the background")
            collectUntilGone(control)
            assertTrue(!toFriend.isCompleted)
            busy.complete(Unit)
            assertEquals(setOf(friendDm), withTimeout(20_000) { toFriend.await() })
        }

    @Test
    fun peopleAreLetGoOnceTheBlockEnds() =
        runBlocking {
            val held = consumeDmRelaysOf(friend)
            val control = consumeDmRelaysOf(stranger)
            LocalCache.holding(LocalCache.load(setOf(friendHex))) {
                collectUntilGone(control)
                assertTrue(!held.refersTo(null))
            }
            collectUntilGone(held)
        }

    /** A signer slow enough for a collection to run on its first encryption once [armed], or signature once [armedToSign], as a remote one is. */
    private class BusySigner(
        private val inner: NostrSigner,
        private val meanwhile: () -> Unit,
    ) : NostrSigner(inner.pubKey) {
        val armed = AtomicBoolean()
        val armedToSign = AtomicBoolean()

        override fun isWriteable() = inner.isWriteable()

        override suspend fun <T : Event> sign(
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
        ): T {
            if (armedToSign.getAndSet(false)) meanwhile()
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
        ): String {
            if (armed.getAndSet(false)) meanwhile()
            return inner.nip44Encrypt(plaintext, toPublicKey)
        }

        override suspend fun nip44Decrypt(
            ciphertext: String,
            fromPublicKey: HexKey,
        ) = inner.nip44Decrypt(ciphertext, fromPublicKey)

        override suspend fun decryptZapEvent(event: ZapRequestEvent) = inner.decryptZapEvent(event)

        override suspend fun deriveKey(nonce: HexKey) = inner.deriveKey(nonce)

        override suspend fun signPsbt(psbtHex: String) = inner.signPsbt(psbtHex)

        override fun hasForegroundSupport() = inner.hasForegroundSupport()
    }
}
