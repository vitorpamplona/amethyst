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
@file:OptIn(ExperimentalCoroutinesApi::class)

package com.vitorpamplona.amethyst.commons.model.nipBCOnchainZaps

import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.BitcoinAddressTx
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.BitcoinTx
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.FeeEstimates
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.OnchainBackend
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.Utxo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class OnchainWalletStateRefreshTest {
    private val key = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"

    private class FakeChain(
        var sats: Long,
    ) : OnchainBackend {
        override suspend fun getTx(txid: String): BitcoinTx? = null

        override suspend fun getUtxosForAddress(address: String) = listOf(Utxo("00".repeat(32), 0, sats, 3))

        override suspend fun getTxsForAddress(
            address: String,
            afterTxid: String?,
        ): List<BitcoinAddressTx> = emptyList()

        override suspend fun broadcast(rawTxHex: String) = error("unused")

        override suspend fun tipHeight() = 0L

        override suspend fun feeEstimates() = FeeEstimates(1.0, 1.0, 1.0)
    }

    @Test
    fun refreshAndWaitReturnsTheNewBalanceNotTheLastOne() =
        runTest {
            val chain = FakeChain(1_000)
            val scope = CoroutineScope(SupervisorJob())
            val state = OnchainWalletState(key, scope, { chain }, UnconfinedTestDispatcher(testScheduler))
            state.refreshAndWait(force = true)
            assertEquals(OnchainBalanceStatus.READY, state.status.value)
            assertEquals(1_000L, state.funds.value?.confirmedSats)

            // The status is READY before and after: only the awaited fetch shows the new balance.
            chain.sats = 5_000
            state.refreshAndWait(force = true)
            assertEquals(5_000L, state.funds.value?.confirmedSats)
            scope.cancel()
        }
}
