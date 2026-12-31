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
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderStatusEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.ShippingUpdateEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus

/**
 * What an order message says in one line, for a notification, a chat row or a chat bubble. Typed:
 * the front end words it. It never carries the address, the contact, an invoice or a proof, so it
 * is safe wherever a direct message's text is.
 */
@Immutable
sealed interface OrderMessageSummary {
    /** Someone wants to buy. */
    data class NewOrder(
        val items: Int,
        val amountInSats: Long?,
    ) : OrderMessageSummary

    data class PaymentAsked(
        val amountInSats: Long?,
    ) : OrderMessageSummary

    /** The buyer says they paid. Not proof. */
    data class PaymentClaimed(
        val amountInSats: Long?,
    ) : OrderMessageSummary

    data class StatusChanged(
        val status: OrderStatus,
    ) : OrderMessageSummary

    data class ShippingChanged(
        val status: ShippingStatus,
        val carrier: String?,
        val tracking: String?,
    ) : OrderMessageSummary

    /** A status or a type this app doesn't know, as written when there is one. */
    data class Unsupported(
        val code: String?,
    ) : OrderMessageSummary

    companion object {
        fun of(message: OrderMessageEvent): OrderMessageSummary =
            when (message) {
                is OrderCreationEvent -> NewOrder(message.items().size, message.amountInSats())
                is PaymentRequestEvent -> PaymentAsked(message.amountInSats())
                is PaymentReceiptEvent -> PaymentClaimed(message.amountInSats())
                is OrderStatusEvent -> message.status()?.let { StatusChanged(it) } ?: Unsupported(message.statusCode()?.take(MAX_CODE))
                is ShippingUpdateEvent -> message.status()?.let { ShippingChanged(it, message.carrier(), message.tracking()) } ?: Unsupported(message.statusCode()?.take(MAX_CODE))
                else -> Unsupported(null)
            }

        private const val MAX_CODE = 40
    }
}
