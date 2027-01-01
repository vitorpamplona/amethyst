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
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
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

    /** Something that moves no money to the seller is under way. */
    data object Working : PayOrderStage

    /** No relay has the order, as far as we know: it has to go out before money does. */
    data object NotPlaced : PayOrderStage

    /** A request that can be paid. */
    data class Choose(
        val check: PaymentRequestCheck,
    ) : PayOrderStage

    /** No request needed: the seller takes the order's own total. */
    data class ChooseDirect(
        val direct: DirectPayment,
        val amountInSats: Long,
        /** The saved payments were lost, and this order is from before: it may be paid already. */
        val mayBePaid: Boolean = false,
    ) : PayOrderStage

    /** Open in another wallet: only the buyer knows how it went. */
    data class Elsewhere(
        val payment: PaymentElsewhere,
        /** Whether the seller still waits for it: otherwise it is only asked about, and not shown to be paid. */
        val check: BegunPaymentCheck = BegunPaymentCheck(),
    ) : PayOrderStage

    /** It may have gone through: never an offer to pay. */
    data class Unclear(
        val record: OrderPaymentRecord,
        /** Ecash that may have left the wallet and never reached the seller: the wallet's seed brings it back. */
        val isEcashLost: Boolean = false,
        /** The one wallet here that may have paid it. Null when none was asked, or it isn't connected any more. */
        val payer: PaymentSource? = null,
        /** Asking [payer] again may make the payment: some wallets answer only that. */
        val mayPayNow: Boolean = false,
    ) : PayOrderStage

    /** Paid, and the seller was not told. Ecash on its way back ([OrderPaymentRecord.returning]) is not for them any more. */
    data class ReceiptNotSent(
        val record: OrderPaymentRecord,
    ) : PayOrderStage

    /** Paid, or said to be, and the seller knows. */
    data class Paid(
        val amountInSats: Long?,
        /** The receipt is here to be sent once more, for a seller who says it never came. */
        val canSendAgain: Boolean = false,
    ) : PayOrderStage

    data class Blocked(
        val check: PaymentRequestCheck,
    ) : PayOrderStage

    /** The seller has not asked for a payment. */
    data object NothingToPay : PayOrderStage

    /** The order has not arrived on this device. */
    data object NoOrder : PayOrderStage
}

