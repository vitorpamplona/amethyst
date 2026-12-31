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
import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.payments.PaymentSource
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.DirectPayment
import com.vitorpamplona.amethyst.commons.notices.InvoiceNotice
import com.vitorpamplona.amethyst.commons.notices.UserNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.reflect.KClass

/** What the payment of an order is at. Read from what is on disk first, so it survives a restart. */
sealed interface PayOrderStage {
    /** A wallet was asked and has not answered. */
    data object Paying : PayOrderStage

    /** A request that can be paid. */
    data class Choose(
        val check: PaymentRequestCheck,
    ) : PayOrderStage

    /** No request needed: the seller takes the order's own total. */
    data class ChooseDirect(
        val direct: DirectPayment,
        val amountInSats: Long,
    ) : PayOrderStage

    /** Open in another wallet: only the buyer knows how it went. */
    data class Elsewhere(
        val payment: PaymentElsewhere,
    ) : PayOrderStage

    /** It may have gone through: never an offer to pay. */
    data class Unclear(
        val record: OrderPaymentRecord,
    ) : PayOrderStage

    /** Paid, and the seller was not told. */
    data class ReceiptNotSent(
        val record: OrderPaymentRecord,
    ) : PayOrderStage

    /** Paid, or said to be, and the seller knows. */
    data class Paid(
        val amountInSats: Long?,
    ) : PayOrderStage

    data class Blocked(
        val check: PaymentRequestCheck,
    ) : PayOrderStage

    /** The seller has not asked for a payment. */
    data object NothingToPay : PayOrderStage

    /** The order has not arrived on this device. */
    data object NoOrder : PayOrderStage
}

@Immutable
data class PayOrderState(
    val key: OrderKey,
    val order: MarketOrder? = null,
    val stage: PayOrderStage = PayOrderStage.NoOrder,
    /** The way to pay that is picked, of the ones that can be paid. */
    val option: PaymentOptionTag? = null,
    /** The in-app wallets that pay a Lightning invoice, in the user's order. */
    val payers: List<PaymentSource> = emptyList(),
    val payWith: PayWith = PayWith.PaymentOrder,
    /** The buyer read what differs from the order and still wants to pay. */
    val acceptsChanges: Boolean = false,
    /** How the last try ended, until the next one. */
    val notice: UserNotice? = null,
) {
    /** What would be paid in Lightning, where a wallet can be picked. */
    val isLightning: Boolean
        get() =
            when (stage) {
                is PayOrderStage.Choose -> option?.medium == PaymentMedium.LIGHTNING
                is PayOrderStage.ChooseDirect -> stage.direct is DirectPayment.ToLightningAddress
                else -> false
            }

    val amountInSats: Long?
        get() =
            when (stage) {
                is PayOrderStage.Choose -> stage.check.amountInSats
                is PayOrderStage.ChooseDirect -> stage.amountInSats
                else -> null
            }

    val canPay: Boolean
        get() =
            when (stage) {
                is PayOrderStage.Choose -> option != null && (stage.check.warnings.isEmpty() || acceptsChanges)
                is PayOrderStage.ChooseDirect -> true
                else -> false
            }

    /** Whether the button hands the payment to another app instead of paying it here. */
    val goesElsewhere: Boolean
        get() =
            when (stage) {
                is PayOrderStage.Choose -> if (isLightning) payWith == PayWith.AnotherWallet else option?.medium != PaymentMedium.ECASH
                is PayOrderStage.ChooseDirect -> isLightning && payWith == PayWith.AnotherWallet
                else -> false
            }
}

/**
 * Pays one order: the request [requestId], or the newest that can be paid when it is null.
 * [direct] is the seller's own way to be paid without a request, when the checkout knows the total
 * is final. The rules are [OrderPayments]'; this only says what the buyer can do next.
 */
