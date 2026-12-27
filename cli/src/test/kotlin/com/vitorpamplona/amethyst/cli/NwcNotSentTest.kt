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

import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PassThroughPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import java.net.URLEncoder
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `nwc pay` through [CliNwcTransport] when the request reaches no wallet: a wallet relay the
 * account cannot dial, or one that refuses the request (`OK false`). Nothing can pay, so it is
 * `relay_unreachable` ("nothing was paid", safe to retry), never a `timeout` that may still pay.
 */
class NwcNotSentTest {
    private val received = CopyOnWriteArrayList<String>()

    /** Refuses every event, as a relay that does not carry NWC would, and keeps their ids. */
    private inner class RefuseAll : PassThroughPolicy() {
        override fun accept(cmd: EventCmd): PolicyResult<EventCmd> {
            received.add(cmd.event.id)
            return PolicyResult.Rejected("blocked: no wallet traffic here")
        }
    }

    private val wallet = KeyPair().pubKey.toHexKey()
    private val secret = KeyPair().privKey!!.toHexKey()
    private lateinit var engine: RelayEngine
    private lateinit var relay: KtorRelay

    private companion object {
        /** 1 sat, made up: the payment hash is 0x01 repeated, the signature is empty, and it outlives this test. */
        const val INVOICE = "lnbc10n1p54twgqpp5qyqszqgpqyqszqgpqyqszqgpqyqszqgpqyqszqgpqyqszqgpqyqsdq8w3jhxaqsp5qgpqyqszqgpqyqszqgpqyqszqgpqyqszqgpqyqszqgpqyqszqgpqxq8sqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqj576h"
    }

    @BeforeTest
    fun setup() {
        engine = RelayEngine(url = "ws://127.0.0.1:7783/".normalizeRelayUrl(), policyBuilder = { RefuseAll() })
        relay = KtorRelay(engine, host = "127.0.0.1", port = 0).start()
    }

    @AfterTest
    fun teardown() {
        relay.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
        engine.close()
    }

    private fun run(vararg argv: String) = amy("--json", "--secret-backend", "plaintext", "--account", "T", *argv)

    /** Stores a wallet on [relay], runs [setup], pays, and returns the error's detail. */
    private fun payFails(vararg setup: Array<String>): String =
        withSharedAmyHome {
            assertEquals(0, run("init").exit)
            setup.forEach { argv -> run(*argv).also { assertEquals(0, it.exit, it.stdout + it.stderr) } }
            val uri = "nostr+walletconnect://$wallet?relay=${URLEncoder.encode(relay.url, Charsets.UTF_8)}&secret=$secret"
            assertEquals(0, run("nwc", "add", uri).exit)
            val r = run("nwc", "pay", INVOICE, "--timeout", "5")
            assertEquals(1, r.exit, r.stdout + r.stderr)
            val error =
                JsonNode.parse(
                    r.stderr
                        .trim()
                        .lines()
                        .last(),
                )
            assertEquals("relay_unreachable", error["error"].asText(), r.stderr)
            assertTrue("nothing was paid" in error["detail"].asText(), r.stderr)
            assertFalse("Exception" in r.stdout + r.stderr, r.stderr)
            error["detail"].asText()
        }

    @Test
    fun aRelayThatRefusesTheRequestIsNotSent() {
        val detail = payFails()
        assertTrue("did not take the request: blocked: no wallet traffic here" in detail, detail)
    }

    /** A wallet sent the same request twice pays one and refuses the other, and either answer may win. */
    @Test
    fun aRequestGoesOutOnce() {
        repeat(25) { payFails() }
        assertEquals(25, received.size, "a request was sent more than once")
        assertEquals(25, received.toSet().size)
    }

    @Test
    fun aBlockedWalletRelayIsNotSent() {
        val detail = payFails(arrayOf("relay", "blocked", "add", relay.url))
        assertTrue("blocked or not dialable" in detail, detail)
    }
}
