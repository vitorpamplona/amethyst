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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.orders

import com.vitorpamplona.amethyst.commons.service.InvoiceOutcome
import com.vitorpamplona.amethyst.commons.service.nwc.NwcResult
import com.vitorpamplona.amethyst.commons.service.nwc.NwcWalletService
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcErrorCode
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcTransactionState

/**
 * What [wallet] says became of [bolt11], by `lookup_invoice`; null when it doesn't know. A wallet without
 * that method is asked to pay the same invoice again ([payAgain], that wallet alone), which it refuses
 * when it already did, so its refusal says nothing. [payAgain] answers null when that must not be asked.
 */
suspend fun NwcWalletService.outcomeOf(
    wallet: Nip47WalletConnect.Nip47URINorm,
    bolt11: String,
    payAgain: suspend () -> InvoiceOutcome?,
): InvoiceOutcome? {
    val answer = lookup(wallet, bolt11)
    return when {
        answer is NwcResult.Ok -> {
            val payment = answer.value
            when {
                payment == null -> null
                payment.settled_at != null || NwcTransactionState.isSettled(payment.state) -> InvoiceOutcome.Paid(payment.preimage)
                NwcTransactionState.isFailed(payment.state) -> InvoiceOutcome.Refused(null)
                else -> null
            }
        }

        answer is NwcResult.NotSupported || (answer is NwcResult.WalletError && answer.code in NO_LOOKUP) -> {
            payAgain().takeIf { it !is InvoiceOutcome.Refused }
        }

        else -> {
            null
        }
    }
}

private val NO_LOOKUP = setOf(NwcErrorCode.NOT_IMPLEMENTED.name, NwcErrorCode.RESTRICTED.name)
