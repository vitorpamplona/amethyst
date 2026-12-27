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
package com.vitorpamplona.amethyst.commons.service.lnurl

import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.compareToValue
import com.vitorpamplona.quartz.utils.toLongValue
import kotlinx.coroutines.CancellationException

/** All the bitcoin there will ever be; keeps an amount's msat conversion in range. */
const val MAX_SEND_SATS = 2_100_000_000_000_000L

private const val MSATS_PER_SAT = 1000L

/** What the text in a wallet's "send to" field is, and what paying it would cost. */
sealed interface WalletSendTarget {
    /** The payer has to type how much to pay: the target names no amount. */
    val needsAmount: Boolean get() = false

    /** Nothing typed yet. */
    data object Empty : WalletSendTarget

    /** Neither a Lightning address nor a BOLT-11 invoice this app can decode: never pay. */
    data object Unreadable : WalletSendTarget

    data class LightningAddress(
        val address: String,
    ) : WalletSendTarget {
        override val needsAmount get() = true
    }

    data class Invoice(
        val bolt11: String,
        /** What the invoice charges, a fraction of a sat rounded up, or null when it names no amount. */
        val amountSats: Long?,
        val description: String?,
        /** Epoch seconds. */
        val expiresAt: Long,
        val isExpired: Boolean,
    ) : WalletSendTarget {
        override val needsAmount get() = amountSats == null && !isExpired
    }

    /**
     * The sats a payment to this target moves, given the amount the payer typed, or null when it
     * must not be paid. An invoice's own amount always wins over [typedSats].
     */
    fun satsToPay(typedSats: Long?): Long? =
        when (this) {
            Empty, Unreadable -> null
            is LightningAddress -> typedSats
            is Invoice -> if (isExpired) null else amountSats ?: typedSats
        }?.takeIf { it in 1..MAX_SEND_SATS }

    companion object {
        /** Reads [input] as typed, pasted or scanned, with or without a `lightning:` prefix, at [now] (epoch seconds). */
        fun parse(
            input: String,
            now: Long,
        ): WalletSendTarget {
            val text = withoutLightningScheme(input)
            if (text.isEmpty()) return Empty

            lightningAddressOrNull(text)?.let { return LightningAddress(it) }

            // The whole text must be the invoice: with anything around it, what is sent to the
            // wallet would not be what the field shows.
            if (LnInvoiceUtil.findInvoice(text) != text) return Unreadable
            val details = LnInvoiceUtil.parseDetails(text) ?: return Unreadable
            val milliSats = invoiceMilliSatsOrNull(text) ?: return Unreadable

            return Invoice(
                bolt11 = text,
                amountSats = ((milliSats + MSATS_PER_SAT - 1) / MSATS_PER_SAT).takeIf { it > 0 },
                description = details.description,
                expiresAt = details.expiresAt(),
                isExpired = details.expiresAt() < now,
            )
        }

        /** The invoice's amount, 0 when it names none, or null when it can't be read or is more than exists. */
        private fun invoiceMilliSatsOrNull(bolt11: String): Long? =
            try {
                LnInvoiceUtil
                    .getAmountInSats(bolt11)
                    .takeIf { it.compareToValue(BigDecimal(MAX_SEND_SATS)) <= 0 }
                    ?.multiply(BigDecimal(MSATS_PER_SAT))
                    ?.toLongValue()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                null
            }
    }
}
