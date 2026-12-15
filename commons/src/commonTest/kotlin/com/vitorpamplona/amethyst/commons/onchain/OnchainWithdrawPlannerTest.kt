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
package com.vitorpamplona.amethyst.commons.onchain

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.Utxo
import com.vitorpamplona.quartz.nipBCOnchainZaps.taproot.TaprootAddress
import com.vitorpamplona.quartz.utils.Secp256k1Instance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OnchainWithdrawPlannerTest {
    private val senderPubKey =
        Secp256k1Instance
            .compressedPubKeyFor("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray())
            .copyOfRange(1, 33)
            .toHexKey()

    private val segwit = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
    private val legacy = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
    private val utxos = listOf(Utxo("1".repeat(64), 0, 100_000L, 6), Utxo("2".repeat(64), 1, 20_000L, 0))

    private fun check(
        destination: String,
        amount: Long?,
        feeRate: Double? = 5.0,
        cached: List<Utxo>? = utxos,
        canPaySilentPayments: Boolean = true,
    ) = OnchainWithdrawPlanner.check(destination, amount, feeRate, senderPubKey, cached, canPaySilentPayments)

    @Test
    fun walksThroughWhatIsMissing() {
        assertEquals(OnchainWithdrawCheck.NoAddress, check(" ", 10_000L))
        assertEquals(OnchainWithdrawCheck.InvalidAddress, check("bc1notanaddress", 10_000L))
        assertEquals(OnchainWithdrawCheck.InvalidAddress, check("tb1qw508d6qejxtdg4y5r3zarvary0c5xw7kxpjzsx", 10_000L))
        assertEquals(OnchainWithdrawCheck.OwnAddress, check(TaprootAddress.fromPubKey(senderPubKey), 10_000L))
        assertEquals(OnchainWithdrawCheck.NoAmount, check(segwit, null))
        assertEquals(OnchainWithdrawCheck.NoAmount, check(segwit, 0L))
        assertEquals(OnchainWithdrawCheck.WaitingForFees, check(segwit, 10_000L, feeRate = null))
    }

    @Test
    fun appliesTheDestinationsDustLimit() {
        assertEquals(OnchainWithdrawCheck.BelowDust(546L), check(legacy, 545L))
        assertIs<OnchainWithdrawCheck.Ready>(check(legacy, 546L))
        assertIs<OnchainWithdrawCheck.Ready>(check(segwit, 294L))
    }

    @Test
    fun previewsTheFeeAndChangeTheSendPathWillUse() {
        val ready = assertIs<OnchainWithdrawCheck.Ready>(check(segwit, 50_000L))
        assertEquals(segwit, ready.destination.display)
        val fee = ready.feeSats!!
        assertTrue(fee > 0)
        // Only the confirmed 100k output is spent: the 0-conf one is not.
        assertEquals(100_000L - 50_000L - fee, ready.changeSats)
        assertEquals(50_000L + fee, ready.totalSats)
    }

    @Test
    fun reportsTheMaximumWhenTheAmountDoesNotFit() {
        val short = assertIs<OnchainWithdrawCheck.InsufficientFunds>(check(segwit, 100_000L))
        assertEquals(OnchainWithdrawPlanner.maxSendableSats(utxos, 5.0), short.maxSats)

        // Sending exactly the maximum fits, with no change output left over.
        val max = assertIs<OnchainWithdrawCheck.Ready>(check(segwit, short.maxSats))
        assertEquals(0L, max.changeSats)
        assertEquals(100_000L, max.totalSats)
    }

    @Test
    fun anAmountAboveTheSupplyIsInsufficientNotAnError() {
        // The amount field takes 16 digits, past the 21 million BTC the builder refuses outright.
        val tooMuch = assertIs<OnchainWithdrawCheck.InsufficientFunds>(check(segwit, 9_999_999_999_999_999L))
        assertEquals(OnchainWithdrawPlanner.maxSendableSats(utxos, 5.0), tooMuch.maxSats)
        assertEquals(OnchainWithdrawCheck.InsufficientFunds(0L), check(segwit, Long.MAX_VALUE, cached = null))
    }

    @Test
    fun acceptsTheUppercaseFormOfAReceiveQrCode() {
        val ready = assertIs<OnchainWithdrawCheck.Ready>(check("BITCOIN:${segwit.uppercase()}", 50_000L))
        assertEquals(segwit, ready.destination.display)
    }

    @Test
    fun aHigherFeeRateLowersTheMaximum() {
        assertTrue(OnchainWithdrawPlanner.maxSendableSats(utxos, 50.0) < OnchainWithdrawPlanner.maxSendableSats(utxos, 5.0))
        assertEquals(0L, OnchainWithdrawPlanner.maxSendableSats(emptyList(), 5.0))
    }

    @Test
    fun anUnloadedBalanceStillLetsTheSendPathDecide() {
        val ready = assertIs<OnchainWithdrawCheck.Ready>(check(segwit, 50_000L, cached = null))
        assertNull(ready.feeSats)
        assertNull(ready.totalSats)
    }

    @Test
    fun acceptsAScannedPaymentRequest() {
        val ready = assertIs<OnchainWithdrawCheck.Ready>(check("bitcoin:$segwit?amount=0.0005&label=Exchange", 50_000L))
        assertEquals(segwit, ready.destination.display)

        val request = OnchainWithdrawPlanner.parseDestination("bitcoin:$segwit?amount=0.0005&label=Exchange")
        assertEquals(50_000L, request?.amountSats)
        assertEquals("Exchange", request?.label)
    }

    // BIP-352's first test vector address.
    private val silent = "sp1qqgste7k9hx0qftg6qmwlkqtwuy6cycyavzmzj85c6qdfhjdpdjtdgqjuexzk6murw56suy3e0rd2cgqvycxttddwsvgxe2usfpxumr70xc9pkqwv"

    @Test
    fun paysASilentPaymentAtTheFeeOfATaprootOutput() {
        val ready = assertIs<OnchainWithdrawCheck.Ready>(check(silent, 50_000L))
        val payTo = assertIs<WithdrawDestination.SilentPayment>(ready.destination)
        assertEquals(silent, payTo.display)

        val taproot = assertIs<OnchainWithdrawCheck.Ready>(check(TaprootAddress.fromPubKey(otherKey()), 50_000L))
        assertEquals(taproot.feeSats, ready.feeSats)
        assertEquals(taproot.changeSats, ready.changeSats)

        assertEquals(OnchainWithdrawCheck.BelowDust(330L), check(silent, 329L))
    }

    @Test
    fun prefersTheSilentPaymentOfARequestWhenTheSignerCanPayIt() {
        val both = "bitcoin:$segwit?sp=$silent"
        assertIs<WithdrawDestination.SilentPayment>(assertIs<OnchainWithdrawCheck.Ready>(check(both, 50_000L)).destination)

        val fallback = assertIs<OnchainWithdrawCheck.Ready>(check(both, 50_000L, canPaySilentPayments = false))
        assertEquals(segwit, assertIs<WithdrawDestination.Address>(fallback.destination).display)
    }

    @Test
    fun refusesAnOnlySilentPaymentWhenTheSignerCantPayIt() {
        assertEquals(OnchainWithdrawCheck.SilentPaymentUnsupported, check(silent, 50_000L, canPaySilentPayments = false))
        assertEquals(OnchainWithdrawCheck.SilentPaymentUnsupported, check("bitcoin:?sp=$silent", 50_000L, canPaySilentPayments = false))
        assertEquals(OnchainWithdrawCheck.InvalidAddress, check(silent.dropLast(1) + "x", 50_000L))
    }

    private fun otherKey() =
        Secp256k1Instance
            .compressedPubKeyFor("0000000000000000000000000000000000000000000000000000000000000009".hexToByteArray())
            .copyOfRange(1, 33)
            .toHexKey()
}
