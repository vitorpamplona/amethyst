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

import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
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
    /** What by itself shows that a proof is not a payment. A missing or uncheckable proof is still a claim. */
    private val DISPROVES = setOf(PaymentProblem.INVALID_INVOICE, PaymentProblem.WRONG_NETWORK, PaymentProblem.AMOUNT_DIFFERS, PaymentProblem.PREIMAGE_DIFFERS, PaymentProblem.NO_AMOUNT)

    /** What leaves a proof unproven, and not wrong. */
    private val LEAVES_OPEN = setOf(PaymentProblem.NOT_CHECKABLE, PaymentProblem.NO_PROOF)

    /** Why [option] of [request] must not be paid. */
    fun ofOption(
        request: PaymentRequestEvent,
        option: PaymentOptionTag,
        now: Long,
    ): Set<PaymentProblem> {
        val problems = LinkedHashSet(request.optionProblems(option, now))
        if (request.amountInSats() == null) problems.add(PaymentProblem.NO_AMOUNT)
        when (option.medium) {
            PaymentMedium.LIGHTNING -> if (option.bolt11() == null && option.lightningAddress() == null) problems.add(PaymentProblem.INVALID_INVOICE)
            null -> problems.add(PaymentProblem.NOT_CHECKABLE)
            else -> if (option.request.isBlank()) problems.add(PaymentProblem.NOT_CHECKABLE)
        }
        return problems
    }

    /** Why [invoice], fetched to pay [sats], must not be paid. */
    fun ofInvoice(
        invoice: String,
        sats: Long,
        now: Long,
        requestExpiration: Long? = null,
    ): Set<PaymentProblem> = checkInvoice(invoice, sats, now, requestExpiration)

    /** What the numbers of [proof] themselves say against it. Nothing found is not a verified payment: see [provesPayment]. */
    fun ofProof(
        receipt: PaymentReceiptEvent,
        proof: PaymentProofTag,
    ): Set<PaymentProblem> = receipt.proofProblems(proof)

    fun disprove(problems: Set<PaymentProblem>) = problems.any { it in DISPROVES }

    fun leaveOpen(problems: Set<PaymentProblem>) = problems.isNotEmpty() && problems.all { it in LEAVES_OPEN }

    /**
     * Whether [proof] shows that an invoice of exactly [requestedSats], what the merchant asked
     * for, was paid, and the receipt says the same amount. The merchant still has to look: a
     * preimage says that somebody paid, not that the money is in their wallet.
     */
    fun provesPayment(
        receipt: PaymentReceiptEvent,
        proof: PaymentProofTag,
        requestedSats: Long?,
    ): Boolean {
        if (requestedSats == null || receipt.amountInSats() != requestedSats || proof.medium != PaymentMedium.LIGHTNING) return false
        val invoiced = LnInvoiceUtil.parseInvoice(proof.reference.withoutLightningScheme())?.amountMsat ?: return false
        return invoiced % MSATS == 0L && invoiced / MSATS == requestedSats && ofProof(receipt, proof).isEmpty()
    }

    private const val MSATS = 1000L
}

private const val SCHEME = "lightning:"

internal fun String.withoutLightningScheme() = trim().let { if (it.startsWith(SCHEME, ignoreCase = true)) it.substring(SCHEME.length) else it }
