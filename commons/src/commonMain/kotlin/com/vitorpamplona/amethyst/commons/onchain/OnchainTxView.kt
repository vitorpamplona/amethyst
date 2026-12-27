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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.BitcoinAddressTx
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent

/**
 * One row of an on-chain wallet's history: the chain's view of a transaction ([tx]) with the
 * kind-8333 receipt that names the same txid, when there is one. The receipt is what identifies
 * the Nostr counterparty: its sender for an incoming transaction, its recipient for an outgoing one.
 */
@Immutable
data class OnchainTxView(
    val tx: BitcoinAddressTx,
    val zap: OnchainZapEvent?,
) {
    val isIncoming: Boolean get() = tx.netValueSats >= 0L

    /**
     * Nostr pubkey of the counterparty if known. For an incoming transaction
     * the zap event is signed by the sender (so [OnchainZapEvent.pubKey] is
     * the sender). For an outgoing transaction the counterparty is the zap's
     * `p`-tagged recipient.
     */
    fun counterpartyPubkeyHex(): String? =
        zap?.let { z ->
            if (isIncoming) z.pubKey else z.recipient()
        }

    companion object {
        /** [txs] in their order, each with the receipt of [zaps] that names it. */
        fun join(
            txs: List<BitcoinAddressTx>,
            zaps: Map<String, OnchainZapEvent>,
        ): List<OnchainTxView> = txs.map { OnchainTxView(it, zaps[it.txid]) }

        /** [zaps] by the transaction they name; of two receipts for one, the last. */
        fun byTxid(zaps: Sequence<OnchainZapEvent>): Map<String, OnchainZapEvent> {
            val merged = HashMap<String, OnchainZapEvent>()
            zaps.forEach { z -> z.txid()?.let { merged[it] = z } }
            return merged
        }
    }
}
