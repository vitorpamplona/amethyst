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

import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17DmSender
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17SendPort
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.dmMessageTemplate
import com.vitorpamplona.amethyst.commons.drafts.actions.DraftTemplates
import com.vitorpamplona.amethyst.commons.notices.NoteActionNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.NostrSignerWithClientTag
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SecretKeyGuardTest {
    private val me = KeyPair()
    private val local = NostrSignerInternal(me)
    private val nsec = KeyPair().privKey!!.toNsec()

    /** Counts what reaches the real signer. Not local, so it stands for a bunker too. */
    private class Recording(
        private val real: NostrSignerInternal,
    ) : NostrSigner(real.pubKey) {
        var signed = 0
        var encrypted = 0

        override fun isWriteable() = true

        override suspend fun <T : Event> sign(
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
        ): T {
            signed++
            return real.sign(createdAt, kind, tags, content)
        }

        override suspend fun nip04Encrypt(
            plaintext: String,
            toPublicKey: HexKey,
        ): String {
            encrypted++
            return real.nip04Encrypt(plaintext, toPublicKey)
        }

        override suspend fun nip04Decrypt(
            ciphertext: String,
            fromPublicKey: HexKey,
        ) = real.nip04Decrypt(ciphertext, fromPublicKey)

        override suspend fun nip44Encrypt(
            plaintext: String,
            toPublicKey: HexKey,
        ): String {
            encrypted++
            return real.nip44Encrypt(plaintext, toPublicKey)
        }

        override suspend fun nip44Decrypt(
            ciphertext: String,
            fromPublicKey: HexKey,
        ) = real.nip44Decrypt(ciphertext, fromPublicKey)

        override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent = real.decryptZapEvent(event)

        override suspend fun deriveKey(nonce: HexKey) = real.deriveKey(nonce)

        override suspend fun signPsbt(psbtHex: String) = real.signPsbt(psbtHex)

        override fun hasForegroundSupport() = false
    }

    private fun assertRefused(error: UserNoticeException) {
        assertEquals(NoteActionNotice.ContainsSecretKey, error.notice)
        assertFalse(error.toString().contains("nsec1", ignoreCase = true), "the key must not reach a log")
    }

    // -- detection

    @Test
    fun `a real nsec is found anywhere in a text`() {
        listOf(
            nsec,
            "my key is $nsec don't tell",
            "first line\nsecond ($nsec), third",
            "nostr:$nsec",
            "key:$nsec.",
            "xyz${nsec}abc",
            nsec.uppercase(),
            nsec.replaceFirstChar { it.uppercase() },
            "NOSTR:${nsec.uppercase()}!",
            "nsec1... is what $nsec looks like",
            "nsec1$nsec",
        ).forEachIndexed { i, text -> assertTrue(containsSecretKey(text), "case $i") }
    }

    @Test
    fun `placeholders, broken keys and other references are not secret keys`() {
        val mistyped = nsec.dropLast(1) + if (nsec.last() == 'q') 'p' else 'q'
        listOf(
            "",
            "nsec1",
            "Paste your nsec1... here",
            "nsec1" + "x".repeat(58),
            nsec.dropLast(1),
            mistyped,
            "ncryptsec1" + nsec.removePrefix("nsec1"),
            me.pubKey.toNpub(),
            KeyPair().privKey!!.toHexKey(),
        ).forEachIndexed { i, text -> assertFalse(containsSecretKey(text), "case $i") }
    }

    @Test
    fun `the account's own key is caught in hex, but only that one`() {
        val own = me.privKey!!.toHexKey()
        val signer = NostrSignerWithClientTag(SecretKeyGuardSigner(local), "Amethyst")

        assertTrue(signer.leaksSecretKey("hex: $own!"))
        assertTrue(signer.leaksSecretKey(own.uppercase()))
        assertFalse(signer.leaksSecretKey("event ${KeyPair().privKey!!.toHexKey()}"))
        assertFalse(signer.leaksSecretKey(me.pubKey.toHexKey()))
        assertFalse(Recording(local).leaksSecretKey(own), "a remote signer's key is not here to compare")
    }

    // -- the account signer

    @Test
    fun `an event with a key in its content or tags never reaches the signer`() =
        runTest {
            val bunker = Recording(local)
            val guard = NostrSignerWithClientTag(SecretKeyGuardSigner(bunker), "Amethyst")

            assertRefused(assertFailsWith { guard.sign<Event>(1, TextNoteEvent.KIND, emptyArray(), "oops $nsec") })
            assertRefused(assertFailsWith { guard.sign<Event>(1, TextNoteEvent.KIND, arrayOf(arrayOf("subject", nsec)), "hi") })
            assertRefused(assertFailsWith { guard.sign<Event>(1, MetadataEvent.KIND, emptyArray(), "{\"about\":\"$nsec\"}") })
            assertEquals(0, bunker.signed)

            guard.sign<Event>(1, TextNoteEvent.KIND, emptyArray(), "hi, never share your nsec1...")
            assertEquals(1, bunker.signed)
        }

    @Test
    fun `a repost of someone else's leak is not the user's text`() =
        runTest {
            val bunker = Recording(local)
            SecretKeyGuardSigner(bunker).sign<Event>(1, RepostEvent.KIND, emptyArray(), "{\"content\":\"$nsec\"}")
            assertEquals(1, bunker.signed)
        }

    @Test
    fun `app data that stores keys is still encrypted`() =
        runTest {
            val guard = SecretKeyGuardSigner(local)
            assertEquals(nsec, guard.nip44Decrypt(guard.nip44Encrypt(nsec, guard.pubKey), guard.pubKey))
            assertEquals(nsec, guard.nip04Decrypt(guard.nip04Encrypt(nsec, guard.pubKey), guard.pubKey))
        }

    @Test
    fun `the local key is still found through the guard`() {
        val signer = NostrSignerWithClientTag(SecretKeyGuardSigner(local), "Amethyst")
        assertSame(local, signer.innermostSigner())
        assertContentEquals(me.privKey, signer.localPrivKeyOrNull())
    }

    // -- texts that are encrypted before they are signed

    @Test
    fun `a draft with a key is not even encrypted`() =
        runTest {
            val bunker = Recording(local)
            assertRefused(assertFailsWith { DraftTemplates.wrap("tag", TextNoteEvent.build("wip $nsec"), bunker) })
            assertEquals(0, bunker.encrypted + bunker.signed)
        }

    @Test
    fun `a direct message with a key is not sealed`() =
        runTest {
            val bunker = Recording(local)
            var delivered: NIP17Factory.Result? = null
            val port =
                object : Nip17SendPort {
                    override val signer = bunker

                    override suspend fun deliver(result: NIP17Factory.Result) {
                        delivered = result
                    }
                }
            val template = dmMessageTemplate(message = "here: $nsec", room = listOf(PTag(KeyPair().pubKey.toHexKey())))
            assertRefused(assertFailsWith { Nip17DmSender(port).sendMessage(template) })
            assertNull(delivered)
            assertEquals(0, bunker.encrypted + bunker.signed)
        }
}
