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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderRole
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderStatusEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.ShippingUpdateEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.UnrecognizedOrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus

/** The order of an order's messages: when their authors wrote them, then by id. Arrival says nothing. */
val OrderMessageOrder: Comparator<OrderMessageEvent> = compareBy<OrderMessageEvent> { it.createdAt }.thenBy { it.id }

/**
 * Whether this receipt may stand for a payment: one of its proofs is not plainly false. One that
 * is (a preimage of another invoice) says nothing about the order being paid.
 */
fun PaymentReceiptEvent.claimsPayment(): Boolean = paymentProofs().any { proof -> !OrderMoneyChecks.isDisproved(this, proof) }

/**
 * Turns an order's messages into its state. Pure: the same messages in any order, with any
 * repeats, give the same [MarketOrder].
 */
object OrderReducer {
    /**
     * The orders [messages] are about. A creation settles who the buyer is. With none seen, the
     * oldest message's usual author does, which is only a guess until the creation arrives.
     * Messages must be of one conversation: the same two people and the same order id.
     *
     * An id names one order between two people. When the counterpart answers an order [me] placed
     * with one of the same id the other way around, mine stands: with both, one message could move two orders.
     */
    fun keysOf(
        messages: Collection<OrderMessageEvent>,
        me: HexKey,
    ): List<OrderKey> {
        val created = messages.filterIsInstance<OrderCreationEvent>().mapNotNull { it.orderKey() }.distinct()
        if (created.isNotEmpty()) return created.filter { it.buyer == me }.ifEmpty { created }
        // A cancellation or an unknown type can come from either side; anything else names its author's role.
        val sorted = messages.sortedWith(OrderMessageOrder)
        val telling = sorted.firstOrNull { !(it is OrderStatusEvent && it.isCancellation()) && it !is UnrecognizedOrderMessageEvent } ?: sorted.firstOrNull()
        return listOfNotNull(telling?.orderKey())
    }

    /**
     * [chosen] is the id of the creation the merchant answered or chose. Without it the earliest one
     * counts, and the ones that ask for something else are [MarketOrder.versions].
     * [unconfirmed] are the creations of mine that no relay said it has.
     */
    fun reduce(
        key: OrderKey,
        messages: Collection<OrderMessageEvent>,
        me: HexKey,
        chosen: HexKey? = null,
        unconfirmed: Set<HexKey> = emptySet(),
    ): MarketOrder {
        val sorted = messages.filter { it.isBetweenPartiesOf(key) }.distinctBy { it.id }.sortedWith(OrderMessageOrder)
        val creations = sorted.filterIsInstance<OrderCreationEvent>().filter { it.isAuthorizedIn(key) }
        val settled = creations.firstOrNull { it.id == chosen }
        val state =
            State(
                key,
                creation = settled ?: creations.firstOrNull(),
                claimed = sorted.any { it is PaymentReceiptEvent && it.counts(key) && it.claimsPayment() },
            )
        val timeline = sorted.map { OrderTimelineEntry(it, state.apply(it)) }

        return MarketOrder(
            key = key,
            me = me,
            creation = state.creation,
            status = state.status,
            statusMessage = state.statusMessage,
            unsupportedStatus = state.unsupportedStatus,
            cancellation = state.cancellation,
            shipping = state.shipping,
            requests = state.requests.asReversed().toList(),
            serviceRequests = state.serviceRequests.asReversed().toList(),
            receipts = state.receipts.asReversed().toList(),
            timeline = timeline,
            versions = if (settled != null) emptyList() else versionsOf(creations, isChosenMissing = chosen != null),
            isUnconfirmed = state.creation?.id in unconfirmed && sorted.none { it.pubKey == key.merchant },
        )
    }

    /** One sent twice as it was is not two versions. A chosen one that isn't loaded may differ from all that are. */
    private fun versionsOf(
        creations: List<OrderCreationEvent>,
        isChosenMissing: Boolean,
    ): List<OrderCreationEvent> {
        val versions = creations.distinctBy { it.content to it.tags.map { tag -> tag.toList() } }
        return if (versions.size > 1 || isChosenMissing) versions else emptyList()
    }

    private fun PaymentReceiptEvent.counts(key: OrderKey) = isAuthorizedIn(key) && amountInSats() != null && paymentProofs().isNotEmpty()

