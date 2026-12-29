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
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.EventHasher
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip19Bech32.bech32.bechToBytes
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.NostrSignerWithClientTag
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Quartz unwraps without checking what the wrap held, so `amy gift unwrap` says whether the seal
 * verifies, prints the event either way, and fails when it does not.
 */
class GiftUnwrapVerifiedTest {
    private val me = KeyPair()
    private val sender = NostrSignerInternal(KeyPair())
    private val inner = NostrSignerSync(KeyPair()).sign(TextNoteEvent.build("psst"))

    private fun unwrap(
        wrap: GiftWrapEvent,
        exit: Int = 0,
        vararg flags: String,
    ): JsonNode =
        withSharedAmyHome {
            val init = amy("--secret-backend", "plaintext", "--account", "me", "init", "--nsec", me.privKey!!.toNsec())
            assertEquals(0, init.exit, init.stderr)
            val r = amy("--json", "gift", "unwrap", wrap.toJson(), *flags)
            assertEquals(exit, r.exit, r.stderr)
            JsonNode.parse(r.stdoutLines.single())
        }

    private fun wrapOf(seal: SealEvent) = runBlocking { GiftWrapEvent.create(event = seal, recipientPubKey = me.pubKey.toHexKey()) }

    @Test
    fun aSoundSealVerifies() {
        val seal = runBlocking { SealEvent.create(event = inner, encryptTo = me.pubKey.toHexKey(), signer = sender) }
        val out = unwrap(wrapOf(seal))
        assertEquals("true", out["verified"].element.toString())
        assertEquals("psst", out["event"]["content"].element.toString().trim('"'))
    }

    @Test
    fun aSealWithABadSignatureIsPrintedButNotVerified() {
        val seal = runBlocking { SealEvent.create(event = inner, encryptTo = me.pubKey.toHexKey(), signer = sender) }
        val forged = SealEvent(seal.id, seal.pubKey, seal.createdAt, seal.tags, seal.content, "00".repeat(64))
        val out = unwrap(wrapOf(forged), exit = 1)
        assertEquals("false", out["verified"].element.toString())
        assertEquals("psst", out["event"]["content"].element.toString().trim('"'), "printed anyway")
        assertEquals("false", unwrap(wrapOf(forged), exit = 0, "--allow-unverified")["verified"].element.toString())
    }

    /** The recipient learns the message, not the app that sealed it, and gets an event whose id is its own hash. */
    @Test
    fun whatAmyWrapsComesOutWhole() =
        withSharedAmyHome {
            val mine = initAccount()
            val wrapped = amyJson("gift", "wrap", "--to", mine["npub"].asText(), """{"kind":14,"content":"psst","tags":[["subject","s"]]}""")
            val wrap = Event.fromJson(wrapped["event"].toString()) as GiftWrapEvent
            val signer = NostrSignerInternal(KeyPair(privKey = mine["nsec"].asText().bechToBytes()))
            val seal = runBlocking { wrap.unwrapThrowing(signer) }
            assertEquals(0, seal.tags.size, "no client tag on the seal")

            val out = amyJson("gift", "unwrap", wrapped.toString())["event"]
            assertEquals("subject", out["tags"][0][0].asText())
            val rumor = Event.fromJson(out.toString())
            assertEquals(EventHasher.hashId(rumor.pubKey, rumor.createdAt, rumor.kind, rumor.tags, rumor.content), rumor.id)
            assertEquals(mine["hex"].asText(), rumor.pubKey)
        }

    /** A seal's own tags are not in the hash of the event it holds. */
    @Test
    fun aSealsTagsStayOnTheSeal() {
        val seal = runBlocking { SealEvent.create(event = inner, encryptTo = me.pubKey.toHexKey(), signer = NostrSignerWithClientTag(sender, "App")) }
        val rumor = Event.fromJson(unwrap(wrapOf(seal))["event"].toString())
        assertEquals(EventHasher.hashId(rumor.pubKey, rumor.createdAt, rumor.kind, rumor.tags, rumor.content), rumor.id)
    }
}
