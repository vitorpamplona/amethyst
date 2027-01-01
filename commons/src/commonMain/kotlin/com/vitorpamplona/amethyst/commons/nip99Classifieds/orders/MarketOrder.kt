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
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.OpenMarketsProblem
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderRole
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderStatusEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.ShippingUpdateEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import com.vitorpamplona.quartz.utils.TimeUtils

/** Why a message about an order did not change its state. It stays in the timeline either way. */
enum class IgnoredReason {
    /** Its author is not on the side of the order that may say this. */
    WRONG_ROLE,

    /** A status or a message type this app does not know. Show it as unsupported. */
    UNSUPPORTED,

    /** A required tag is missing, repeated or unreadable. */
    MALFORMED,

    /** The buyer already created this order; only one creation counts. */
    REPEATED_ORDER,

    /** The merchant said something further along before: an order does not move back. */
    BACKWARDS,

    /** The order was already cancelled, unpaid. */
    AFTER_CANCELLATION,
}

/** One message of an order. [ignored] is null when it counted. */
@Immutable
data class OrderTimelineEntry(
    val message: OrderMessageEvent,
    val ignored: IgnoredReason? = null,
)

/**
 * Somebody cancelled. [afterPayment]: a payment was already claimed or confirmed, so the
 * cancellation is only a wish. It never means the money came back.
 */
@Immutable
data class OrderCancellation(
    val by: OrderRole,
    val message: OrderStatusEvent,
    val afterPayment: Boolean,
)

/** What has to happen next in an order. [turn] is whose move it is, null when it is nobody's. */
enum class OrderStep(
    val turn: OrderRole?,
) {
    /** No relay said it has the order, so the merchant may not know of it: the buyer has to send it again. */
    SEND_AGAIN(OrderRole.BUYER),

    /** The order itself has not been seen, only messages about it. */
    ORDER_NOT_SEEN(null),

    /** The merchant has to answer the order with a payment request. */
    REQUEST_PAYMENT(OrderRole.MERCHANT),

    /** The buyer sent [MarketOrder.versions] that differ: the merchant has to choose one before anything else. */
    CHOOSE_VERSION(OrderRole.MERCHANT),

    /** No payment request can be paid any more, or ever could: the merchant has to send another. */
    RENEW_REQUEST(OrderRole.MERCHANT),

    PAY(OrderRole.BUYER),

    /** The buyer says they paid; the merchant has to check it and confirm. */
    VERIFY_PAYMENT(OrderRole.MERCHANT),

    /** Paid: the merchant has to prepare and send it. */
    SHIP(OrderRole.MERCHANT),

    /** On its way. */
    DELIVER(OrderRole.MERCHANT),

    /** Delivered; the merchant has to close the order. */
    COMPLETE(OrderRole.MERCHANT),

    /** Completed or cancelled. */
    CLOSED(null),
}

/** What one side may do now. The screens offer these and nothing else. */
enum class OrderAction {
    /** Send the order itself again, as it was. */
    SEND_AGAIN,
    PAY,

    /** Tell the merchant about a payment made elsewhere. */
    MARK_AS_PAID,
    CANCEL,
    ACKNOWLEDGE,
    REQUEST_PAYMENT,
    CONFIRM_PAYMENT,
    START_PROCESSING,
    COMPLETE,
    UPDATE_SHIPPING,
}

/** How many seconds another clock may run ahead: a message dated later than that has a wrong date. */
internal const val CLOCK_DRIFT = 15 * 60L

/** The most recently active at [now] first, and always in the same order: two buyers can use one order id in one second. */
fun newestOrderFirst(now: Long): Comparator<MarketOrder> =
    compareByDescending<MarketOrder> { it.activityAt(now) }
        .thenBy { it.key.orderId }
        .thenBy { it.key.buyer }
        .thenBy { it.key.merchant }

/**
 * An order as its messages tell it, as [me] sees it: made by [OrderReducer], never by hand.
 *
 * [creation] is null until the order itself arrives: requests and statuses may be seen first.
 */
