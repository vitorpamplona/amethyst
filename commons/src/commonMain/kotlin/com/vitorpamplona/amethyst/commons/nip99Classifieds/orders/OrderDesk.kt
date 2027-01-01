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

import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.UserNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.service.lnurl.LightningInvoiceResolver
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderStatusEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.ShippingUpdateEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Something the user is doing to an order: being sent, or failed. A move that went out is gone. */
@Stable
class OrderMove(
    val action: OrderAction,
    /** Why it failed; null while it is being sent. */
    val failure: UserNotice?,
    /**
     * The message that was written but did not go out. The order already shows it, so it must be
     * sent as it is: starting over would say it twice.
     */
    val unsent: OrderMessageEvent?,
    internal val run: suspend () -> Unit = {},
) {
    val isSending: Boolean get() = failure == null
}

/**
 * Runs what the user does to their orders, one move per order at a time. It belongs to the account
 * and not to a screen: leaving the screen doesn't stop a send, and coming back shows how it went.
 */
@Stable
class OrderDesk(
    private val book: OrderBook,
    private val actions: OrderActions,
    private val payments: OrderPayments,
    val invoices: InvoiceMaker,
    private val scope: CoroutineScope,
    private val now: () -> Long = TimeUtils::now,
) {
    private val moves = MutableStateFlow<PersistentMap<OrderKey, OrderMove>>(persistentMapOf())

    fun moveOf(key: OrderKey): OrderMove? = moves.value[key]?.takeUnless { it.isOver(book[key]) }

    fun moveFlow(key: OrderKey): Flow<OrderMove?> = combine(moves, book.orderFlow(key)) { all, order -> all[key]?.takeUnless { it.isOver(order) } }.distinctUntilChanged()

    /** The order went out by itself after [sendAgain] gave up on it. */
    private fun OrderMove.isOver(order: MarketOrder?) = action == OrderAction.SEND_AGAIN && !isSending && order?.isUnconfirmed == false

    /** The buyer sends an order no relay said it has once more: the same message, so it can't count twice. */
    fun sendAgain(key: OrderKey) =
        start(key, OrderAction.SEND_AGAIN) {
            if (!actions.isPlaced(key)) throw UserNoticeException(MarketNotice.NotConfirmedByRelay)
        }

    /** What the seller last said about the package, to start the next update from. */
    fun shippingOf(key: OrderKey): ShippingUpdateEvent? = book[key]?.shipping

    /** The seller follows this one of the order's versions. */
    fun chooseVersion(
        key: OrderKey,
        version: HexKey,
    ) = start(key, OrderAction.ACKNOWLEDGE) { actions.chooseVersion(key, version) }

    fun cancel(
        key: OrderKey,
        message: String = "",
    ) = start(key, OrderAction.CANCEL) { actions.cancel(key, message).orFail() }

    fun setStatus(
        key: OrderKey,
        status: OrderStatus,
        message: String = "",
    ): Boolean {
        val action =
            when (status) {
                OrderStatus.PENDING -> OrderAction.ACKNOWLEDGE
                OrderStatus.CONFIRMED -> OrderAction.CONFIRM_PAYMENT
                OrderStatus.PROCESSING -> OrderAction.START_PROCESSING
                OrderStatus.COMPLETED -> OrderAction.COMPLETE
                OrderStatus.CANCELLED -> OrderAction.CANCEL
            }
        return start(key, action) { actions.setStatus(key, status, message).orFail() }
    }

    fun updateShipping(
        key: OrderKey,
        status: ShippingStatus,
        tracking: String? = null,
        carrier: String? = null,
        eta: Long? = null,
        message: String = "",
    ) = start(key, OrderAction.UPDATE_SHIPPING) {
        actions.updateShipping(key, status, tracking?.trim()?.ifEmpty { null }, carrier?.trim()?.ifEmpty { null }, eta, message).orFail()
    }

    /** Asks for [sats] with an invoice from [source] that can be paid for [expirySeconds]. */
    fun requestPayment(
        key: OrderKey,
        sats: Long,
        source: InvoiceSource,
        expirySeconds: Long,
        message: String = "",
    ) = start(key, OrderAction.REQUEST_PAYMENT) {
        val expiresAt = now() + expirySeconds
        val invoice = invoices.invoice(source, sats, expirySeconds)
        actions.requestPayment(key, sats, listOf(PaymentOptionTag(PaymentMedium.LIGHTNING, invoice)), expiresAt, message).orFail()
    }

    /** The buyer paid [payment] in another wallet. */
    fun markAsPaid(
        payment: PaymentElsewhere,
        proof: String? = null,
    ) = start(payment.key, OrderAction.MARK_AS_PAID) { payments.markAsPaid(payment, proof).orFail() }

    /** Tells the seller about a payment that went through before its receipt could be sent. */
    fun sendReceipt(key: OrderKey) = start(key, OrderAction.MARK_AS_PAID) { payments.sendReceipt(key).orFail() }

    // Only queued is not sent: it stays with a way to send the same message again.
    private fun OrderSent.orFail() {
        if (!isAccepted) throw UserNoticeException(MarketNotice.NotConfirmedByRelay)
    }

    // The payment keeps its own record of the receipt, and sends the one it has again.
    private fun OrderPaymentOutcome?.orFail() {
        if (this is OrderPaymentOutcome.Paid && !receiptSent) throw UserNoticeException(notice ?: MarketNotice.ReceiptNotSent)
    }

    /** Does a failed move again. A message that was already written goes out as it was. */
    fun retry(key: OrderKey) {
        val failed = moves.value[key]?.takeIf { !it.isSending } ?: return
        val unsent = failed.unsent
        val again: suspend () -> Unit = {
            if (unsent != null) actions.resend(unsent).orFail() else failed.run()
        }
        begin(key, OrderMove(failed.action, null, unsent, again), replaces = failed)
    }

    /** Drops a failed move nothing was written for. One that was written has to go out: the order shows it. */
    fun dismiss(key: OrderKey) {
        moves.update { all -> if (all[key]?.let { !it.isSending && it.unsent == null } == true) all.removing(key) else all }
    }

    /** False when another move of the order is under way, or waits to be sent again. */
    private fun start(
        key: OrderKey,
        action: OrderAction,
        run: suspend () -> Unit,
    ): Boolean {
        val before = moves.value[key]
        if (before != null && (before.isSending || before.unsent != null)) return false
        return begin(key, OrderMove(action, null, null, run), replaces = before)
    }

    /** Takes the order's one place if [replaces] still holds it, so two taps can't both send. */
    private fun begin(
        key: OrderKey,
        move: OrderMove,
        replaces: OrderMove?,
    ): Boolean {
        while (true) {
            val all = moves.value
            if (all[key] !== replaces) return false
            if (moves.compareAndSet(all, all.putting(key, move))) break
        }
        scope.launch { perform(key, move) }
        return true
    }

    private suspend fun perform(
        key: OrderKey,
        move: OrderMove,
    ) {
        val startedAt = now()
        val before = myMessages(key)
        try {
            move.run()
            moves.update { it.removing(key) }
        } catch (e: CancellationException) {
            moves.update { it.removing(key) }
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "An order's ${move.action} was not sent", e)
            // An older message of mine can be loaded meanwhile: it is not what this move wrote.
            val unsent =
                move.unsent ?: myMessages(key).lastOrNull { message ->
                    message.createdAt >= startedAt && move.action.writes(message) && before.none { it.id == message.id }
                }
            val failed = OrderMove(move.action, e.toNotice(), unsent, move.run)
            moves.update { it.putting(key, failed) }
            if (unsent != null) endOnceTaken(key, failed, unsent)
        }
    }

    /** What a move that fails may leave behind to be sent again. */
    private fun OrderAction.writes(message: OrderMessageEvent): Boolean =
        when (this) {
            // An order waits in the book, and the payment itself writes its receipt down: both send it again.
            OrderAction.SEND_AGAIN, OrderAction.PAY, OrderAction.MARK_AS_PAID -> false

            OrderAction.REQUEST_PAYMENT -> message is PaymentRequestEvent

            OrderAction.UPDATE_SHIPPING -> message is ShippingUpdateEvent

            OrderAction.CANCEL,
            OrderAction.ACKNOWLEDGE,
            OrderAction.CONFIRM_PAYMENT,
            OrderAction.START_PROCESSING,
            OrderAction.COMPLETE,
            -> message is OrderStatusEvent
        }

    /** The relay client sends a queued message by itself later: [failed] is over then, unless it was retried before. */
    private suspend fun endOnceTaken(
        key: OrderKey,
        failed: OrderMove,
        unsent: OrderMessageEvent,
    ) {
        combine(actions.acceptance(unsent), moves) { isTaken, all -> isTaken || all[key] !== failed }.first { it }
        moves.update { if (it[key] === failed) it.removing(key) else it }
    }

    private fun myMessages(key: OrderKey): List<OrderMessageEvent> =
        book[key]
            ?.timeline
            ?.map { it.message }
            ?.filter { it.pubKey == book.me }
            .orEmpty()

    private fun Exception.toNotice(): UserNotice =
        when (this) {
            is UserNoticeException -> notice
            is LightningInvoiceResolver.LightningAddressError -> notice
            else -> MarketNotice.OrderUpdateNotSent
        }

    companion object {
        private const val TAG = "OrderDesk"
    }
}
