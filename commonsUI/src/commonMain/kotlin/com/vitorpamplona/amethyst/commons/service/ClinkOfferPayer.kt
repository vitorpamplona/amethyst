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

import com.vitorpamplona.amethyst.commons.clink.ClinkOfferFlow
import com.vitorpamplona.amethyst.commons.clink.NostrClientClinkTransport
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.tor.MoneyOpRelayRouting
import com.vitorpamplona.quartz.experimental.clink.offers.OfferResponse
import com.vitorpamplona.quartz.experimental.clink.pointers.NOffer

/**
 * The app's entry to [ClinkOfferFlow]: the account's relay client as the transport. UI checks a
 * `bolt11` with [com.vitorpamplona.amethyst.commons.clink.OfferInvoiceAmount.check] before the
 * pay path takes it ([ClinkOfferFlow.fetchInvoice] does both).
 */
object ClinkOfferPayer {
    const val DEFAULT_TIMEOUT_MS = ClinkOfferFlow.DEFAULT_TIMEOUT_MS

    fun transport(
        account: Account,
        moneyOpRelays: MoneyOpRelayRouting,
    ) = NostrClientClinkTransport(account.client, moneyOpRelays)

    /**
     * @param amountSats overrides the pointer's embedded price (required for spontaneous offers).
     * @return the decrypted response, or null if no usable reply arrived before [timeoutMs] (or
     *   the pointer carried no relay to reach).
     */
    suspend fun requestInvoice(
        account: Account,
        moneyOpRelays: MoneyOpRelayRouting,
        offer: NOffer,
        amountSats: Long? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): OfferResponse? = (ClinkOfferFlow.request(transport(account, moneyOpRelays), offer, amountSats, timeoutMs = timeoutMs) as? ClinkOfferFlow.Reply.Answered)?.response
}