@Stable
class PayOrderViewModel(
    private val key: OrderKey,
    private val requestId: String?,
    private val direct: DirectPayment?,
    private val book: OrderBook,
    private val payments: OrderPayments,
    private val payers: () -> List<PaymentSource>,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = TimeUtils::now,
) : ViewModel() {
    /** What the buyer picked and what this screen is doing; the rest is read from the order and the disk. */
    private data class Form(
        val isBusy: Boolean = false,
        val option: PaymentOptionTag? = null,
        val payWith: PayWith? = null,
        val accepted: Set<RequestWarning> = emptySet(),
        val notice: UserNotice? = null,
        /** A change makes the time be read again: an invoice ends without any message. */
        val at: Long = 0,
    )

    private val form = MutableStateFlow(Form(at = now()))
    private val _state = MutableStateFlow(read(form.value))
    val state: StateFlow<PayOrderState> = _state.asStateFlow()

    init {
        viewModelScope.launch(dispatcher) {
            combine(book.orderFlow(key), payments.state, form) { _, _, form -> form }.collect { _state.value = read(it) }
        }
    }

    /** Checks the clock and the wallets again. */
    fun refresh() = form.update { it.copy(at = now()) }

    /** The dialog opened again: what an earlier try said is old. */
    fun opened() = form.update { if (it.isBusy) it else it.copy(notice = null, at = now()) }

    fun selectOption(option: PaymentOptionTag) = form.update { it.copy(option = option, notice = null) }

    fun selectWallet(payWith: PayWith) = form.update { it.copy(payWith = payWith, notice = null) }

    /** Accepts the changes shown now; one that comes later is asked about again. */
    fun acceptChanges(accepts: Boolean) {
        val shown = (_state.value.stage as? PayOrderStage.Choose)?.check?.warnings.orEmpty()
        form.update { it.copy(accepted = if (accepts) shown else emptySet()) }
    }

    fun pay() {
        val state = _state.value
        if (!state.canPay) return
        run {
            when (val stage = state.stage) {
                is PayOrderStage.Choose -> {
                    payments.pay(key, stage.check.request, requireNotNull(state.option), stage.check.warnings, state.payWith)
                }

                is PayOrderStage.ChooseDirect -> {
                    when (val direct = stage.direct) {
                        is DirectPayment.ToLightningAddress -> payments.payDirectly(key, direct.address, payWith = state.payWith)
                        is DirectPayment.WithEcash -> payments.payDirectlyWithEcash(key, direct.mints)
                    }
                }

                else -> {
                    null
                }
            }
        }
    }

    /** Asks the wallet what became of an unclear payment. The same invoice: it can't be paid twice. */
    fun checkAgain() = run { payments.checkAgain(key) }

    fun sendReceipt() = run { payments.sendReceipt(key) }

    /** The buyer paid it in the other wallet; [proof] is what that wallet showed, if anything. */
    fun iPaid(proof: String? = null) {
        val payment = (_state.value.stage as? PayOrderStage.Elsewhere)?.payment ?: return
        run { payments.markAsPaid(payment, proof) }
    }

    /** The buyer looked, and the money did not move. */
    fun iDidNotPay() =
        run {
            payments.giveUp(key)
            null
        }

    private fun run(action: suspend () -> OrderPaymentOutcome?) {
        val before = form.value
        // Of two quick taps one wins.
        if (before.isBusy || !form.compareAndSet(before, before.copy(isBusy = true, notice = null))) return
        viewModelScope.launch(dispatcher) {
            var notice: UserNotice? = null
            try {
                notice = noticeOf(action())
            } catch (e: CancellationException) {
                throw e
            } catch (e: UserNoticeException) {
                notice = e.notice
            } catch (e: Exception) {
                Log.w("PayOrder", "The payment of an order failed", e)
                notice = InvoiceNotice.Unexpected(e.message)
            } finally {
                form.update { it.copy(isBusy = false, notice = notice, at = now()) }
            }
        }
    }

    private suspend fun noticeOf(outcome: OrderPaymentOutcome?): UserNotice? =
        when (outcome) {
            // From here on the money may move out of sight: nothing else pays until the buyer says.
            is OrderPaymentOutcome.PayElsewhere -> {
                payments.startedElsewhere(outcome.payment)
                null
            }

            is OrderPaymentOutcome.Paid -> {
                outcome.notice
            }

            is OrderPaymentOutcome.Unclear -> {
                outcome.notice
            }

            is OrderPaymentOutcome.NotPaid -> {
                outcome.notice
            }

            // The request changed since it was drawn: the new check is on the screen now.
            is OrderPaymentOutcome.NeedsConfirmation, is OrderPaymentOutcome.Blocked, null -> {
                null
            }
        }

    private fun read(form: Form): PayOrderState {
        val order = book[key]
        val stage = if (form.isBusy) PayOrderStage.Paying else stageOf(order)
        val payers = payers()
        val option =
            (stage as? PayOrderStage.Choose)?.check?.let { check ->
                val payable = check.options.filter { it.isPayable }.map { it.option }
                form.option?.takeIf { it in payable } ?: payable.firstOrNull { it.medium == PaymentMedium.LIGHTNING } ?: payable.firstOrNull()
            }
        val picked = form.payWith?.takeIf { it !is PayWith.Wallet || payers.any { payer -> payer.id == it.id } }
        return PayOrderState(
            key = key,
            order = order,
            stage = stage,
            option = option,
            payers = payers,
            payWith = picked?.takeIf { it != PayWith.PaymentOrder || payers.isNotEmpty() } ?: if (payers.isEmpty()) PayWith.AnotherWallet else PayWith.PaymentOrder,
            acceptsChanges = stage is PayOrderStage.Choose && form.accepted.containsAll(stage.check.warnings),
            notice = form.notice,
        )
    }

    private fun stageOf(order: MarketOrder?): PayOrderStage {
        val record = payments.paymentOf(key)
        val request = order?.let { requestOf(it) }
        when (record?.state) {
            OrderPaymentState.PAYING, OrderPaymentState.UNCLEAR -> {
                return PayOrderStage.Unclear(record)
            }

            OrderPaymentState.ELSEWHERE -> {
                payments.waitingElsewhere(key)?.let { return PayOrderStage.Elsewhere(it) }
            }

            OrderPaymentState.PAID -> {
                return PayOrderStage.ReceiptNotSent(record)
            }

            // A request that came after a payment is another one: the check warns about the first.
            OrderPaymentState.RECEIPT_SENT -> {
                if (request == null || record.requestId == request.id || order.isAnswered(request)) return PayOrderStage.Paid(record.amountInSats)
            }

            null -> {}
        }
        if (order?.creation == null) return PayOrderStage.NoOrder
        if (request == null) {
            val total = order.proposedSats?.takeIf { it > 0 }
            return when {
                order.isConfirmed || order.hasPaymentClaim -> PayOrderStage.Paid(order.receipts.firstOrNull()?.amountInSats())
                direct != null && total != null && !order.isClosed -> PayOrderStage.ChooseDirect(direct, total)
                else -> PayOrderStage.NothingToPay
            }
        }
        val check = PaymentRequestCheck.of(request, order, now())
        return when {
            check.isPayable -> PayOrderStage.Choose(check)
            RequestBlocker.ALREADY_PAID in check.blockers -> PayOrderStage.Paid(order.receipts.firstOrNull()?.amountInSats() ?: check.amountInSats)
            else -> PayOrderStage.Blocked(check)
        }
    }

    private fun requestOf(order: MarketOrder): PaymentRequestEvent? =
        if (requestId != null) {
            order.requests.firstOrNull { it.id == requestId }
        } else {
            order.liveRequests(now()).firstOrNull() ?: order.requests.firstOrNull()
        }

    class Factory(
        private val account: Account,
        private val key: OrderKey,
        private val requestId: String?,
        private val direct: DirectPayment?,
        private val payments: OrderPayments,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(
            modelClass: KClass<T>,
            extras: CreationExtras,
        ): T = PayOrderViewModel(key, requestId, direct, account.orderBook, payments, account.invoicePayments::payers) as T
    }
}