    private class State(
        val key: OrderKey,
        val creation: OrderCreationEvent?,
        /** The buyer says they paid, wherever their clock put it: a cancellation must not hide that. */
        val claimed: Boolean,
    ) {
        var status: OrderStatus? = null
        var statusMessage: OrderStatusEvent? = null
        var unsupportedStatus: String? = null
        var cancellation: OrderCancellation? = null
        var shipping: ShippingUpdateEvent? = null
        val requests = ArrayList<PaymentRequestEvent>()
        val serviceRequests = ArrayList<PaymentRequestEvent>()
        val receipts = ArrayList<PaymentReceiptEvent>()

        private val confirmed get() = status != null && status != OrderStatus.PENDING && status != OrderStatus.CANCELLED

        /** Null when [message] counted. */
        fun apply(message: OrderMessageEvent): IgnoredReason? =
            when (message) {
                is OrderCreationEvent -> create(message)
                is PaymentRequestEvent -> request(message)
                is OrderStatusEvent -> status(message)
                is ShippingUpdateEvent -> ship(message)
                is PaymentReceiptEvent -> receipt(message)
                else -> IgnoredReason.UNSUPPORTED
            }

        private fun create(message: OrderCreationEvent): IgnoredReason? {
            if (!message.isAuthorizedIn(key)) return IgnoredReason.WRONG_ROLE
            return if (message.id == creation?.id) null else IgnoredReason.REPEATED_ORDER
        }

        private fun request(message: PaymentRequestEvent): IgnoredReason? {
            if (message.isServiceAssistedIn(key)) {
                serviceRequests.add(message)
                return IgnoredReason.WRONG_ROLE
            }
            if (!message.isAuthorizedIn(key)) return IgnoredReason.WRONG_ROLE
            if (message.amountInSats() == null || message.paymentOptions().isEmpty()) return IgnoredReason.MALFORMED
            if (status == OrderStatus.CANCELLED) return IgnoredReason.AFTER_CANCELLATION
            requests.add(message)
            return null
        }

        private fun receipt(message: PaymentReceiptEvent): IgnoredReason? {
            if (!message.isAuthorizedIn(key)) return IgnoredReason.WRONG_ROLE
            if (message.amountInSats() == null || message.paymentProofs().isEmpty()) return IgnoredReason.MALFORMED
            receipts.add(message)
            return null
        }

        private fun ship(message: ShippingUpdateEvent): IgnoredReason? {
            if (!message.isAuthorizedIn(key)) return IgnoredReason.WRONG_ROLE
            if (message.statusCode() == null) return IgnoredReason.MALFORMED
            if (message.status() == null) return IgnoredReason.UNSUPPORTED
            shipping = message
            return null
        }

        private fun status(message: OrderStatusEvent): IgnoredReason? {
            val author = key.roleOf(message.pubKey) ?: return IgnoredReason.WRONG_ROLE
            val code = message.statusCode() ?: return IgnoredReason.MALFORMED
            val next = message.status()
            if (next == null) {
                if (author != OrderRole.MERCHANT) return IgnoredReason.WRONG_ROLE
                if (status != OrderStatus.CANCELLED) unsupportedStatus = code
                return IgnoredReason.UNSUPPORTED
            }
            if (!message.isAuthorizedIn(key)) return IgnoredReason.WRONG_ROLE
            if (next == OrderStatus.CANCELLED) return cancel(message, author)

            if (status == OrderStatus.CANCELLED) return IgnoredReason.AFTER_CANCELLATION
            if ((status?.ordinal ?: -1) > next.ordinal) return IgnoredReason.BACKWARDS
            status = next
            statusMessage = message
            unsupportedStatus = null
            return null
        }

        private fun cancel(
            message: OrderStatusEvent,
            author: OrderRole,
        ): IgnoredReason? {
            if (status == OrderStatus.CANCELLED) return IgnoredReason.AFTER_CANCELLATION
            val paid = claimed || confirmed
            cancellation = OrderCancellation(author, message, afterPayment = paid)
            if (!paid) {
                status = OrderStatus.CANCELLED
                statusMessage = message
                unsupportedStatus = null
            }
            return null
        }
    }
}
