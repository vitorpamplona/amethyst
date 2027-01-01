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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.orders

import com.vitorpamplona.amethyst.commons.model.NwcReply
import com.vitorpamplona.amethyst.commons.service.InvoiceOutcome
import com.vitorpamplona.amethyst.commons.service.nwc.NwcTransport
import com.vitorpamplona.amethyst.commons.service.nwc.NwcWalletService
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.LookupInvoiceMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.LookupInvoiceSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcError
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcErrorCode
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcErrorResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcTransaction
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class NwcInvoiceCheckTest {
    private val wallet = Nip47WalletConnect.Nip47URINorm("b".repeat(64), NormalizedRelayUrl("wss://nwc.example/"), secret = "c".repeat(64))
    private var paidAgain = 0

    private suspend fun ask(
        reply: NwcReply,
        again: InvoiceOutcome? = InvoiceOutcome.Refused(null),
    ): InvoiceOutcome? {
        val transport =
            object : NwcTransport {
                override suspend fun send(
                    wallet: Nip47WalletConnect.Nip47URINorm,
                    request: Request,
                ): NwcReply {
                    assertIs<LookupInvoiceMethod>(request)
                    return reply
                }
            }
        return NwcWalletService(transport).outcomeOf(wallet, OrderTestKit.invoice()) {
            paidAgain++
            again
        }
    }

    private fun found(state: String?) = NwcReply.Answered(LookupInvoiceSuccessResponse(NwcTransaction(state = state, preimage = "ab")))

    private fun error(code: NwcErrorCode) = NwcReply.Answered(NwcErrorResponse(NwcMethod.LOOKUP_INVOICE, NwcError(code, "no")))

    @Test
    fun theWalletsRecordDecides() =
        runTest {
            assertEquals(InvoiceOutcome.Paid("ab"), ask(found("settled")))
            assertEquals(InvoiceOutcome.Refused(null), ask(found("failed")))
            assertNull(ask(found("pending")))
            assertNull(ask(error(NwcErrorCode.NOT_FOUND)), "the request may still be on its way to the wallet")
            assertNull(ask(NwcReply.TimedOut))
            assertEquals(0, paidAgain)
        }

    @Test
    fun aWalletWithoutLookupIsAskedToPayTheSameInvoice() =
        runTest {
            assertEquals(InvoiceOutcome.Paid("cd"), ask(error(NwcErrorCode.NOT_IMPLEMENTED), InvoiceOutcome.Paid("cd")))
            assertNull(ask(error(NwcErrorCode.NOT_IMPLEMENTED)), "it refuses what it already paid")
            assertNull(ask(error(NwcErrorCode.NOT_IMPLEMENTED), null), "the order was cancelled")
            assertEquals(3, paidAgain)
        }
}
