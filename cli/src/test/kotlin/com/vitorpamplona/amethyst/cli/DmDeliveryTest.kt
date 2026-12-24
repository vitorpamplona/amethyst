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

import com.vitorpamplona.amethyst.cli.commands.DmCommands
import com.vitorpamplona.amethyst.cli.secrets.SecretStore
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `dm send / react / delete`: a send no relay took fails, and a DM to act on is looked up locally first. */
class DmDeliveryTest {
    private val a = RelayUrlNormalizer.normalizeOrNull("wss://a.example.com")!!
    private val b = RelayUrlNormalizer.normalizeOrNull("wss://b.example.com")!!

    private fun delivery(vararg acks: Map<NormalizedRelayUrl, PublishResult>) =
        DmCommands.Delivery(
            mapOf("event_id" to "e".repeat(64), "kind" to 14, "recipients" to acks.indices.map { mapOf("pubkey" to "p$it") }),
            acks.toList(),
        )

    /** Runs [block] under `--json` with stderr captured. */
    private fun <T> captured(block: () -> T): Pair<T, String> {
        val err = ByteArrayOutputStream()
        val prev = System.err
        Output.mode = Output.Mode.JSON
        System.setErr(PrintStream(err, true, Charsets.UTF_8))
        return try {
            block() to err.toString(Charsets.UTF_8)
        } finally {
            System.setErr(prev)
            Output.mode = Output.Mode.TEXT
        }
    }

    private fun refused() = PublishResult(false, "blocked: no DMs here")

    private fun silent() = PublishResult(false, PublishResult.NO_RESPONSE)

    @Test
    fun everyWrapRefusedEverywhereIsRejected() {
        val (exit, err) = captured { delivery(mapOf(a to refused(), b to refused()), mapOf(a to refused())).guard() }
        assertEquals(1, exit)
        val json = JsonNode.parse(err.trim().lines().last())
        assertEquals("rejected", json["error"].asText())
        assertEquals(2, json["recipients"].size(), "each recipient is still reported: $err")
    }

    @Test
    fun noRelayAnsweringIsATimeout() {
        val (exit, _) = captured { delivery(mapOf(a to silent()), mapOf(b to PublishResult(false, PublishResult.CANNOT_CONNECT_PREFIX + "refused"))).guard() }
        assertEquals(124, exit)
    }

    @Test
    fun aRefusalAtARelayThatWasSilentForAnotherWrapIsStillARejection() {
        val (exit, err) = captured { delivery(mapOf(a to silent()), mapOf(a to refused())).guard() }
        assertEquals(1, exit, err)
    }

    @Test
    fun oneAcceptedWrapIsASend() {
        val (exit, err) = captured { delivery(mapOf(a to refused()), mapOf(b to PublishResult(true, ""))).guard() }
        assertNull(exit)
        assertEquals("", err)
    }

    @Test
    fun aStoredWrapIsFoundWithoutAskingARelay() {
        val me = KeyPair()
        // NIP-59: the seal is signed by the rumor's author, or the unwrap discards it.
        val sender = KeyPair()
        val rumor = NostrSignerSync(sender).sign(TextNoteEvent.build("psst"))
        val wrap =
            runBlocking {
                val seal = SealEvent.create(event = rumor, encryptTo = me.pubKey.toHexKey(), signer = NostrSignerInternal(sender))
                GiftWrapEvent.create(event = seal, recipientPubKey = me.pubKey.toHexKey())
            }
        withSharedAmyHome { home ->
            val init = amy("--secret-backend", "plaintext", "--account", "me", "init", "--nsec", me.privKey!!.toNsec())
            assertEquals(0, init.exit, init.stderr)
            val previous = System.getProperty("amy.home")
            System.setProperty("amy.home", home.absolutePath)
            try {
                Context.open(DataDir.resolve("me", SecretStore.from("plaintext", null))).use { ctx ->
                    runBlocking {
                        assertTrue(ctx.verifyAndStore(wrap))
                        val start = System.currentTimeMillis()
                        // No relay holds this wrap: only the store can answer, and at once.
                        val found = DmCommands.findRumor(ctx, rumor.id, timeoutSecs = 3)
                        assertEquals(rumor.id, found?.id)
                        assertTrue(System.currentTimeMillis() - start < 2_000, "took ${System.currentTimeMillis() - start} ms: it asked the relays")
                    }
                }
            } finally {
                if (previous == null) System.clearProperty("amy.home") else System.setProperty("amy.home", previous)
            }
        }
    }
}
