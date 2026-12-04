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
package com.vitorpamplona.amethyst.commons.service

import com.vitorpamplona.quartz.experimental.clink.offers.OfferEvent
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.toLongValue
import kotlin.coroutines.cancellation.CancellationException

/** The checks a CLINK offer round-trip must pass before anything is paid. */
object ClinkOfferChecks {
    /**
     * True when [bolt11] asks for exactly [requestedSats]. The offer service picks the invoice,
     * so an invoice for another amount, an amountless one (the payer's wallet would pick the
     * amount), or one that doesn't parse is refused. With no [requestedSats] (a fixed offer that
     * names no price) any positive amount passes, and the caller must show it before paying.
     */
    fun invoiceMatchesRequest(
        bolt11: String,
        requestedSats: Long?,
    ): Boolean {
        val invoiceSats = invoiceAmountSats(bolt11) ?: return false
        if (invoiceSats.signum() <= 0) return false
        if (requestedSats == null) return true
        return invoiceSats.subtract(BigDecimal(requestedSats)).signum() == 0
    }

    /** What [bolt11] asks for in whole sats, 0 when it names no amount or doesn't parse. */
    fun invoiceAmountSatsOrZero(bolt11: String): Long = invoiceAmountSats(bolt11)?.toLongValue() ?: 0L

    private fun invoiceAmountSats(bolt11: String): BigDecimal? =
        try {
            LnInvoiceUtil.getAmountInSats(bolt11)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null
        }

    /**
     * True when [event] is the offer service's reply to [requestId]: signed by the offer's own
     * key, with a valid signature. A relay can deliver anything that matches the filter, and the
     * reply's author is also the key its content is decrypted with.
     */
    fun isOfferReply(
        event: Event,
        requestId: HexKey,
        offerPubKey: HexKey,
    ): Boolean = event is OfferEvent && event.pubKey == offerPubKey && event.requestId() == requestId && event.verify()
}
