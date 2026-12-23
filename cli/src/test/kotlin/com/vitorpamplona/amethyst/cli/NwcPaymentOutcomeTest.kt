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

import com.vitorpamplona.amethyst.cli.commands.NwcCommands
import com.vitorpamplona.amethyst.cli.commands.ZapCommand
import com.vitorpamplona.amethyst.commons.model.NwcReply
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcWalletEntryNorm
import com.vitorpamplona.amethyst.commons.service.nwc.NwcNotSentException
import com.vitorpamplona.amethyst.commons.service.nwc.NwcTransport
import com.vitorpamplona.amethyst.commons.service.nwc.NwcWalletService
import com.vitorpamplona.amethyst.commons.service.zaps.Bolt12ZapSender
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * What amy tells an agent about a payment it cannot confirm: only a result that says the money
 * moved reports `paid: true`, and only one that may still settle says `pay_unconfirmed`. An agent
 * retries everything else, so a request that never left must not read as "may still pay".
 */
class NwcPaymentOutcomeTest {
    private val wallet =
        NwcWalletEntryNorm(
            "w",
            "wallet",
            Nip47WalletConnect.Nip47URINorm(KeyPair().pubKey.toHexKey(), RelayUrlNormalizer.normalizeOrNull("wss://wallet.example.com")!!, KeyPair().privKey!!.toHexKey()),
        )

    private fun transport(send: () -> NwcReply) =
        object : NwcTransport {
            override suspend fun send(
                wallet: Nip47WalletConnect.Nip47URINorm,
                request: Request,
            ): NwcReply = send()
        }

    @Test
    fun aRequestThatReachedNoRelayIsNotSentAndNotUnconfirmed() =
        runBlocking {
            val fields = NwcCommands.settleFields(NwcWalletService(transport { throw NwcNotSentException("the wallet's relay is blocked") }), wallet, "lnbc1")
            assertEquals(false, fields["paid"])
            assertFalse("pay_unconfirmed" in fields, fields.toString())
            assertTrue((fields["pay_error"] as String).contains("not sent"), fields.toString())
        }

    @Test
    fun aTimeoutIsUnconfirmed() =
        runBlocking {
            val fields = NwcCommands.settleFields(NwcWalletService(transport { NwcReply.TimedOut }), wallet, "lnbc1")
            assertEquals(false, fields["paid"])
            assertEquals(true, fields["pay_unconfirmed"])
        }

    @Test
    fun anUnreadableBolt12ReplyIsUnconfirmedNotPaid() {
        val result = ZapCommand.bolt12Result(Bolt12ZapSender.Outcome.Unconfirmed, mapOf("rail" to "bolt12"))
        assertNotEquals(true, result.fields["paid"], result.fields.toString())
        assertEquals(true, result.fields["pay_unconfirmed"])
        assertFalse(result.retry, "a payment that may have gone through is never sent again")
    }

    @Test
    fun aBolt12PaymentWithoutAProofIsStillPaid() {
        val result = ZapCommand.bolt12Result(Bolt12ZapSender.Outcome.PaidNoReceipt, emptyMap())
        assertEquals(true, result.fields["paid"])
        assertFalse(result.retry)
    }
}
