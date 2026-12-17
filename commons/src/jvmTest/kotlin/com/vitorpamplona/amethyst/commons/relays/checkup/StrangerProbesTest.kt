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
package com.vitorpamplona.amethyst.commons.relays.checkup

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The DM inbox's stranger probe is a kind 1059 the user's own app downloads. It must be dropped
 * there without a word to the user's signer: a NIP-46 bunker or a NIP-55 app would otherwise get
 * a decrypt request (or a prompt) per Checkup run.
 */
class StrangerProbesTest {
    /** A signer that records every call and answers none. */
    private class CountingSigner(
        pubKey: HexKey,
    ) : NostrSigner(pubKey) {
        var calls = 0

        private fun refuse(): Nothing {
            calls++
            throw IllegalStateException("the probe must not reach the signer")
        }

        override fun isWriteable() = true

        override suspend fun <T : Event> sign(
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
        ): T = refuse()

        override suspend fun nip04Encrypt(
            plaintext: String,
            toPublicKey: HexKey,
        ): String = refuse()

        override suspend fun nip04Decrypt(
            ciphertext: String,
            fromPublicKey: HexKey,
        ): String = refuse()

        override suspend fun nip44Encrypt(
            plaintext: String,
            toPublicKey: HexKey,
        ): String = refuse()

        override suspend fun nip44Decrypt(
            ciphertext: String,
            fromPublicKey: HexKey,
        ): String = refuse()

        override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent = refuse()

        override suspend fun deriveKey(nonce: HexKey): HexKey = refuse()

        override suspend fun signPsbt(psbtHex: String): String = refuse()

        override fun hasForegroundSupport() = false
    }

    @Test
    fun strangerGiftWrapNeverReachesTheRecipientsSigner() =
        runBlocking {
            val me = CountingSigner(NostrSignerInternal(KeyPair()).pubKey)
            val wrap = NostrSignerInternal(KeyPair()).sign(StrangerProbes.giftWrap(me.pubKey, createdAt = 1_000))

            assertTrue(wrap is GiftWrapEvent)
            assertEquals(me.pubKey, wrap.recipientPubKey())
            assertEquals("", wrap.content)
            assertEquals(1_000 + StrangerProbes.GIFT_WRAP_EXPIRATION_SECONDS, wrap.expiration())

            // What GiftWrapEventHandler and unwrapToNote call: it fails, without asking the signer.
            assertNull(wrap.unwrapOrNull(me))
            assertEquals(0, me.calls)
        }

    @Test
    fun strangerLikesTheUsersProfileAndExpires() =
        runBlocking {
            val user = NostrSignerInternal(KeyPair())
            val profile = user.sign(MetadataEvent.newUser(name = "alice", createdAt = 900))
            val event = NostrSignerInternal(KeyPair()).sign(StrangerProbes.reaction(user.pubKey, profile, createdAt = 1_000))
            assertEquals(ReactionEvent.KIND, event.kind, "a real reaction, not a made-up kind")
            assertEquals(ReactionEvent.LIKE, event.content)
            assertTrue(event.tags.any { it.size >= 2 && it[0] == "p" && it[1] == user.pubKey })
            assertTrue(event.tags.any { it.size >= 2 && it[0] == "e" && it[1] == profile.id }, "it likes the profile, no note")
            assertEquals(1_000 + StrangerProbes.REACTION_EXPIRATION_SECONDS, event.expiration())

            // Someone else's event, or none, is not liked: the reaction only tags the user.
            val bare = NostrSignerInternal(KeyPair()).sign(StrangerProbes.reaction(user.pubKey, null, createdAt = 1_000))
            assertEquals(ReactionEvent.KIND, bare.kind)
            assertTrue(bare.tags.none { it.isNotEmpty() && it[0] == "e" })
        }
}
