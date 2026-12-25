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
import com.vitorpamplona.quartz.nipBCOnchainZaps.address.BitcoinAddress
import com.vitorpamplona.quartz.nipBCOnchainZaps.address.BitcoinUri
import com.vitorpamplona.quartz.nipBCOnchainZaps.builder.InsufficientFundsException
import com.vitorpamplona.quartz.nipBCOnchainZaps.builder.OnchainZapBuilder
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.Utxo
import com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.SilentPaymentAddress
import com.vitorpamplona.quartz.nipBCOnchainZaps.taproot.TaprootAddress

/** What a withdrawal pays: a plain address, or a BIP-352 silent payment address. */
@Immutable
sealed interface WithdrawDestination {
    /** The destination as the user would recognise it. */
    val display: String

    /** The smallest amount nodes relay to this destination. */
    val dustThresholdSats: Long

    data class Address(
        val address: BitcoinAddress,
    ) : WithdrawDestination {
        override val display: String get() = address.address
        override val dustThresholdSats: Long get() = address.dustThresholdSats
    }

    /** Pays a fresh Taproot output that only the recipient can find. */
    data class SilentPayment(
        val address: SilentPaymentAddress,
    ) : WithdrawDestination {
        override val display: String get() = address.address
        override val dustThresholdSats: Long get() = OnchainZapBuilder.DUST_THRESHOLD_SATS
    }
}

/**
 * Where a withdrawal from the NIP-BC wallet stands, given what the user typed:
 * what is missing or wrong, or, once it can go out, what it will cost.
 */
@Immutable
sealed interface OnchainWithdrawCheck {
    /** Nothing typed in the destination field yet. */
    data object NoAddress : OnchainWithdrawCheck

    /** The destination is neither a payable mainnet address nor a `bitcoin:` URI with one. */
    data object InvalidAddress : OnchainWithdrawCheck

    /** The destination is this wallet's own Taproot address, which the builder refuses to pay. */
    data object OwnAddress : OnchainWithdrawCheck

    /**
     * The destination is only a silent payment address, and this account's signer can't derive
     * one (it doesn't hold the key here: a remote or external signer).
     */
    data object SilentPaymentUnsupported : OnchainWithdrawCheck

    /** No positive amount entered. */
    data object NoAmount : OnchainWithdrawCheck

    /** The amount is below the destination type's dust limit, so nodes would not relay it. */
    data class BelowDust(
        val minSats: Long,
    ) : OnchainWithdrawCheck

    /** The wallet can't pay the amount plus fee; [maxSats] is the most it can send at this fee rate. */
    data class InsufficientFunds(
        val maxSats: Long,
    ) : OnchainWithdrawCheck

    /** Everything is filled in, but the fee estimates have not loaded yet. */
    data object WaitingForFees : OnchainWithdrawCheck

    /**
     * Everything is filled in, but the wallet's coins have not loaded, so the fee can't be
     * previewed. An irreversible payment waits for its fee to be shown.
     */
    data object WaitingForBalance : OnchainWithdrawCheck

    /**
     * The withdrawal can be sent. [feeSats] and [changeSats] are the builder's own figures for the
     * balance snapshot; the send path refuses to pay a higher fee than [feeSats].
     */
    data class Ready(
        val destination: WithdrawDestination,
        val amountSats: Long,
        val feeSats: Long,
        val changeSats: Long,
    ) : OnchainWithdrawCheck {
        /** What leaves the wallet: the amount plus the miner fee. */
        val totalSats: Long get() = amountSats + feeSats
    }
}

/**
 * Validates and previews a plain on-chain withdrawal (no zap receipt) from the account's NIP-BC
 * Taproot wallet to any standard mainnet address or silent payment address, for the wallet's
 * Withdraw screen.
 *
 * The preview runs [OnchainZapBuilder.buildToScripts] on the cached UTXOs, the same coin
 * selection [OnchainZapSender.sendToAddress] runs, so a [OnchainWithdrawCheck.Ready] is the
 * transaction the send path builds while the coins stay the same. If they change before the send,
 * the send path stops rather than pay more than [OnchainWithdrawCheck.Ready.feeSats]. A silent
 * payment previews with a P2TR output of the same size, as `SilentPaymentBuilder` selects coins.
 */
object OnchainWithdrawPlanner {
    // Same size as any P2TR output, which is what a silent payment pays.
    private val silentPaymentPlaceholder = byteArrayOf(0x51, 0x20) + ByteArray(31) + byteArrayOf(0x01)

