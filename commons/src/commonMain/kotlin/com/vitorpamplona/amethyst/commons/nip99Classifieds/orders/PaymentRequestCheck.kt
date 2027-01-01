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
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderRole
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentProblem
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.utils.TimeUtils

/** Why nothing in a payment request may be paid. */
enum class RequestBlocker {
    /** The buyer did not place this order, or it has not arrived here. */
    UNKNOWN_ORDER,
    NOT_THE_BUYER,

    /** Somebody else wrote it, the buyer's own service included. */
    NOT_FROM_THE_MERCHANT,
    MALFORMED,
    EXPIRED,
    CANCELLED,

    /** A receipt already answers it. */
    ALREADY_PAID,

    /** No way to pay it is one that can be paid: each option says why. */
    NO_USABLE_OPTION,
}

/** What the buyer has to accept before paying a request that can be paid. */
enum class RequestWarning {
    /** The merchant asks for another total than the order proposed. */
    TOTAL_CHANGED,

    /** Another live request of this order asks for another amount or pays somewhere else. */
    REQUESTS_DIFFER,

    /** The buyer already sent a receipt for this order, and this request came later. */
    PAID_BEFORE,

    /** Somebody asked to cancel after a payment. */
    CANCELLATION_ASKED,

    /** The payments saved here were damaged, and this order is from before: only the buyer's wallet knows whether it is paid. */
    SAVED_PAYMENTS_LOST,
}

/** One way to pay, checked. It can be paid when [problems] is empty. */
@Immutable
data class PaymentOptionCheck(
    val option: PaymentOptionTag,
    val problems: Set<PaymentProblem>,
    /** The earlier of the request's end and the invoice's own. */
    val expiresAt: Long?,
) {
    val medium: PaymentMedium? get() = option.medium
    val isPayable: Boolean get() = problems.isEmpty()
}

/** A merchant's payment request, checked against the order it is for, at one moment. Check it again right before paying. */
@Immutable
data class PaymentRequestCheck(
    val request: PaymentRequestEvent,
    val amountInSats: Long?,
    val blockers: Set<RequestBlocker>,
    val warnings: Set<RequestWarning>,
    val options: List<PaymentOptionCheck>,
) {
    val isPayable: Boolean get() = blockers.isEmpty()

    /** The buyer has to say yes to [warnings] first. */
    val needsConfirmation: Boolean get() = isPayable && warnings.isNotEmpty()

    fun option(option: PaymentOptionTag): PaymentOptionCheck? = options.firstOrNull { it.option == option }

    companion object {
        fun of(
            request: PaymentRequestEvent,
            order: MarketOrder?,
            now: Long = TimeUtils.now(),
        ): PaymentRequestCheck {
            val options = request.paymentOptions().map { PaymentOptionCheck(it, OrderMoneyChecks.ofOption(request, it, now), request.expiresAt(it)) }
            val blockers = LinkedHashSet<RequestBlocker>()

            if (request.problems().any { it.stopsPayment() }) blockers.add(RequestBlocker.MALFORMED)
            if (options.isNotEmpty() && options.all { PaymentProblem.EXPIRED in it.problems }) {
                blockers.add(RequestBlocker.EXPIRED)
            } else if (options.none { it.isPayable }) {
                blockers.add(RequestBlocker.NO_USABLE_OPTION)
            }

            val warnings = LinkedHashSet<RequestWarning>()
            if (order?.creation == null) {
                blockers.add(RequestBlocker.UNKNOWN_ORDER)
            } else {
                if (order.myRole != OrderRole.BUYER) blockers.add(RequestBlocker.NOT_THE_BUYER)
                if (!request.isAuthorizedIn(order.key)) blockers.add(RequestBlocker.NOT_FROM_THE_MERCHANT)
                if (order.isCancelled) blockers.add(RequestBlocker.CANCELLED)
                if (order.isAnswered(request)) {
                    blockers.add(RequestBlocker.ALREADY_PAID)
                } else if (order.hasPaymentClaim || order.isConfirmed) {
                    warnings.add(RequestWarning.PAID_BEFORE)
                }
                if (order.cancellation != null && !order.isCancelled) warnings.add(RequestWarning.CANCELLATION_ASKED)
                if (order.proposedSats != request.amountInSats()) warnings.add(RequestWarning.TOTAL_CHANGED)
                if (order.liveRequests(now).any { it.id != request.id && it.asksFor() != request.asksFor() }) warnings.add(RequestWarning.REQUESTS_DIFFER)
            }

            return PaymentRequestCheck(request, request.amountInSats(), blockers, warnings, options)
        }

        /** A missing subject stops nothing; an amount or an expiry that cannot be read does. */
        private fun OpenMarketsProblem.stopsPayment(): Boolean =
            when (this) {
                is OpenMarketsProblem.Missing -> tagName != SUBJECT

                is OpenMarketsProblem.Repeated -> tagName != SUBJECT

                // One unreadable way to pay does not spoil the others.
                is OpenMarketsProblem.Malformed -> tagName != SUBJECT && tagName != PaymentOptionTag.TAG_NAME

                else -> true
            }

        private const val SUBJECT = "subject"

        /** The amount and every destination: what makes two requests ask for different money. */
        private fun PaymentRequestEvent.asksFor(): Pair<Long?, Set<String>> = amountInSats() to paymentOptions().mapTo(HashSet()) { "${it.mediumCode}:${it.request.trim()}" }
    }
}
