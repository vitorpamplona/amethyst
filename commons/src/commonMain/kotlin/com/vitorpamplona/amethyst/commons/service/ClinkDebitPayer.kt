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

import com.vitorpamplona.amethyst.commons.clink.ClinkDebitFlow
import com.vitorpamplona.amethyst.commons.clink.NostrClientClinkTransport
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.tor.MoneyOpRelayRouting
import com.vitorpamplona.quartz.experimental.clink.debits.DebitFrequency
import com.vitorpamplona.quartz.experimental.clink.debits.DebitResponse
import com.vitorpamplona.quartz.experimental.clink.pointers.NDebit

/**
 * The app's entry to [ClinkDebitFlow]: the account's signer and relay client. It MUST only be
 * invoked after an explicit user confirmation: a debit moves real sats.
 */
object ClinkDebitPayer {
    const val DEFAULT_TIMEOUT_MS = ClinkDebitFlow.DEFAULT_TIMEOUT_MS

    /**
     * Asks the wallet to pay [bolt11].
     *
     * @return the decrypted response (`res:"ok"` with optional preimage, or a `GFY`
     *   failure), or null if no usable reply arrived in time or the pointer carried no relay.
     */
    suspend fun payInvoice(
        account: Account,
        moneyOpRelays: MoneyOpRelayRouting,
        pointer: NDebit,
        bolt11: String,
        amountSats: Long? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): DebitResponse? = ClinkDebitFlow.payInvoice(NostrClientClinkTransport(account.client, moneyOpRelays), account.signer, pointer, bolt11, amountSats, timeoutMs).responseOrNull()

    /**
     * Asks the wallet to authorize a spending budget. Omit [frequency] for a one-time
     * budget; otherwise it recurs every `frequency` (day/week/month).
     */
    suspend fun requestBudget(
        account: Account,
        moneyOpRelays: MoneyOpRelayRouting,
        pointer: NDebit,
        amountSats: Long,
        frequency: DebitFrequency? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): DebitResponse? = ClinkDebitFlow.requestBudget(NostrClientClinkTransport(account.client, moneyOpRelays), account.signer, pointer, amountSats, frequency, timeoutMs).responseOrNull()
}