    /**
     * What a request pays, given whether the signer can make silent payments: the silent
     * payment address when it can, else the plain address (a request may carry both).
     */
    fun destinationOf(
        request: BitcoinUri,
        canPaySilentPayments: Boolean,
    ): WithdrawDestination? {
        val silent = request.silentPayment
        val address = request.address
        return when {
            silent != null && canPaySilentPayments -> WithdrawDestination.SilentPayment(silent)
            address != null -> WithdrawDestination.Address(address)
            else -> null
        }
    }

    /**
     * What the destination field asks to pay: a bare address or a `bitcoin:` URI (which may also
     * carry an amount and a label). Null when it is neither.
     */
    fun parseDestination(input: String): BitcoinUri? = BitcoinUri.parseAddressOrUri(input)

    /**
     * The most a single withdrawal can send at [feeRateSatPerVByte] from [utxos], fee taken out.
     * Counts confirmed outputs only, like the send path.
     */
    fun maxSendableSats(
        utxos: List<Utxo>,
        feeRateSatPerVByte: Double,
    ): Long =
        if (feeRateSatPerVByte > 0) {
            OnchainZapBuilder.maxSpendableSats(utxos, feeRateSatPerVByte)
        } else {
            0L
        }

    /**
     * @param destination What the user typed or scanned in the destination field.
     * @param amountSats The amount to send, or null when the field is empty or not a number.
     * @param feeRateSatPerVByte The selected fee tier's rate, or null while estimates load.
     * @param senderPubKey The account's x-only pubkey, whose Taproot address is the wallet.
     * @param utxos The wallet's cached outputs, or null when the balance has not loaded.
     * @param canPaySilentPayments Whether the signer can pay silent payment addresses
     *        (`NostrSigner.supportsSilentPayments`).
     */
    fun check(
        destination: String,
        amountSats: Long?,
        feeRateSatPerVByte: Double?,
        senderPubKey: HexKey,
        utxos: List<Utxo>?,
        canPaySilentPayments: Boolean = false,
    ): OnchainWithdrawCheck {
        if (destination.isBlank()) return OnchainWithdrawCheck.NoAddress
        val request = parseDestination(destination) ?: return OnchainWithdrawCheck.InvalidAddress
        val payTo =
            destinationOf(request, canPaySilentPayments)
                ?: return if (request.silentPayment != null) OnchainWithdrawCheck.SilentPaymentUnsupported else OnchainWithdrawCheck.InvalidAddress

        val recipientScript =
            when (payTo) {
                is WithdrawDestination.Address -> payTo.address.scriptPubKey
                is WithdrawDestination.SilentPayment -> silentPaymentPlaceholder
            }
        if (payTo is WithdrawDestination.Address) {
            val ownScript = runCatching { TaprootAddress.scriptPubKeyForRecipient(senderPubKey) }.getOrNull()
            if (ownScript != null && ownScript.contentEquals(recipientScript)) return OnchainWithdrawCheck.OwnAddress
        }

        if (amountSats == null || amountSats <= 0) return OnchainWithdrawCheck.NoAmount
        if (amountSats < payTo.dustThresholdSats) return OnchainWithdrawCheck.BelowDust(payTo.dustThresholdSats)
        if (feeRateSatPerVByte == null || feeRateSatPerVByte <= 0) return OnchainWithdrawCheck.WaitingForFees
        // More than exists: the builder refuses it with an IllegalArgumentException, not as missing funds.
        if (amountSats > BitcoinUri.MAX_SATS) {
            return OnchainWithdrawCheck.InsufficientFunds(utxos?.let { maxSendableSats(it, feeRateSatPerVByte) } ?: 0L)
        }

        if (utxos == null) return OnchainWithdrawCheck.WaitingForBalance

        return try {
            val built =
                OnchainZapBuilder.buildToScripts(
                    senderPubKey = senderPubKey,
                    recipients = listOf(recipientScript to amountSats),
                    feeRateSatPerVByte = feeRateSatPerVByte,
                    availableUtxos = utxos,
                )
            OnchainWithdrawCheck.Ready(payTo, amountSats, built.feeSats, built.changeSats)
        } catch (_: InsufficientFundsException) {
            OnchainWithdrawCheck.InsufficientFunds(maxSendableSats(utxos, feeRateSatPerVByte))
        }
    }
}
