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
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderStatusEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.ShippingUpdateEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.newOrderId
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderAddress
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus

/**
 * What a buyer orders, before it is a message. [orderId] is made once per draft, so a second tap on
 * "send" cannot place a second order.
 */
@Immutable
data class OrderDraft(
    val merchant: HexKey,
    val items: List<OrderItemTag>,
    /** The total proposed, in sats. */
    val amountInSats: Long,
    val shippingOption: Address? = null,
    val address: OrderAddress? = null,
    val email: String? = null,
    val phone: String? = null,
    val notes: String = "",
    val orderId: String = newOrderId(),
)

/** The unsigned order messages, as the app and `amy order` both write them. Blank fields are left out. */
object OrderTemplates {
    fun order(
        draft: OrderDraft,
        createdAt: Long,
    ): EventTemplate<OrderCreationEvent> =
        OrderCreationEvent.build(
            merchant = PTag(draft.merchant),
            items = draft.items,
            amountInSats = draft.amountInSats,
            orderId = draft.orderId,
            shippingOption = draft.shippingOption,
            address = draft.address?.takeIf { it.toTags().isNotEmpty() },
            email = draft.email.filled(),
            phone = draft.phone.filled(),
            notes = draft.notes.trim(),
            createdAt = createdAt,
        )

    fun paymentRequest(
        key: OrderKey,
        amountInSats: Long,
        options: List<PaymentOptionTag>,
        expiresAt: Long?,
        message: String,
        createdAt: Long,
    ): EventTemplate<PaymentRequestEvent> = PaymentRequestEvent.build(PTag(key.buyer), key.orderId, amountInSats, options, expiresAt, message.trim(), createdAt = createdAt)

    /** [author] is the side that writes: the status goes to the other one. */
    fun status(
        key: OrderKey,
        author: HexKey,
        status: OrderStatus,
        message: String,
        createdAt: Long,
    ): EventTemplate<OrderStatusEvent> = OrderStatusEvent.build(PTag(key.counterpartOf(author)), key.orderId, status, message.trim(), createdAt = createdAt)

    fun shipping(
        key: OrderKey,
        status: ShippingStatus,
        tracking: String?,
        carrier: String?,
        eta: Long?,
        message: String,
        createdAt: Long,
    ): EventTemplate<ShippingUpdateEvent> = ShippingUpdateEvent.build(PTag(key.buyer), key.orderId, status, tracking.filled(), carrier.filled(), eta, message.trim(), createdAt = createdAt)

    fun receipt(
        key: OrderKey,
        amountInSats: Long,
        proofs: List<PaymentProofTag>,
        message: String,
        createdAt: Long,
    ): EventTemplate<PaymentReceiptEvent> = PaymentReceiptEvent.build(PTag(key.merchant), key.orderId, amountInSats, proofs, message.trim(), createdAt = createdAt)

    private fun String?.filled(): String? = this?.trim()?.ifEmpty { null }
}