/** Exactly what a tap on the pay button would pay. What the buyer agrees to holds for this and nothing else. */
@Immutable
data class PayOffer(
    /** Null when the order's own total is paid without a request. */
    val requestId: String?,
    val amountInSats: Long?,
    val option: PaymentOptionTag?,
)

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
    /** The buyer read [changes] and still wants to pay. */
    val acceptsChanges: Boolean = false,
    /** The buyer looked in their wallet for an earlier payment. Asked apart: [acceptsChanges] says nothing about it. */
    val walletChecked: Boolean = false,
    /** Nothing here remembers a payment after the app closes: the buyer has to agree to that. */
    val isForgotten: Boolean = false,
    val acceptsForgetting: Boolean = false,
    /** A request that came after the one shown. It takes its place only when the buyer opens it. */
    val newer: PaymentRequestCheck? = null,
    /** How the last try ended, until the next one. */
    val notice: UserNotice? = null,
) {
    val offer: PayOffer?
        get() =
            when (stage) {
                is PayOrderStage.Choose -> PayOffer(stage.check.request.id, stage.check.amountInSats, option)
                is PayOrderStage.ChooseDirect -> PayOffer(null, stage.amountInSats, null)
                else -> null
            }

    /** What differs from the order. */
    val changes: Set<RequestWarning>
        get() = (stage as? PayOrderStage.Choose)?.check?.warnings.orEmpty() - RequestWarning.SAVED_PAYMENTS_LOST

    /** The order may be paid already, and only the buyer's wallet knows. */
    val asksWalletCheck: Boolean
        get() =
            when (stage) {
                is PayOrderStage.Choose -> RequestWarning.SAVED_PAYMENTS_LOST in stage.check.warnings
                is PayOrderStage.ChooseDirect -> stage.mayBePaid
                else -> false
            }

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
                is PayOrderStage.Choose -> option != null && (changes.isEmpty() || acceptsChanges) && (!asksWalletCheck || walletChecked) && (!isForgotten || acceptsForgetting)
                is PayOrderStage.ChooseDirect -> (!asksWalletCheck || walletChecked) && (!isForgotten || acceptsForgetting)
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
 * Pays one order: the request [requestId], or when it is null the newest that can be paid at the
 * moment the screen opens. One that comes later is only announced ([PayOrderState.newer]).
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
    private val actions: OrderActions,
    private val payers: () -> List<PaymentSource>,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = TimeUtils::now,
) : ViewModel() {
    /** What the buyer picked and what this screen is doing; the rest is read from the order and the disk. */
    private data class Form(
        val isBusy: Boolean = false,
        /** Whether what it is busy with is a payment. */
        val isPaying: Boolean = false,
        /** A direct payment was refused because no relay has the order. */
        val isNotPlaced: Boolean = false,
        val option: PaymentOptionTag? = null,
        val payWith: PayWith? = null,
        val accepted: Accepted? = null,
        /** The offer the buyer looked in their wallet for. */
        val walletCheckedFor: PayOffer? = null,
        /** The offer the buyer pays although nothing will remember it. */
        val forgettingFor: PayOffer? = null,
        val pin: Pin? = null,
        val notice: UserNotice? = null,
        /** A change makes the time be read again: an invoice ends without any message. */
        val at: Long = 0,
    )

    private data class Accepted(
        val offer: PayOffer,
        val warnings: Set<RequestWarning>,
    )

    /** The request this screen is about; null for the order's own total. */
    private data class Pin(
        val requestId: String?,
    )

    private val form = MutableStateFlow(Form(at = now(), pin = pinOf()))
    private val _state = MutableStateFlow(read(form.value))
    val state: StateFlow<PayOrderState> = _state.asStateFlow()

    init {
        viewModelScope.launch(dispatcher) {
            combine(book.orderFlow(key), payments.state, payments.running, form) { _, _, _, form -> form }.collect {
                // The first thing there is to pay came after the screen opened.
                if (it.pin == null) pinOf()?.let { pin -> form.update { form -> if (form.pin == null) form.copy(pin = pin) else form } }
                _state.value = read(form.value)
            }
        }
    }

    /** Checks the clock and the wallets again. */
    fun refresh() = form.update { it.copy(at = now()) }

    /** The dialog opened again: what an earlier try said is old, and so is what the buyer agreed to. */
    fun opened() = form.update { if (it.isBusy) it else it.opening(pinOf()) }

    /** Shows the request that came later instead of the one on screen. */
    fun openNewer() {
        val newer = _state.value.newer?.request ?: return
        form.update { if (it.isBusy) it else it.opening(Pin(newer.id)) }
    }

    private fun Form.opening(pin: Pin?) = copy(option = null, accepted = null, walletCheckedFor = null, forgettingFor = null, notice = null, pin = pin, at = now())

    fun selectOption(option: PaymentOptionTag) = form.update { it.copy(option = option, notice = null) }

    fun selectWallet(payWith: PayWith) = form.update { it.copy(payWith = payWith, notice = null) }

    /** Accepts the changes shown now, for the offer shown now; anything else is asked about again. */
    fun acceptChanges(accepts: Boolean) {
        val shown = _state.value
        form.update { it.copy(accepted = if (accepts) shown.offer?.let { offer -> Accepted(offer, shown.changes) } else null) }
    }

    /** The buyer looked in their wallet, and this order is not paid there. */
    fun checkedWallet(isDone: Boolean) {
        val offer = _state.value.offer
        form.update { it.copy(walletCheckedFor = if (isDone) offer else null) }
    }

    /** The buyer knows that this payment is forgotten when the app closes. */
    fun acceptForgetting(accepts: Boolean) {
        val offer = _state.value.offer
        form.update { it.copy(forgettingFor = if (accepts) offer else null) }
    }

    /** Pays [seen], the offer that was on screen when the buyer tapped, and refuses anything else. */
    fun pay(seen: PayOffer? = _state.value.offer) {
        val state = read(form.value)
        val offer = state.offer
        if (seen == null || offer == null) return refresh()
        if (offer != seen) return form.update { it.copy(notice = MarketNotice.PaymentChanged, at = now()) }
        if (!state.canPay) return
        run(isPaying = true) {
            when (val stage = state.stage) {
                is PayOrderStage.Choose -> {
                    payments.pay(key, stage.check.request, requireNotNull(state.option), stage.check.warnings, state.payWith, state.acceptsForgetting)
                }

                is PayOrderStage.ChooseDirect -> {
                    when (val direct = stage.direct) {
                        is DirectPayment.ToLightningAddress -> payments.payDirectly(key, direct.address, state.walletChecked, state.payWith, state.acceptsForgetting)
                        is DirectPayment.WithEcash -> payments.payDirectlyWithEcash(key, direct.mints, state.walletChecked, state.acceptsForgetting)
                    }
                }

                else -> {
                    null
                }
            }
        }
    }

    /** Sends the order that no relay had, the same one. It pays nothing. */
    fun sendOrderAgain() =
        run {
            val isPlaced =
                try {
                    actions.isPlaced(key)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: UserNoticeException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("PayOrder", "Could not send the order again", e)
                    false
                }
            if (!isPlaced) throw UserNoticeException(MarketNotice.NotConfirmedByRelay)
            form.update { it.copy(isNotPlaced = false) }
            null
        }

    /** Asks the wallet that may have paid what became of it, and no other. It may not know: then it stays unclear. */
    fun checkAgain() = run { payments.checkAgain(key) }

    fun sendReceipt() = run { payments.sendReceipt(key) }

    /** Ecash the seller never got goes back into the wallet. */
    fun takeBack() =
        run {
            payments.takeBack(key)
            null
        }

    /** The buyer paid it in the other wallet; [proof] is what that wallet showed, if anything. */
    fun iPaid(proof: String? = null) {
        val payment = (_state.value.stage as? PayOrderStage.Elsewhere)?.payment ?: return
        run { payments.markAsPaid(payment, proof) }
    }

    /** The buyer looked, and the money did not move. While it is still on its way they can't know. */
    fun iDidNotPay() =
        run {
            if (!payments.giveUp(key) && isRunning()) throw UserNoticeException(MarketNotice.PaymentStillRunning)
            null
        }

    private fun run(
        isPaying: Boolean = false,
        action: suspend () -> OrderPaymentOutcome?,
    ) {
        val before = form.value
        // Of two quick taps one wins.
        if (before.isBusy || !form.compareAndSet(before, before.copy(isBusy = true, isPaying = isPaying, notice = null))) return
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
                if (outcome.notice == MarketNotice.NotConfirmedByRelay) form.update { it.copy(isNotPlaced = true) }
                outcome.notice
            }

            // Something came up since it was drawn: the new check is on the screen now.
            is OrderPaymentOutcome.NeedsConfirmation -> {
                MarketNotice.PaymentChanged
            }

            is OrderPaymentOutcome.Blocked, null -> {
                null
            }
        }

    /** A payment of this order is under way, begun here or on another screen. */
    private fun isRunning() = payments.running.value == key

    /** What is under way: until money that moved is written down it may still be moving. */
    private fun runningStage(): PayOrderStage =
        when (payments.paymentOf(key)?.state) {
            null, OrderPaymentState.PAYING, OrderPaymentState.UNCLEAR -> PayOrderStage.Paying
            else -> PayOrderStage.Working
        }

    private fun read(form: Form): PayOrderState {
        val order = book[key]
        val payers = payers()
        val isRunning = isRunning()
        val stage =
            when {
                form.isBusy -> if (form.isPaying) PayOrderStage.Paying else PayOrderStage.Working
                isRunning -> runningStage()
                else -> stageOf(order, form, payers)
            }
        val option =
            (stage as? PayOrderStage.Choose)?.check?.let { check ->
                val payable = check.options.filter { it.isPayable }.map { it.option }
                form.option?.takeIf { it in payable } ?: payable.firstOrNull { it.medium == PaymentMedium.LIGHTNING } ?: payable.firstOrNull()
            }
        val picked = form.payWith?.takeIf { it !is PayWith.Wallet || payers.any { payer -> payer.id == it.id } }
        val seen =
            PayOrderState(
                key = key,
                order = order,
                stage = stage,
                option = option,
                payers = payers,
                payWith = picked?.takeIf { it != PayWith.PaymentOrder || payers.isNotEmpty() } ?: if (payers.isEmpty()) PayWith.AnotherWallet else PayWith.PaymentOrder,
                newer = order?.let { newerThan(form.pin, it) }?.let { payments.check(key, it) },
                // What an earlier try said is not about the one under way, and the other way round.
                notice = form.notice?.takeIf { (it == MarketNotice.PaymentStillRunning) == isRunning },
            )
        val offer = seen.offer ?: return seen
        return seen.copy(
            acceptsChanges = form.accepted?.let { it.offer == offer && it.warnings.containsAll(seen.changes) } == true,
            walletChecked = form.walletCheckedFor == offer,
            isForgotten = !payments.keepsRecords,
            acceptsForgetting = form.forgettingFor == offer,
        )
    }

    private fun stageOf(
        order: MarketOrder?,
        form: Form,
        payers: List<PaymentSource>,
    ): PayOrderStage {
        val record = payments.paymentOf(key)
        val request = order?.let { it.requests.firstOrNull { request -> request.id == form.pin?.requestId } }
        when (record?.state) {
            OrderPaymentState.PAYING, OrderPaymentState.UNCLEAR -> {
                val payer = payers.firstOrNull { it.id == record.payer }
                val mayPayNow = record.isLightning && payer != null && payer !is PaymentSource.Cashu && payments.checkBegun(record).isWanted
                return PayOrderStage.Unclear(record, payments.isEcashLost(record), payer, mayPayNow)
            }

            OrderPaymentState.ELSEWHERE -> {
                payments.waitingElsewhere(key)?.let { return PayOrderStage.Elsewhere(it, payments.checkBegun(record)) }
            }

            OrderPaymentState.PAID -> {
                return PayOrderStage.ReceiptNotSent(record)
            }

            // A request that came after a payment is another one: the check warns about the first.
            OrderPaymentState.RECEIPT_SENT -> {
                if (request == null || record.requestId == request.id || order.isAnswered(request)) return PayOrderStage.Paid(record.amountInSats, canSendAgain = order?.isConfirmed != true)
            }

            null -> {}
        }
        if (order?.creation == null) return PayOrderStage.NoOrder
        if (request == null) {
            val total = order.proposedSats?.takeIf { it > 0 }
            return when {
                order.isConfirmed || order.hasPaymentClaim -> PayOrderStage.Paid(order.receipts.firstOrNull()?.amountInSats())
                form.isNotPlaced && order.timeline.none { it.message.pubKey == key.merchant } -> PayOrderStage.NotPlaced
                direct != null && total != null && !order.isClosed -> PayOrderStage.ChooseDirect(direct, total, payments.mayBePaidUnrecorded(key))
                else -> PayOrderStage.NothingToPay
            }
        }
        val check = payments.check(key, request)
        return when {
            check.isPayable -> PayOrderStage.Choose(check)
            RequestBlocker.ALREADY_PAID in check.blockers -> PayOrderStage.Paid(order.receipts.firstOrNull()?.amountInSats() ?: check.amountInSats)
            else -> PayOrderStage.Blocked(check)
        }
    }

    /** What there is to pay now. Null when that is nothing yet. */
    private fun pinOf(): Pin? {
        if (requestId != null) return Pin(requestId)
        val order = book[key] ?: return null
        val request = order.liveRequests(now()).firstOrNull() ?: order.requests.firstOrNull()
        return when {
            request != null -> Pin(request.id)
            direct != null && order.creation != null -> Pin(null)
            else -> null
        }
    }

    private fun newerThan(
        pin: Pin?,
        order: MarketOrder,
    ): PaymentRequestEvent? {
        if (pin == null) return null
        val shown = pin.requestId?.let { id -> order.requests.firstOrNull { it.id == id } ?: return null }
        val newest = order.liveRequests(now()).firstOrNull() ?: return null
        return newest.takeIf { shown == null || (it.id != shown.id && it.createdAt >= shown.createdAt) }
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
        ): T = PayOrderViewModel(key, requestId, direct, account.orderBook, payments, account.orderActions, account.invoicePayments::payers) as T
    }
}
