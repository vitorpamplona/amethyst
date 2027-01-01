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

import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentProblem
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.checkInvoice
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag

/**
 * The one place that asks Quartz about invoices, payment options and proofs. Money moves only when
 * nothing is wrong: a problem this app doesn't know stops a payment like the ones it does.
 */
internal object OrderMoneyChecks {
    /** What shows by itself that nothing was paid with a proof, whatever the amounts say. */
    private val DISPROVES = setOf(PaymentProblem.INVALID_INVOICE, PaymentProblem.WRONG_NETWORK, PaymentProblem.PREIMAGE_DIFFERS)

    /** What leaves a proof unproven, and not wrong: money may have arrived, so the merchant looks. */
    private val LEAVES_OPEN = setOf(PaymentProblem.NOT_CHECKABLE, PaymentProblem.NO_PROOF, PaymentProblem.AMOUNT_NOT_PROVEN, PaymentProblem.RECEIPT_AMOUNT_DIFFERS)

    /**
     * Why [option] of [request] must not be paid. Quartz can't check ecash, fiat, an LNURL or a BOLT12
     * offer; paying those is a person's decision in this app: ecash is asked about before it leaves the
     * wallet, and the rest is only shown to be paid somewhere else. A medium nobody here knows stays
     * unpayable, for the seller to explain.
     */
    fun ofOption(
        request: PaymentRequestEvent,
        option: PaymentOptionTag,
        now: Long,
    ): Set<PaymentProblem> {
        val problems = request.optionProblems(option, now)
        return if (option.medium != null && option.request.isNotBlank()) problems - PaymentProblem.NOT_CHECKABLE else problems
    }

    /** Why [invoice], fetched to pay [sats], must not be paid. */
    fun ofInvoice(
        invoice: String,
        sats: Long,
        now: Long,
        requestExpiration: Long? = null,
    ): Set<PaymentProblem> = checkInvoice(invoice, sats, now, requestExpiration)

    /**
     * What is wrong with [proof] as a payment of [requestedSats]: what the merchant asked for, never
     * what the receipt says. Nothing asked for leaves nothing to compare with.
     */
    fun ofProof(
        receipt: PaymentReceiptEvent,
        proof: PaymentProofTag,
        requestedSats: Long?,
    ): Set<PaymentProblem> = if (requestedSats == null) setOf(PaymentProblem.NO_AMOUNT) else receipt.proofProblems(proof, requestedSats)

    /** Whether [proof] shows by itself that nothing was paid. The amounts are the merchant's to look at: money that moved must not disappear. */
    fun isDisproved(
        receipt: PaymentReceiptEvent,
        proof: PaymentProofTag,
    ): Boolean = receipt.proofProblems(proof, 0).any { it in DISPROVES }

    fun leaveOpen(problems: Set<PaymentProblem>) = problems.isNotEmpty() && problems.all { it in LEAVES_OPEN }

    /**
     * The names under which [proof] counts once. A Bitcoin transaction may pay several addresses, so
     * it also goes by its id alone: the same one in two receipts is worth a second look.
     */
    fun identitiesOf(proof: PaymentProofTag): Set<String> {
        val txid = if (proof.medium == PaymentMedium.BITCOIN) proof.proof?.trim()?.lowercase() else null
        return setOfNotNull(proof.identity(), txid?.let { "txid:$it" })
    }
}

private const val SCHEME = "lightning:"

internal fun String.withoutLightningScheme() = trim().let { if (it.startsWith(SCHEME, ignoreCase = true)) it.substring(SCHEME.length) else it }
