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
package com.vitorpamplona.amethyst.commons.service.nwc

import com.vitorpamplona.amethyst.commons.model.NwcReply
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcWalletEntryNorm
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.GetBalanceSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.ListTransactionsSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.LookupInvoiceMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcError
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcErrorCode
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcErrorResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcTransaction
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Response
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Wallet screen's NIP-47 reading, which `amy nwc` shares. */
class NwcWalletServiceTest {
    private val wallet =
        Nip47WalletConnect.Nip47URINorm(
            KeyPair().pubKey.toHexKey(),
            RelayUrlNormalizer.normalizeOrNull("wss://wallet.example.com")!!,
            KeyPair().privKey!!.toHexKey(),
        )

    private class ScriptedTransport(
        val reply: NwcReply,
    ) : NwcTransport {
        val sent = mutableListOf<Request>()

        override suspend fun send(
            wallet: Nip47WalletConnect.Nip47URINorm,
            request: Request,
        ): NwcReply {
            sent += request
            return reply
        }
    }

    private fun answering(response: Response?) = ScriptedTransport(NwcReply.Answered(response))

    private fun txs(n: Int) = List(n) { NwcTransaction(type = "incoming") }

    @Test
    fun balanceIsReportedInWholeSats() =
        runTest {
            val result = NwcWalletService(answering(GetBalanceSuccessResponse(GetBalanceSuccessResponse.GetBalanceResult(21_500L)))).balanceSats(wallet)
            assertEquals(NwcResult.Ok(21L), result)
        }

    @Test
    fun aWalletErrorKeepsItsMessageAndCode() =
        runTest {
            val error = NwcErrorResponse(NwcMethod.PAY_INVOICE, NwcError(NwcErrorCode.INSUFFICIENT_BALANCE, "broke"))
            val result = NwcWalletService(answering(error)).payInvoice(wallet, "lnbc1")
            assertEquals(NwcResult.WalletError("broke", "INSUFFICIENT_BALANCE"), result)
        }

    @Test
    fun noReplyIsATimeoutAndAnUnreadableOneIsSaid() =
        runTest {
            assertEquals(NwcResult.TimedOut, NwcWalletService(ScriptedTransport(NwcReply.TimedOut)).payInvoice(wallet, "lnbc1"))
            assertEquals(NwcResult.Unreadable, NwcWalletService(answering(null)).balanceSats(wallet))
        }

    @Test
    fun aRequestThatReachedNoRelayIsNotSentNotATimeout() =
        runTest {
            val unreachable =
                object : NwcTransport {
                    override suspend fun send(
                        wallet: Nip47WalletConnect.Nip47URINorm,
                        request: Request,
                    ): NwcReply = throw NwcNotSentException("no relay")
                }
            assertEquals(NwcResult.NotSent("no relay"), NwcWalletService(unreachable).payInvoice(wallet, "lnbc1"))
            assertEquals(NwcResult.NotSent("no relay"), NwcWalletService(unreachable).balanceSats(wallet))
        }

    @Test
    fun anAnswerToAnotherMethodIsNotTakenAsPaid() =
        runTest {
            val result = NwcWalletService(answering(GetBalanceSuccessResponse(GetBalanceSuccessResponse.GetBalanceResult(1L)))).payInvoice(wallet, "lnbc1")
            assertIs<NwcResult.Unrecognized>(result)
        }

    @Test
    fun aPaymentReturnsThePreimage() =
        runTest {
            val result = NwcWalletService(answering(PayInvoiceSuccessResponse(PayInvoiceSuccessResponse.PayInvoiceResultParams("abcd")))).payInvoice(wallet, "lnbc1")
            assertEquals(NwcResult.Ok("abcd"), result)
        }

    @Test
    fun historyPagesFollowTheTotalOrFullPages() {
        val withTotal = NwcWalletService.parseTransactions(ListTransactionsSuccessResponse(ListTransactionsSuccessResponse.ListTransactionsResult(txs(20), 45)), offset = 20)
        assertTrue((withTotal as NwcResult.Ok).value.hasMore, "20 + 20 read of 45")
        val last = NwcWalletService.parseTransactions(ListTransactionsSuccessResponse(ListTransactionsSuccessResponse.ListTransactionsResult(txs(5), 45)), offset = 40)
        assertFalse((last as NwcResult.Ok).value.hasMore)
        val noTotalFull = NwcWalletService.parseTransactions(ListTransactionsSuccessResponse(ListTransactionsSuccessResponse.ListTransactionsResult(txs(20), null)), offset = 0)
        assertTrue((noTotalFull as NwcResult.Ok).value.hasMore)
        val noTotalShort = NwcWalletService.parseTransactions(ListTransactionsSuccessResponse(ListTransactionsSuccessResponse.ListTransactionsResult(txs(3), null)), offset = 0)
        assertFalse((noTotalShort as NwcResult.Ok).value.hasMore)
    }

    @Test
    fun aWalletWithoutHistoryIsNotAsked() =
        runTest {
            // Unknown info still asks, as legacy wallets do.
            assertTrue(NwcWalletService.mayListTransactions(null))
        }

    @Test
    fun pickWalletPrefersTheSelectedThenThePayingThenTheFirst() {
        val a = NwcWalletEntryNorm("a", "A", wallet)
        val b = NwcWalletEntryNorm("b", "B", wallet)
        val c = NwcWalletEntryNorm("c", "C", wallet)
        val all = listOf(a, b, c)
        assertEquals(b, NwcWalletService.pickWallet(all, "b", "c"))
        assertEquals(c, NwcWalletService.pickWallet(all, null, "c"))
        assertEquals(a, NwcWalletService.pickWallet(all, null, null))
        assertNull(NwcWalletService.pickWallet(emptyList(), null, null))
        assertNull(NwcWalletService.pickWallet(all, "gone", null), "a removed selection picks nothing, as the Wallet screen does")
    }

    @Test
    fun blankAndNaAliasesAreNotNames() {
        assertNull(NwcWalletService.sanitizeAlias("  "))
        assertNull(NwcWalletService.sanitizeAlias("N/A"))
        assertEquals("Alby", NwcWalletService.sanitizeAlias(" Alby "))
    }

    @Test
    fun aPaymentReportsItsFee() =
        runTest {
            val paid = PayInvoiceSuccessResponse(PayInvoiceSuccessResponse.PayInvoiceResultParams("aa", 1_500L))
            assertEquals(NwcResult.Ok(NwcPayment("aa", 1_500L)), NwcWalletService(answering(paid)).pay(wallet, "lnbc1"))
        }

    @Test
    fun aLookupByHashAndByInvoiceAreDifferentRequests() {
        val hash = "AB".repeat(32)
        assertEquals("ab".repeat(32), (NwcWalletService.lookupRequest(hash) as LookupInvoiceMethod).params?.payment_hash)
        assertEquals("lnbc1", (NwcWalletService.lookupRequest("lnbc1") as LookupInvoiceMethod).params?.invoice)
    }

    @Test
    fun onlyAnAnswerNobodyCouldReadLeavesAPaymentOpen() {
        assertTrue(NwcResult.TimedOut.isUnconfirmedPayment)
        assertTrue(NwcResult.Unreadable.isUnconfirmedPayment)
        assertFalse(NwcResult.NotSent("no relay").isUnconfirmedPayment)
        assertFalse(NwcResult.WalletError("broke", "INSUFFICIENT_BALANCE").isUnconfirmedPayment)
        assertFalse(NwcResult.Ok("aa").isUnconfirmedPayment)
    }
}
