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
package com.vitorpamplona.amethyst.commons.model.privateChats

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.amethyst.commons.relayClient.chatDelivery.ChatSendState
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.ClientTag
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.NostrSignerWithClientTag
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * A NIP-17 message is in its room, marked sending, before the signer answers, and the copy that
 * comes back in the self-wrap lands on that same bubble: the rumor shown is the rumor wrapped. With
 * a remote signer the seals and wraps take seconds; the message itself is never signed.
 */
class OwnDmEchoTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val me = KeyPair()
    private val friend = KeyPair()
    private val client = MuteSetScreenHarness.RecordingClient(scope = scope)

    @AfterTest
    fun tearDown() = scope.cancel()

    @Test
    fun theMessageShowsBeforeTheSignerAnswersAndStaysOneBubble() =
        runBlocking<Unit> {
            val signer = GatedSigner(NostrSignerInternal(me))
            val account = testAccount(AccountSettings(me), signer, client, scope)
            val template = ChatMessageEvent.build("hi", listOf(PTag(friend.pubKey.toHexKey())))
            val expectedId = RumorAssembler.assembleRumor(signer, template).id
            val room = account.chatroomList.getOrCreatePrivateChatroom(ChatroomKey(persistentSetOf(friend.pubKey.toHexKey())))

            val send = scope.async { account.sendNip17PrivateMessage(template) {} }
            val echo = awaitSingleMessage(room)
            assertEquals(expectedId, echo.idHex)
            assertNotNull(echo.event, "the bubble has its text before anything is signed")
            assertEquals(ChatSendState.SENDING, account.chatDeliveryTracker.currentFor(expectedId)?.sendState)

            signer.gate.complete(Unit)
            withTimeout(30_000) { send.await() }

            assertSame(echo, room.messages.single(), "the self-wrap's copy is the same bubble")
            assertEquals(ChatSendState.SENT, account.chatDeliveryTracker.currentFor(expectedId)?.sendState)
            assertFalse(ChatMessageEvent.KIND in signer.signedKinds, "the rumor travels unsigned: no signer call for it")
        }

    @Test
    fun theClientTagTheSignerStampsIsInTheBubblesId() =
        runBlocking<Unit> {
            val gated = GatedSigner(NostrSignerInternal(me))
            val signer = NostrSignerWithClientTag(gated, "Amethyst")
            val account = testAccount(AccountSettings(me), signer, client, scope)
            val template = ChatMessageEvent.build("hi", listOf(PTag(friend.pubKey.toHexKey())))
            val room = account.chatroomList.getOrCreatePrivateChatroom(ChatroomKey(persistentSetOf(friend.pubKey.toHexKey())))

            val send = scope.async { account.sendNip17PrivateMessage(template) {} }
            val echo = awaitSingleMessage(room)
            assertTrue(echo.event!!.tags.any { it.firstOrNull() == ClientTag.TAG_NAME }, "the bubble carries the client tag")

            gated.gate.complete(Unit)
            withTimeout(30_000) { send.await() }

            assertSame(echo, room.messages.single(), "the self-wrap's copy, client tag and all, is the same bubble")
            assertEquals(ChatSendState.SENT, account.chatDeliveryTracker.currentFor(echo.idHex)?.sendState)
        }

    @Test
    fun aRefusedSignatureLeavesTheBubbleFailedWithARetry() =
        runBlocking<Unit> {
            val signer = GatedSigner(NostrSignerInternal(me), refuse = true)
            val account = testAccount(AccountSettings(me), signer, client, scope)
            val template = ChatMessageEvent.build("hi", listOf(PTag(friend.pubKey.toHexKey())))
            val room = account.chatroomList.getOrCreatePrivateChatroom(ChatroomKey(persistentSetOf(friend.pubKey.toHexKey())))

            val send = scope.async { runCatching { account.sendNip17PrivateMessage(template) {} } }
            val echo = awaitSingleMessage(room)
            signer.gate.complete(Unit)

            assertIs<SignerExceptions.ManuallyUnauthorizedException>(withTimeout(30_000) { send.await() }.exceptionOrNull())
            assertSame(echo, room.messages.single(), "the text stays on screen")
            assertEquals(ChatSendState.FAILED, account.chatDeliveryTracker.currentFor(echo.idHex)?.sendState)
            assertNotNull(account.chatDeliveryTracker.retryFor(echo.idHex))
        }

    private suspend fun awaitSingleMessage(room: Chatroom) =
        withTimeout(30_000) {
            while (room.messages.isEmpty()) delay(5)
            room.messages.single()
        }

    /** Holds the seals' signatures until [gate] opens, then signs them or refuses. */
    private class GatedSigner(
        private val inner: NostrSignerInternal,
        private val refuse: Boolean = false,
    ) : NostrSigner(inner.pubKey) {
        val gate = CompletableDeferred<Unit>()
        val signedKinds = mutableSetOf<Int>()

        override fun isWriteable() = true

        override suspend fun <T : Event> sign(
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
        ): T {
            synchronized(signedKinds) { signedKinds += kind }
            if (kind == SealEvent.KIND) {
                gate.await()
                if (refuse) throw SignerExceptions.ManuallyUnauthorizedException("The signer said no")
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
