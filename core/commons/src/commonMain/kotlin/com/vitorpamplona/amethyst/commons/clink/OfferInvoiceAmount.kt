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
package com.vitorpamplona.amethyst.commons.clink

import com.vitorpamplona.quartz.experimental.clink.pointers.NOffer
import com.vitorpamplona.quartz.experimental.clink.pointers.OfferPriceType
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.utils.compareToValue
import com.vitorpamplona.quartz.utils.parseBigDecimalOrNull
import com.vitorpamplona.quartz.utils.toLongValue

/**
 * What a CLINK offer service's BOLT-11 charges, checked against what the payer asked for.
 *
 * The offer service picks the invoice, so nothing stops it from returning a larger one than
 * the payer typed. CLINK Offers: "The wallet MUST verify the returned invoice amount before
 * payment and obtain payer approval for the total." Routing fees are never in a BOLT-11
 * amount (the paying wallet adds them on top), and the spec has the service issue only
 * whole-sat invoices, so an honest invoice equals the requested amount exactly.
 */
sealed interface OfferInvoiceAmount {
    /** The invoice charges exactly the amount the payer asked for: pay it. */
    data class Matches(
        val sats: Long,
    ) : OfferInvoiceAmount

    /**
     * A variable-price offer (the service prices it at request time, e.g. from a fiat rate),
     * whose invoice differs from what the payer typed: show [sats] and pay only on approval.
     */
    data class NeedsApproval(
        val sats: Long,
    ) : OfferInvoiceAmount

    /** Never pay. */
    sealed interface Rejected : OfferInvoiceAmount

    /** A fixed or spontaneous offer whose invoice is for another amount than was requested. */
    data class WrongAmount(
        val invoiceSats: Long,
        val expectedSats: Long,
    ) : Rejected

    /** An amountless invoice: the payer's wallet would choose, so it could pay anything. */
    data object NoAmount : Rejected

    /** An amount with a fraction of a sat, which the spec forbids the service to issue. */
    data object NotWholeSats : Rejected

    /** The BOLT-11 could not be decoded. */
    data object Unreadable : Rejected

    companion object {
        /**
         * @param requestedSats the `amount_sats` sent in the offer request (what the payer
         *   typed, or the offer's fixed price).
         */
        fun check(
            offer: NOffer,
            requestedSats: Long?,
            bolt11: String,
        ): OfferInvoiceAmount {
            val amount =
                try {
                    LnInvoiceUtil.getAmountInSats(bolt11)
                } catch (_: Exception) {
                    return Unreadable
                }

            val sats = amount.toLongValue()
            val whole = parseBigDecimalOrNull(sats.toString()) ?: return Unreadable
            if (amount.compareToValue(whole) != 0) return NotWholeSats
            if (sats <= 0) return NoAmount

            if (offer.priceType == OfferPriceType.VARIABLE) {
                return if (sats == requestedSats) Matches(sats) else NeedsApproval(sats)
            }

            val expected = requestedSats ?: offer.price ?: return NeedsApproval(sats)
            return if (sats == expected) Matches(sats) else WrongAmount(sats, expected)
        }
    }
}
