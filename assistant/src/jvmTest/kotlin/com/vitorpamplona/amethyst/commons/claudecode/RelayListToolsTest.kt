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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEvent
import com.vitorpamplona.quartz.nip51Lists.encryption.PrivateTagsInContent
import com.vitorpamplona.quartz.nip51Lists.relayLists.BlockedRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.BroadcastRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.tags.RelayTag
import com.vitorpamplona.quartz.nip51Lists.relayLists.tags.relays
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The assistant's relay changes save the whole list: they must not drop the private relays of a
 * list the signer had not decrypted when the app last read it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RelayListToolsTest {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val keyPair = KeyPair()
    private val signer = SlowToTrustSigner(NostrSignerInternal(keyPair))
    private val account = testAccount(signer, EmptyNostrClient(), scope, keyPair = keyPair)

    private val shown = RelayUrlNormalizer.normalize("wss://shown.example.com")
    private val hidden = RelayUrlNormalizer.normalize("wss://hidden.example.com")
    private val fresh = RelayUrlNormalizer.normalize("wss://fresh.example.com")

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    private suspend fun ask(
        tool: String,
        list: String,
        relay: String,
    ) = ConfigToolServer(testViewModel(account, scope)).call(tool, Json.parseToJsonElement("""{"list":"$list","relay":"$relay"}""").jsonObject)

    private fun current(kind: Int) = LocalCache.getAddressableNoteIfExists(Address(kind, signer.pubKey, ""))?.event as PrivateTagArrayEvent

    private suspend fun saved(kind: Int) = current(kind).let { it.tags.relays() + it.decrypt(signer).relays() }.toSet()

    /** A list of [kind] with [shown] in the open and [hidden] in private, which the app failed to read. */
    private suspend fun seedUnread(
        kind: Int,
        seen: () -> Set<Any>,
    ) {
        val content = PrivateTagsInContent.encryptNip44(arrayOf(RelayTag.assemble(hidden)), signer)
        val event: Event = signer.sign(1_700_000_000, kind, arrayOf(RelayTag.assemble(shown)), content)
        signer.refuses = true
        LocalCache.justConsumeMyOwnEvent(event)
        withTimeout(10_000) { while (seen() != setOf(shown)) delay(10) }
    }

    @Test
    fun removingARelayKeepsTheOnesNotDecryptedYet() =
        runBlocking {
            seedUnread(BroadcastRelayListEvent.KIND) { account.broadcastRelayList.flow.value }
            signer.refuses = false
            val result = ask(ConfigToolServer.REMOVE_RELAY, "broadcast", shown.url)
            assertFalse(result.isError, result.text)
            assertEquals(setOf(hidden), saved(BroadcastRelayListEvent.KIND))
        }

    @Test
    fun blockingARelayKeepsTheOnesNotDecryptedYet() =
        runBlocking {
            seedUnread(BlockedRelayListEvent.KIND) { account.blockedRelayList.flow.value }
            signer.refuses = false
            val result = ask(ConfigToolServer.ADD_RELAY, "blocked", fresh.url)
            assertFalse(result.isError, result.text)
            assertEquals(setOf(shown, hidden, fresh), saved(BlockedRelayListEvent.KIND))
        }

    @Test
    fun aListTheSignerWillNotDecryptIsLeftAlone() =
        runBlocking {
            seedUnread(BroadcastRelayListEvent.KIND) { account.broadcastRelayList.flow.value }
            val before = current(BroadcastRelayListEvent.KIND).id
            val result = ask(ConfigToolServer.REMOVE_RELAY, "broadcast", shown.url)
            assertTrue(result.isError)
            assertTrue("The list is unchanged" in result.text, result.text)
            assertEquals(before, current(BroadcastRelayListEvent.KIND).id)
        }
}

/** Refuses to decrypt while [refuses], as a remote signer the user has not approved yet does. */
private class SlowToTrustSigner(
    private val inner: NostrSignerInternal,
) : NostrSigner(inner.pubKey) {
    @Volatile var refuses = false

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
    ) = inner.nip04Decrypt(ciphertext, fromPublicKey)

    override suspend fun nip44Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ) = inner.nip44Encrypt(plaintext, toPublicKey)

    override suspend fun nip44Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String {
        if (refuses) throw SignerExceptions.TimedOutException("no answer")
        return inner.nip44Decrypt(ciphertext, fromPublicKey)
    }

    override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent = inner.decryptZapEvent(event)

    override suspend fun deriveKey(nonce: HexKey) = inner.deriveKey(nonce)

    override suspend fun signPsbt(psbtHex: String) = inner.signPsbt(psbtHex)

    override fun hasForegroundSupport() = false
}
