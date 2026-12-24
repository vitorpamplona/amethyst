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
import com.vitorpamplona.quartz.utils.Secp256k1Instance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class OnchainZapPlannerTest {
    private fun xOnly(secret: String) =
        Secp256k1Instance
            .compressedPubKeyFor(secret.padStart(64, '0').hexToByteArray())
            .copyOfRange(1, 33)
            .toHexKey()

    private val sender = xOnly("07")
    private val alice = xOnly("08")
    private val bob = xOnly("09")

    // Only the confirmed 100k output counts; the 0-conf one is not spendable.
    private val utxos = listOf(Utxo("1".repeat(64), 0, 100_000L, 6), Utxo("2".repeat(64), 1, 20_000L, 0))

    @Test
    fun walksThroughWhatIsMissing() {
        assertEquals(OnchainZapCheck.Incomplete, OnchainZapPlanner.check(sender, emptyList(), 5.0, utxos))
        assertEquals(OnchainZapCheck.Incomplete, OnchainZapPlanner.check(sender, listOf(alice to 0L), 5.0, utxos))
        assertEquals(OnchainZapCheck.WaitingForFees, OnchainZapPlanner.check(sender, listOf(alice to 10_000L), null, utxos))
        assertEquals(OnchainZapCheck.WaitingForBalance, OnchainZapPlanner.check(sender, listOf(alice to 10_000L), 5.0, null))
    }

    @Test
    fun previewsTheFeeAndTotal() {
        val ready = assertIs<OnchainZapCheck.Ready>(OnchainZapPlanner.check(sender, listOf(alice to 50_000L), 5.0, utxos))
        assertTrue(ready.feeSats > 0)
        assertEquals(50_000L + ready.feeSats, ready.totalSats)
    }

    @Test
    fun refusesWhatTheWalletCannotPayAndSaysHowMuchItCan() {
        val short = assertIs<OnchainZapCheck.InsufficientFunds>(OnchainZapPlanner.check(sender, listOf(alice to 100_000L), 5.0, utxos))
        assertTrue(short.maxSats in 1 until 100_000L)
        // The maximum it names is payable, and one sat more is not.
        assertIs<OnchainZapCheck.Ready>(OnchainZapPlanner.check(sender, listOf(alice to short.maxSats), 5.0, utxos))
        assertIs<OnchainZapCheck.InsufficientFunds>(OnchainZapPlanner.check(sender, listOf(alice to short.maxSats + 1), 5.0, utxos))
    }

    @Test
    fun aSplitsMaximumPaysForItsExtraOutputs() {
        val single = OnchainZapPlanner.maxSendableSats(utxos, 5.0, recipientCount = 1)
        val split = OnchainZapPlanner.maxSendableSats(utxos, 5.0, recipientCount = 2)
        assertTrue(split < single)
        val half = split / 2
        assertIs<OnchainZapCheck.Ready>(OnchainZapPlanner.check(sender, listOf(alice to half, bob to split - half), 5.0, utxos))
    }

    @Test
    fun aSelfZapIsInvalidNotMissingFunds() {
        assertIs<OnchainZapCheck.Invalid>(OnchainZapPlanner.check(sender, listOf(sender to 10_000L), 5.0, utxos))
    }
}
