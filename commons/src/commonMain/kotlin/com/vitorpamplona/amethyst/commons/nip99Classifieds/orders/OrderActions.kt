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

import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17DmSender
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderRole
import com.vitorpamplona.quartz.nip99Classifieds.orders.checkInvoice
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * A message that was handed to the relays. [message] is the unsigned rumor both sides read under the
 * same id; in the app its delivery, relay by relay, is `Account.chatDeliveryTracker`'s for that id.
 */
class OrderSent(
    val key: OrderKey,
    val message: OrderMessageEvent,
    val wraps: List<GiftWrapEvent>,
    /**
     * Whether a relay said it has the other person's copy. False means it is only queued on this device,
     * and lost if the app closes now: show it as not sent, and send it again with [OrderActions.resend].
     */
    val isAccepted: Boolean,
)

/**
 * The moves on an order, for the app and `amy order`: each builds one unsigned message, shows it in
 * [book] and sends it through [sender], gift-wrapped to the other side and to ourselves, over the
 * relays a direct message to them would use.
 *
 * A move the order doesn't allow, or with NIP-17 off, throws [UserNoticeException] with a
 * [MarketNotice], and nothing is sent. A failed send throws too, and [resend] tries the same message again.
 */
class OrderActions(
    private val me: HexKey,
    private val book: OrderBook,
    private val sender: Nip17DmSender,
    /** Writes down which creation of an order counts, so that it still does after a restart. */
    private val keepVersion: suspend (OrderKey, HexKey) -> Unit = { _, _ -> },
    /** Writes down an order no relay said it has, and drops it once one does: a restart must not lose it. */
    private val keepUnconfirmed: suspend (order: OrderCreationEvent, isConfirmed: Boolean) -> Unit = { _, _ -> },
    private val now: () -> Long = TimeUtils::now,
) {
    /**
     * The merchant says which of an order's [MarketOrder.versions] counts. Sends nothing.
     * @throws UserNoticeException when [version] is not one of them.
     */
    suspend fun chooseVersion(
        key: OrderKey,
        version: HexKey,
    ) {
        val order = book[key] ?: refuse(MarketNotice.OrderNotFound)
        if (!order.hasConflict || order.versions.none { it.id == version }) refuse(MarketNotice.NotPossibleNow)
        keepVersion(key, version)
        book.settle(mapOf(key to version))
    }

    private val accepted = MutableStateFlow<Set<HexKey>>(emptySet())

    /**
     * Whether the merchant can have the order I placed: they answered it, or a relay took it. When neither
     * is known, it is sent once more. Nothing is paid for an order that never left this device.
     */
    suspend fun isPlaced(key: OrderKey): Boolean {
        val order = book[key] ?: return false
        val creation = order.creation ?: return false
        if (creation.id in accepted.value || order.hasMerchantSpoken) return true
        return resend(creation).isAccepted
    }

    /** Sends the order. The same draft can't be placed twice. It is placed only once [OrderSent.isAccepted]. */
    suspend fun place(draft: OrderDraft): OrderSent {
        if (draft.merchant == me) refuse(MarketNotice.OwnListing)
        val key = OrderKey(me, draft.merchant, draft.orderId)
        if (book[key]?.creation != null || book[key.swapped()] != null) refuse(MarketNotice.NotPossibleNow)
        return untilTaken({ book[key]?.creation }) { onSending -> send(key, OrderTemplates.order(draft, now()), onSending) }
    }

    /**
     * Runs [send] for the order [creation] gives once it is written. However that ends, also when the
     * screen that sent it is gone, the order is [MarketOrder.isUnconfirmed] until a relay takes it.
     */
    private suspend fun untilTaken(
        creation: () -> OrderCreationEvent?,
        send: suspend (onSending: suspend () -> Unit) -> OrderSent,
    ): OrderSent =
        try {
            send { creation()?.let { keep(it, isConfirmed = false) } }
        } finally {
            creation()?.let { if (it.id !in accepted.value) book.setConfirmed(it, false) }
        }

    private suspend fun keep(
        order: OrderCreationEvent,
        isConfirmed: Boolean,
    ) {
        try {
            keepUnconfirmed(order, isConfirmed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not a reason to hold the order back: only a restart would lose it.
            Log.w("OrderActions", "Could not write down an order that waits for a relay", e)
        }
    }

    private suspend fun confirmed(order: OrderCreationEvent) {
        accepted.update { it + order.id }
        // The book last: watchUnconfirmed starts over when it changes, which would stop the write.
        keep(order, isConfirmed = true)
        book.setConfirmed(order, true)
    }

    /**
     * Confirms the orders that wait for a relay when one takes them after all, or the merchant answers:
     * the relay client sends them on its own once it is connected again. Runs as long as the account does.
     */
    suspend fun watchUnconfirmed() {
        book.unconfirmed.collectLatest { orders ->
            coroutineScope {
                orders.values.forEach { order ->
                    val key = order.orderKey() ?: return@forEach
                    launch {
                        combine(sender.acceptance(order.id), book.orderFlow(key)) { taken, current -> taken || current?.hasMerchantSpoken == true }.first { it }
                        confirmed(order)
                    }
                }
            }
        }
    }

    /** Whether a relay the other side reads has [message], for as long as it is collected: it may take it late. */
    fun acceptance(message: OrderMessageEvent): Flow<Boolean> = sender.acceptance(message.id)

    /** Either side cancels. After a payment this only says so: it moves no money. */
    suspend fun cancel(
        key: OrderKey,
        message: String = "",
    ): OrderSent {
        val order = orderFor(key, OrderAction.CANCEL)
        return send(key, OrderTemplates.status(key, me, OrderStatus.CANCELLED, message, timeAfter(order)))
    }

    /** The merchant asks for [amountInSats] with the ways to pay it. An invoice among them must be for that amount and still be payable. */
    suspend fun requestPayment(
        key: OrderKey,
        amountInSats: Long,
        options: List<PaymentOptionTag>,
        expiresAt: Long? = null,
        message: String = "",
    ): OrderSent {
        val order = orderFor(key, OrderAction.REQUEST_PAYMENT)
        options.forEach { option ->
            val invoice = option.bolt11() ?: return@forEach
            val problems = checkInvoice(invoice, amountInSats, now(), expiresAt)
            if (problems.isNotEmpty()) refuse(MarketNotice.InvoiceDoesNotFit(problems))
        }
        return send(key, OrderTemplates.paymentRequest(key, amountInSats, options, expiresAt, message, timeAfter(order)))
    }

    /**
     * The merchant moves the order to [status]. [OrderStatus.CONFIRMED] says they checked the
     * payment themselves: nothing in the app sends it for them.
     */
    suspend fun setStatus(
        key: OrderKey,
        status: OrderStatus,
        message: String = "",
    ): OrderSent {
        val action =
            when (status) {
                OrderStatus.PENDING -> OrderAction.ACKNOWLEDGE
                OrderStatus.CONFIRMED -> OrderAction.CONFIRM_PAYMENT
                OrderStatus.PROCESSING -> OrderAction.START_PROCESSING
                OrderStatus.COMPLETED -> OrderAction.COMPLETE
                OrderStatus.CANCELLED -> return cancel(key, message)
            }
        val order = orderFor(key, action)
        return send(key, OrderTemplates.status(key, me, status, message, timeAfter(order)))
    }

    suspend fun updateShipping(
        key: OrderKey,
        status: ShippingStatus,
        tracking: String? = null,
        carrier: String? = null,
        eta: Long? = null,
        message: String = "",
    ): OrderSent {
        val order = orderFor(key, OrderAction.UPDATE_SHIPPING)
        return send(key, OrderTemplates.shipping(key, status, tracking, carrier, eta, message, timeAfter(order)))
    }

    /** The buyer tells the merchant about a payment. Allowed whatever the order's state: money that moved has to be said. */
    suspend fun sendReceipt(
        key: OrderKey,
        amountInSats: Long,
        proofs: List<PaymentProofTag>,
        message: String = "",
        onSending: suspend () -> Unit = {},
    ): OrderSent {
        val order = book[key]?.takeIf { it.creation != null && it.myRole == OrderRole.BUYER } ?: refuse(MarketNotice.OrderNotFound)
        return send(key, OrderTemplates.receipt(key, amountInSats, proofs, message, timeAfter(order)), onSending)
    }

    /**
     * Sends a message of ours again, under the same id, after a send that failed. [onSending] runs once it
     * is signed, right before a relay can get it.
     */
    suspend fun resend(
        message: OrderMessageEvent,
        onSending: suspend () -> Unit = {},
    ): OrderSent {
        if (message !is OrderCreationEvent) return sendAgain(message, onSending)
        return untilTaken({ message }) { keep ->
            sendAgain(message) {
                keep()
                onSending()
            }
        }
    }

    private suspend fun sendAgain(
        message: OrderMessageEvent,
        onSending: suspend () -> Unit,
    ): OrderSent {
        val order = book.orderOf(message)?.takeIf { message.pubKey == me } ?: refuse(MarketNotice.OrderNotFound)
        val sent = sender.sendOrder(message, onSending) ?: refuse(MarketNotice.MessagesOff)
        return sentAs(order.key, message, sent)
    }

    private suspend fun sentAs(
        key: OrderKey,
        message: OrderMessageEvent,
        sent: NIP17Factory.Result,
    ): OrderSent {
        val isAccepted = sender.isAccepted(sent)
        if (isAccepted && message is OrderCreationEvent) confirmed(message)
        return OrderSent(key, message, sent.wraps, isAccepted)
    }

    private suspend fun <T : OrderMessageEvent> send(
        key: OrderKey,
        template: EventTemplate<T>,
        onSending: suspend () -> Unit = {},
    ): OrderSent {
        val sent = sender.sendOrder(template, onSending) ?: refuse(MarketNotice.MessagesOff)
        val message = sent.msg as OrderMessageEvent
        // The app's port already showed it; amy's has no screen, and its next move reads the book too.
        book.add(message)
        return sentAs(key, message, sent)
    }

    /** What I answer is what I saw: a creation that turns up later, dated earlier, doesn't replace it. */
    private suspend fun answered(
        key: OrderKey,
        version: HexKey,
    ) {
        book.settle(mapOf(key to version))
        try {
            keepVersion(key, version)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The answer goes out all the same: after a restart two versions would then ask to choose.
            Log.w("OrderActions", "Could not write down which order was answered", e)
        }
    }

    private suspend fun orderFor(
        key: OrderKey,
        action: OrderAction,
    ): MarketOrder {
        val order = book[key] ?: refuse(MarketNotice.OrderNotFound)
        if (action !in order.actions(now())) refuse(MarketNotice.NotPossibleNow)
        if (order.myRole == OrderRole.MERCHANT && !order.hasConflict) order.creation?.let { answered(key, it.id) }
        return order
    }

    /**
     * Now, or just after what we answer when the other clock runs a little ahead: messages are read in
     * the order they were written, and an answer dated before its question would not count. A date far
     * in the future is not followed.
     */
    private fun timeAfter(order: MarketOrder): Long {
        val now = now()
        val last =
            order.timeline
                .lastOrNull { it.message.createdAt <= now + CLOCK_DRIFT }
                ?.message
                ?.createdAt ?: return now
        return if (last >= now) last + 1 else now
    }

    private fun refuse(notice: MarketNotice): Nothing = throw UserNoticeException(notice)
}