@Immutable
data class MarketOrder(
    val key: OrderKey,
    val me: HexKey,
    val creation: OrderCreationEvent?,
    /** The merchant's newest status that counted, or CANCELLED. Null while the merchant said nothing. */
    val status: OrderStatus?,
    /** The message [status] came from. */
    val statusMessage: OrderStatusEvent?,
    /** The merchant's newest status when it is one this app does not know, as written. Show it as unsupported. */
    val unsupportedStatus: String?,
    val cancellation: OrderCancellation?,
    val shipping: ShippingUpdateEvent?,
    /** The merchant's payment requests, newest first. */
    val requests: List<PaymentRequestEvent>,
    /** Requests the buyer's own side wrote through a service. Never the merchant's word. */
    val serviceRequests: List<PaymentRequestEvent>,
    /** The buyer's receipts, newest first. Claims, not settlement. */
    val receipts: List<PaymentReceiptEvent>,
    /** Every message, oldest first. */
    val timeline: List<OrderTimelineEntry>,
    /**
     * The orders the buyer sent under this one id, when they ask for different things and nobody settled
     * which one counts; empty otherwise. Their dates are the buyer's own words, so nothing here tells
     * which came first: the merchant looks at them and calls [OrderActions.chooseVersion].
     */
    val versions: List<OrderCreationEvent> = emptyList(),
    /** I placed it, no relay said it has it, and the merchant said nothing about it: nothing is paid for it yet. */
    val isUnconfirmed: Boolean = false,
) {
    /** Then they have the order, whatever the relays said. */
    val hasMerchantSpoken: Boolean get() = timeline.any { it.message.pubKey == key.merchant }

    /** The merchant has to choose one of [versions]: until then [creation] is only one of them. */
    val hasConflict: Boolean get() = versions.isNotEmpty() && myRole == OrderRole.MERCHANT

    /** Null only for a key [me] is not part of. */
    val myRole: OrderRole? get() = key.roleOf(me)

    val counterpart: HexKey get() = key.counterpartOf(me)

    val items: List<OrderItemTag> get() = creation?.items() ?: emptyList()

    /** The newest shipping update that says how it travels: a plain "delivered" after it doesn't take the tracking away. */
    val shippingDetails: ShippingUpdateEvent?
        get() =
            timeline
                .lastOrNull { entry ->
                    val update = entry.message as? ShippingUpdateEvent
                    update != null && entry.ignored == null && (update.carrier() != null || update.tracking() != null || update.eta() != null)
                }?.message as? ShippingUpdateEvent

    /** The total the buyer proposed, in sats. */
    val proposedSats: Long? get() = creation?.amountInSats()

    /** What the merchant last asked for, in sats. */
    val requestedSats: Long? get() = requests.firstOrNull()?.amountInSats()

    val creationProblems: List<OpenMarketsProblem> get() = creation?.problems() ?: emptyList()

    val shippingStatus: ShippingStatus? get() = shipping?.status()

    /** The merchant says the money arrived. */
    val isConfirmed: Boolean get() = status == OrderStatus.CONFIRMED || status == OrderStatus.PROCESSING || status == OrderStatus.COMPLETED

    /** The buyer sent a receipt that is not plainly false. */
    val hasPaymentClaim: Boolean get() = receipts.any { it.claimsPayment() }

    /**
     * Whether a receipt answers [request]: it proves a payment of an invoice in it, or was written
     * after it. The invoice counts whatever the clocks say, so a request dated in the future cannot
     * make a paid order ask for money again.
     */
    fun isAnswered(request: PaymentRequestEvent): Boolean {
        val invoices = request.paymentOptions().mapNotNullTo(HashSet()) { it.bolt11()?.lowercase() }
        return receipts.any { receipt ->
            receipt.claimsPayment() &&
                (OrderMessageOrder.compare(receipt, request) > 0 || receipt.paymentProofs().any { it.reference.trim().lowercase() in invoices })
        }
    }

    /** The buyer's claim is the last word on the money: the merchant asked for nothing since. */
    val isAwaitingVerification: Boolean get() = !isConfirmed && hasPaymentClaim && requests.all { isAnswered(it) }

    /** Cancelled before any payment: final. */
    val isCancelled: Boolean get() = status == OrderStatus.CANCELLED

    val isClosed: Boolean get() = isCancelled || status == OrderStatus.COMPLETED

    val createdAt: Long get() = creation?.createdAt ?: timeline.firstOrNull()?.message?.createdAt ?: 0L

    val lastActivityAt: Long get() = timeline.lastOrNull()?.message?.createdAt ?: 0L

    /** [lastActivityAt] without what is dated after [now], which would keep an order first for years. 0 when all of it is. */
    fun activityAt(now: Long): Long = timeline.lastOrNull { it.message.createdAt <= now + CLOCK_DRIFT }?.message?.createdAt ?: 0L

    /** The requests with a way to pay at [now] that no receipt answers, newest first. */
    fun liveRequests(now: Long = TimeUtils.now()): List<PaymentRequestEvent> =
        if (isClosed) {
            emptyList()
        } else {
            requests.filter { request -> !isAnswered(request) && request.paymentOptions().any { OrderMoneyChecks.ofOption(request, it, now).isEmpty() } }
        }

    fun nextStep(now: Long = TimeUtils.now()): OrderStep =
        when {
            isClosed -> {
                OrderStep.CLOSED
            }

            hasConflict -> {
                OrderStep.CHOOSE_VERSION
            }

            isConfirmed -> {
                when (shippingStatus) {
                    null, ShippingStatus.PROCESSING -> OrderStep.SHIP
                    ShippingStatus.SHIPPED, ShippingStatus.EXCEPTION -> OrderStep.DELIVER
                    ShippingStatus.DELIVERED -> OrderStep.COMPLETE
                }
            }

            creation == null -> {
                OrderStep.ORDER_NOT_SEEN
            }

            isUnconfirmed -> {
                OrderStep.SEND_AGAIN
            }

            isAwaitingVerification -> {
                OrderStep.VERIFY_PAYMENT
            }

            requests.isEmpty() -> {
                OrderStep.REQUEST_PAYMENT
            }

            liveRequests(now).isEmpty() -> {
                OrderStep.RENEW_REQUEST
            }

            else -> {
                OrderStep.PAY
            }
        }

    /** What [me] may do now. */
    fun actions(now: Long = TimeUtils.now()): Set<OrderAction> =
        when (myRole) {
            OrderRole.BUYER -> buyerActions(now)
            OrderRole.MERCHANT -> merchantActions()
            null -> emptySet()
        }

    private fun buyerActions(now: Long): Set<OrderAction> =
        buildSet {
            if (isClosed || creation == null) return@buildSet
            if (isUnconfirmed) add(OrderAction.SEND_AGAIN)
            if (!isUnconfirmed && !isConfirmed && !isAwaitingVerification) {
                if (liveRequests(now).isNotEmpty()) add(OrderAction.PAY)
                if (requests.isNotEmpty()) add(OrderAction.MARK_AS_PAID)
            }
            if (cancellation?.by != OrderRole.BUYER) add(OrderAction.CANCEL)
        }

    private fun merchantActions(): Set<OrderAction> =
        buildSet {
            if (isClosed) {
                // A completed order may still need a late "delivered".
                if (status == OrderStatus.COMPLETED) add(OrderAction.UPDATE_SHIPPING)
                return@buildSet
            }
            if (creation == null) return@buildSet
            if (hasConflict) {
                if (cancellation?.by != OrderRole.MERCHANT) add(OrderAction.CANCEL)
                return@buildSet
            }
            if (status == null) add(OrderAction.ACKNOWLEDGE)
            if (isConfirmed) {
                if (status == OrderStatus.CONFIRMED) add(OrderAction.START_PROCESSING)
                add(OrderAction.COMPLETE)
                add(OrderAction.UPDATE_SHIPPING)
            } else {
                add(OrderAction.REQUEST_PAYMENT)
                add(OrderAction.CONFIRM_PAYMENT)
            }
            if (cancellation?.by != OrderRole.MERCHANT) add(OrderAction.CANCEL)
        }
}
