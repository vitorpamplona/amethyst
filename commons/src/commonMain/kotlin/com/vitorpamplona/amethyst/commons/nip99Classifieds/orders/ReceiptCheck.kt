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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentProblem
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag

/** How far a proof goes. None of them confirms an order: the merchant does. */
enum class ProofVerdict {
    /**
     * The preimage belongs to an invoice this merchant asked this buyer to pay, for that amount: only
     * its payment reveals it.
     */
    MATCHES_MY_INVOICE,

    /** Nothing here disproves it, and nothing proves it: look in the wallet, the explorer or the mint. */
    CHECK_YOURSELF,

    /** It proves nothing, whatever it says. */
    DOES_NOT_PROVE_IT,
}

enum class ProofDoubt {
    /** I never asked for that invoice. Anybody can make an invoice and know its secret. */
    NOT_MY_INVOICE,

    /** The receipt's amount is not what the request asked for. */
    AMOUNT_IS_NOT_THE_REQUESTED,

    /** The invoice left the amount open, so its secret doesn't say how much was paid. */
    INVOICE_WITHOUT_AMOUNT,

    /** Another receipt carries the same proof. */
    ALREADY_USED,

    /** Ecash is money only once it is redeemed. */
    NOT_REDEEMED,
}

@Immutable
data class ProofCheck(
    val proof: PaymentProofTag,
    val verdict: ProofVerdict,
    val problems: Set<PaymentProblem>,
    val doubts: Set<ProofDoubt>,
)

/**
 * What a merchant can tell about a receipt with no wallet and no network. Confirming stays a
 * decision of theirs: nothing sends "confirmed" from here.
 */
@Immutable
data class ReceiptCheck(
    val receipt: PaymentReceiptEvent,
    val amountInSats: Long?,
    val proofs: List<ProofCheck>,
) {
    val best: ProofVerdict get() = proofs.minByOrNull { it.verdict.ordinal }?.verdict ?: ProofVerdict.DOES_NOT_PROVE_IT

    companion object {
        /** [otherUsesOf] says which other receipts carry a proof, by its identity: [OrderBook.otherUsesOf]. */
        fun of(
            receipt: PaymentReceiptEvent,
            order: MarketOrder,
            otherUsesOf: (identity: String) -> Set<String> = { emptySet() },
        ): ReceiptCheck = ReceiptCheck(receipt, receipt.amountInSats(), receipt.paymentProofs().map { check(it, receipt, order, otherUsesOf) })

        private fun check(
            proof: PaymentProofTag,
            receipt: PaymentReceiptEvent,
            order: MarketOrder,
            otherUsesOf: (identity: String) -> Set<String>,
        ): ProofCheck {
            val problems = OrderMoneyChecks.ofProof(receipt, proof)
            val doubts = LinkedHashSet<ProofDoubt>()
            val uses = otherUsesOf(proof.identity()) + order.receipts.filter { other -> other.paymentProofs().any { it.identity() == proof.identity() } }.map { it.id }
            if (uses.any { it != receipt.id }) doubts.add(ProofDoubt.ALREADY_USED)

            val request = order.requests.firstOrNull { proof.medium == PaymentMedium.LIGHTNING && it.asksForInvoice(proof.reference) }
            if (proof.medium == PaymentMedium.LIGHTNING) {
                if (request == null) {
                    doubts.add(ProofDoubt.NOT_MY_INVOICE)
                } else if (request.amountInSats() != receipt.amountInSats()) {
                    doubts.add(ProofDoubt.AMOUNT_IS_NOT_THE_REQUESTED)
                }
                val invoice = LnInvoiceUtil.parseInvoice(proof.reference.withoutLightningScheme())
                if (invoice != null && invoice.amountMsat == null) doubts.add(ProofDoubt.INVOICE_WITHOUT_AMOUNT)
            } else {
                if (proof.medium == PaymentMedium.ECASH || proof.medium == PaymentMedium.LNURLCASH) doubts.add(ProofDoubt.NOT_REDEEMED)
                if (order.requests.none { it.amountInSats() == receipt.amountInSats() }) doubts.add(ProofDoubt.AMOUNT_IS_NOT_THE_REQUESTED)
            }

            val verdict =
                when {
                    problems.isNotEmpty() && !OrderMoneyChecks.leaveOpen(problems) -> ProofVerdict.DOES_NOT_PROVE_IT
                    doubts.isEmpty() && OrderMoneyChecks.provesPayment(receipt, proof, request?.amountInSats()) -> ProofVerdict.MATCHES_MY_INVOICE
                    else -> ProofVerdict.CHECK_YOURSELF
                }
            return ProofCheck(proof, verdict, problems, doubts)
        }

        private fun PaymentRequestEvent.asksForInvoice(invoice: String): Boolean {
            val wanted = invoice.withoutLightningScheme()
            return paymentOptions().any { it.bolt11()?.equals(wanted, ignoreCase = true) == true }
        }
    }
}
