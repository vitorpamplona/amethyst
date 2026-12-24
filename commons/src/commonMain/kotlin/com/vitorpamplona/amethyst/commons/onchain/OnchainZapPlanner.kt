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
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nipBCOnchainZaps.address.BitcoinUri
import com.vitorpamplona.quartz.nipBCOnchainZaps.builder.InsufficientFundsException
import com.vitorpamplona.quartz.nipBCOnchainZaps.builder.OnchainZapBuilder
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.Utxo

/** Whether the wallet can pay an onchain zap, and what it costs, before it is sent. */
@Immutable
sealed interface OnchainZapCheck {
    /** No recipient or no positive amount yet: nothing to preview. */
    data object Incomplete : OnchainZapCheck

    /** The fee estimates have not loaded. */
    data object WaitingForFees : OnchainZapCheck

    /** The wallet's coins have not loaded, so the fee can't be previewed. */
    data object WaitingForBalance : OnchainZapCheck

    /** The wallet can't pay the amount plus fee; [maxSats] is the most it can send at this fee rate. */
    data class InsufficientFunds(
        val maxSats: Long,
    ) : OnchainZapCheck

    /** The builder refused the payment for another reason (a dust share, a self-zap). */
    data class Invalid(
        val reason: String?,
    ) : OnchainZapCheck

    /** The zap can be sent; [feeSats] is the builder's own figure for the cached coins. */
    data class Ready(
        val amountSats: Long,
        val feeSats: Long,
    ) : OnchainZapCheck {
        /** What leaves the wallet: the amount plus the miner fee. */
        val totalSats: Long get() = amountSats + feeSats
    }
}

/**
 * Previews an onchain zap (one recipient or a split) on the wallet's cached UTXOs, with the coin
 * selection the send path runs ([OnchainZapBuilder.buildSplit]), so the Send sheet can show the
 * balance, a Max, and the fee and total before the user commits, and refuse an amount the wallet
 * can't pay instead of failing after the tap. The plain-address counterpart is
 * [OnchainWithdrawPlanner].
 */
object OnchainZapPlanner {
    /**
     * The most a zap to [recipientCount] outputs can pay at [feeRateSatPerVByte], fee taken out.
     * Counts confirmed outputs only, like the send path.
     */
    fun maxSendableSats(
        utxos: List<Utxo>,
        feeRateSatPerVByte: Double,
        recipientCount: Int = 1,
    ): Long =
        if (feeRateSatPerVByte > 0 && recipientCount > 0) {
            OnchainZapBuilder.maxSpendableSats(utxos, feeRateSatPerVByte, recipientOutputCount = recipientCount)
        } else {
            0L
        }

    /**
     * @param senderPubKey The account's x-only pubkey, whose Taproot address is the wallet.
     * @param recipients Each recipient's x-only pubkey and share, already split; empty while no
     *        recipient is chosen.
     * @param feeRateSatPerVByte The selected fee tier's rate, or null while estimates load.
     * @param utxos The wallet's cached outputs, or null when the balance has not loaded.
     */
    fun check(
        senderPubKey: HexKey,
        recipients: List<Pair<HexKey, Long>>,
        feeRateSatPerVByte: Double?,
        utxos: List<Utxo>?,
    ): OnchainZapCheck {
        if (recipients.isEmpty() || recipients.any { it.second <= 0 }) return OnchainZapCheck.Incomplete
        if (feeRateSatPerVByte == null || feeRateSatPerVByte <= 0) return OnchainZapCheck.WaitingForFees
        if (utxos == null) return OnchainZapCheck.WaitingForBalance

        val amountSats = recipients.sumOf { it.second }
        // Over the most the coins can pay (exactly what the builder accepts, fee included): no
        // transaction to build. Also catches more than exists, which the builder would refuse with
        // an IllegalArgumentException instead of as missing funds.
        val maxSats = maxSendableSats(utxos, feeRateSatPerVByte, recipients.size)
        if (amountSats > maxSats || amountSats > BitcoinUri.MAX_SATS) return OnchainZapCheck.InsufficientFunds(maxSats)

        return try {
            val built =
                OnchainZapBuilder.buildSplit(
                    senderPubKey = senderPubKey,
                    recipients = recipients,
                    feeRateSatPerVByte = feeRateSatPerVByte,
                    availableUtxos = utxos,
                )
            OnchainZapCheck.Ready(amountSats, built.feeSats)
        } catch (_: InsufficientFundsException) {
            OnchainZapCheck.InsufficientFunds(maxSats)
        } catch (e: IllegalArgumentException) {
            OnchainZapCheck.Invalid(e.message)
        }
    }
}
