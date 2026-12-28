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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** A gift wrap is opened once, by the signer once, also across amy runs with a bunker. */
class OpenedWrapsTest {
    private val dir = createTempDirectory("amy-wraps").toFile()
    private val file = dir.resolve("opened-wraps")
    private val friend = NostrSignerInternal(KeyPair())
    private val me = CountingSigner(NostrSignerInternal(KeyPair()))
    private val key = ByteArray(32) { 7 }

    @AfterTest
    fun cleanup() {
        dir.deleteRecursively()
    }

    private class CountingSigner(
        private val inner: NostrSigner,
    ) : NostrSigner(inner.pubKey) {
        val decryptions = AtomicInteger()
        var down = false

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
            decryptions.incrementAndGet()
            check(!down) { "the signer is away" }
            return inner.nip44Decrypt(ciphertext, fromPublicKey)
        }

        override suspend fun decryptZapEvent(event: ZapRequestEvent) = inner.decryptZapEvent(event)

        override suspend fun deriveKey(nonce: HexKey) = inner.deriveKey(nonce)

        override suspend fun signPsbt(psbtHex: String) = inner.signPsbt(psbtHex)

        override fun hasForegroundSupport() = inner.hasForegroundSupport()
    }

    private val rumor = RumorAssembler.assembleRumor(friend.pubKey, TextNoteEvent.build("only for you") {})

    private suspend fun wrap(inner: Event) = GiftWrapEvent.create(event = inner, recipientPubKey = me.pubKey)

    private suspend fun wrapped() = wrap(SealEvent.create(event = rumor, encryptTo = me.pubKey, signer = friend))

    @Test
    fun theNextRunAsksTheSignerNothing() =
        runBlocking {
            val wrap = wrapped()
            assertEquals(rumor.toJson(), OpenedWraps(me, file, key).open(wrap)?.toJson())
            assertEquals(2, me.decryptions.get())
            val again = OpenedWraps(me, file, key).open(wrap)
            assertEquals(rumor.toJson(), again?.toJson())
            assertEquals(2, me.decryptions.get())
            assertFalse("only for you" in file.readText())
        }

    @Test
    fun aLocalKeyWritesNothing() =
        runBlocking {
            val opened = OpenedWraps(me)
            val wrap = wrapped()
            opened.open(wrap)
            opened.open(wrap)
            assertEquals(2, me.decryptions.get())
            assertEquals(0, dir.list()?.size)
        }

    @Test
    fun aWrapWithoutASealIsAskedOnceAndASilentSignerAgain() =
        runBlocking {
            val bare = wrap(friend.sign(TextNoteEvent.build("no seal") {}))
            assertNull(OpenedWraps(me, file, key).open(bare))
            assertNull(OpenedWraps(me, file, key).open(bare))
            assertEquals(1, me.decryptions.get())

            val wrap = wrapped()
            me.down = true
            assertNull(OpenedWraps(me, file, key).open(wrap))
            me.down = false
            assertEquals(rumor.id, OpenedWraps(me, file, key).open(wrap)?.id)
        }

    @Test
    fun anotherLoginReadsNothingAndGoneWrapsAreForgotten() =
        runBlocking {
            val wrap = wrapped()
            val other = wrapped()
            OpenedWraps(me, file, key).open(listOf(wrap, other))
            assertEquals(rumor.id, OpenedWraps(me, file, ByteArray(32) { 8 }).open(wrap)?.id)
            assertEquals(6, me.decryptions.get())

            OpenedWraps(me, file, key).retain(setOf(wrap.id))
            assertEquals(listOf(wrap.id), file.readLines().map { it.substringBefore(' ') })
        }

    @Test
    fun aForgedIdIsNotKept() =
        runBlocking {
            val wrap = wrapped()
            val forged = GiftWrapEvent("0".repeat(64), wrap.pubKey, wrap.createdAt, wrap.tags, wrap.content, wrap.sig)
            assertNull(OpenedWraps(me, file, key).open(forged))
            assertFalse(file.exists())
        }
}
