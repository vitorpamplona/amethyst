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
import com.vitorpamplona.amethyst.commons.model.payments.PayerFailure
import com.vitorpamplona.amethyst.commons.notices.InvoiceNotice
import com.vitorpamplona.amethyst.commons.notices.InvoicePaymentNotice
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.UserNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.service.InvoiceOutcome
import com.vitorpamplona.amethyst.commons.service.lnurl.LightningInvoiceResolver
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderRole
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentProblem
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.isPreimageOf
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.nipBCOnchainZaps.address.BitcoinUri
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow

/** Which wallet pays a Lightning invoice. */
sealed interface PayWith {
    /** The user's payment order: the first wallet that can. */
    data object PaymentOrder : PayWith

    /** The in-app wallet [id] and no other. */
    data class Wallet(
        val id: String,
    ) : PayWith

    /** An app outside this one: the answer is [OrderPaymentOutcome.PayElsewhere]. */
    data object AnotherWallet : PayWith
}

/** What pays an order: the account's own payers in the app, whatever amy has in a terminal. */
interface OrderWallet {
    /** Whether an in-app payer can pay an invoice. Without one, the invoice goes to another wallet. */
    fun canPayInvoices(): Boolean

    /**
     * [payer] is the id of the one wallet that may pay; null leaves it to the payment order. [onTry] gets the
     * id of each wallet before it is asked, and must have written it down when it returns.
     */
    suspend fun payInvoice(
        bolt11: String,
        payer: String? = null,
        onTry: suspend (payer: String) -> Unit = {},
    ): InvoiceOutcome

    /**
     * What became of [bolt11] in the wallet [payer], and never in another. [InvoiceOutcome.Refused] only when
     * that wallet says it did not pay; null when it can't be asked or doesn't know.
     *
     * Some wallets only answer a request to pay the same invoice, which pays it when it wasn't paid yet. One
     * may be sent only when [mayPay], asked right before it, says so.
     */
    suspend fun checkInvoice(
        bolt11: String,
        payer: String,
        mayPay: () -> Boolean,
    ): InvoiceOutcome?

    /**
     * An invoice of [sats] from a Lightning address.
     * @throws LightningInvoiceResolver.LightningAddressError when it gives none.
     */
    suspend fun invoiceFor(
        lightningAddress: String,
        sats: Long,
    ): String

    /**
     * The one of [mints] (any mint when empty) whose ecash can pay [sats]. Touches nothing.
     * @throws UserNoticeException when there is none.
     */
    suspend fun ecashMint(
        mints: List<String>,
        sats: Long,
    ): String

    /**
     * Takes [sats] of ecash of [mint] out of the wallet. [keep] gets the token before the wallet lets
     * go of the ecash it came from, and must have written it down when it returns.
     * @throws UserNoticeException when nothing left the wallet. After any other failure something may have.
     */
    suspend fun takeEcash(
        mint: String,
        sats: Long,
        keep: suspend (String) -> Unit,
    ): String

    /**
     * Puts a token of [takeEcash] back into the wallet.
     * @throws UserNoticeException when it could not.
     */
    suspend fun returnEcash(token: String)
}

/**
 * A payment only another app can make: open [uri], call [OrderPayments.startedElsewhere], and
 * [OrderPayments.markAsPaid] once the buyer says it went through.
 */
@Immutable
data class PaymentElsewhere(
    val key: OrderKey,
    val requestId: String?,
    val medium: String,
    val reference: String,
    val amountInSats: Long,
) {
    /** `lightning:` or `bitcoin:` with the amount; the raw request of any other medium. */
    val uri: String
        get() =
            when (PaymentMedium.of(medium)) {
                PaymentMedium.LIGHTNING -> "lightning:${reference.withoutLightningScheme()}"

                // The seller may have written a whole `bitcoin:` URI. An invoice inside it was never checked, so it is left out.
                PaymentMedium.BITCOIN -> BitcoinUri.parseAddressOrUri(reference)?.copy(amountSats = amountInSats, lightning = null)?.toUri() ?: reference

                else -> reference
            }
}

/** Whether a payment that was begun should still be made: [blockers] say why not, [warnings] what to ask the seller about first. */
@Immutable
data class BegunPaymentCheck(
    val blockers: Set<RequestBlocker> = emptySet(),
    val warnings: Set<RequestWarning> = emptySet(),
) {
    val isWanted: Boolean get() = blockers.isEmpty()
}

/** The payment the merchant last asked for, for a buyer who made it in another wallet. An ended request counts: it may have been paid in time. */
fun MarketOrder.askedPayment(): PaymentElsewhere? {
    val request = requests.firstOrNull() ?: return null
    val amount = request.amountInSats() ?: return null
    val options = request.paymentOptions()
    val option = options.firstOrNull { it.bolt11() != null } ?: options.firstOrNull() ?: return null
    return PaymentElsewhere(key, request.id, option.mediumCode, option.bolt11() ?: option.request.trim(), amount)
}

sealed interface OrderPaymentOutcome {
    /** The money moved. With [receiptSent] false the seller doesn't know yet: [OrderPayments.sendReceipt] tries again. */
    data class Paid(
        val record: OrderPaymentRecord,
        val receiptSent: Boolean,
        /** What went wrong after the payment, if anything. Never a reason to pay again. */
        val notice: UserNotice? = null,
    ) : OrderPaymentOutcome

    /** It may have gone through. Nothing else pays this order until [OrderPayments.checkAgain] or [OrderPayments.giveUp] says. */
    data class Unclear(
        val record: OrderPaymentRecord,
        val notice: UserNotice,
    ) : OrderPaymentOutcome

    /** No money moved. [elsewhere] is the same payment for another wallet, when one could make it. */
    data class NotPaid(
        val notice: UserNotice,
        val elsewhere: PaymentElsewhere? = null,
    ) : OrderPaymentOutcome

    /** No in-app wallet can pay it: hand it to another one. */
    data class PayElsewhere(
        val payment: PaymentElsewhere,
    ) : OrderPaymentOutcome

    /** The buyer has to accept [check]'s warnings first: pass them as `accepted`. */
    data class NeedsConfirmation(
        val check: PaymentRequestCheck,
    ) : OrderPaymentOutcome

    /** The request can't be paid: [check] says why. */
    data class Blocked(
        val check: PaymentRequestCheck,
    ) : OrderPaymentOutcome
}

/**
 * Pays orders with [wallet] and tells the seller.
 *
 * Each payment is on disk before the money moves, and while it is unsettled nothing else pays that
 * order, so neither a crash nor a second tap pays twice. A payment that began runs to its end and
 * sends its receipt even when the screen closes.
 */
class OrderPayments(
    private val book: OrderBook,
    private val actions: OrderActions,
    private val store: MarketDeviceStore,
    private val wallet: OrderWallet,
    private val now: () -> Long = TimeUtils::now,
) {
    val state: StateFlow<MarketDeviceState> get() = store.flow

    /** False for an account that isn't saved: every payment needs the buyer's yes to that, `withoutRecord`. */
    val keepsRecords: Boolean get() = store.outlivesSession

    /**
     * The order a payment, a receipt or a check is under way for now, whichever screen began it. Until it
     * ends its record says nothing about how it went, and [giveUp] refuses.
     */
    val running: StateFlow<OrderKey?> get() = store.running

    /** The last payment made for the order, settled or not. */
    fun paymentOf(key: OrderKey): OrderPaymentRecord? = store.paymentOf(key)

    /** [request] against its order at this moment, with what only this device knows: [pay] asks for the same warnings. */
    fun check(
        key: OrderKey,
        request: PaymentRequestEvent,
    ): PaymentRequestCheck {
        val seen = PaymentRequestCheck.of(request, book[key], now())
        if (!seen.isPayable) return seen
        // This device remembers a payment even when its receipt isn't loaded.
        val known =
            buildSet {
                if (paidBefore(key) { true } != null) add(RequestWarning.PAID_BEFORE)
                if (mayBePaidUnrecorded(key)) add(RequestWarning.SAVED_PAYMENTS_LOST)
            }
        return seen.copy(warnings = seen.warnings + known)
    }

    /**
     * Pays [request] with [option]. The request is checked again here, right before paying.
     * [accepted] are the warnings the buyer saw and said yes to. An account that isn't saved forgets the
     * payment when the app closes: it gets [MarketNotice.PaymentNotKept] until [withoutRecord] says the buyer knows.
     */
    suspend fun pay(
        key: OrderKey,
        request: PaymentRequestEvent,
        option: PaymentOptionTag,
        accepted: Set<RequestWarning> = emptySet(),
        payWith: PayWith = PayWith.PaymentOrder,
        withoutRecord: Boolean = false,
    ): OrderPaymentOutcome =
        paying(key) {
            unsettled(key, option.bolt11())?.let { return@paying it }
            paidBefore(key) { it.requestId == request.id || it.reference.equals(option.bolt11(), ignoreCase = true) }?.let { return@paying it }

            val check = check(key, request)
            val amount = check.amountInSats
            if (check.isPayable && isForgotten(withoutRecord)) return@paying OrderPaymentOutcome.NotPaid(MarketNotice.PaymentNotKept)
            if (!check.isPayable || amount == null || check.option(option)?.isPayable != true) return@paying OrderPaymentOutcome.Blocked(check)
            if (!accepted.containsAll(check.warnings)) return@paying OrderPaymentOutcome.NeedsConfirmation(check)

            payOption(key, request.id, option, amount, request.requestExpiration(), payWith)
        }

    /**
     * Pays the order's proposed total to the seller's Lightning address without waiting for a
     * request, for sellers who ask for that (`payment_preference` lud16). [walletChecked]: the buyer
     * was told [MarketNotice.SavedPaymentsLost], looked in their wallet and pays anyway.
     */
    suspend fun payDirectly(
        key: OrderKey,
        lightningAddress: String,
        walletChecked: Boolean = false,
        payWith: PayWith = PayWith.PaymentOrder,
        withoutRecord: Boolean = false,
    ): OrderPaymentOutcome =
        paying(key) {
            unsettled(key, null)?.let { return@paying it }
            paidBefore(key) { true }?.let { return@paying it }
            if (!walletChecked && mayBePaidUnrecorded(key)) return@paying OrderPaymentOutcome.NotPaid(MarketNotice.SavedPaymentsLost)
            val amount = directAmount(key)
            if (isForgotten(withoutRecord)) return@paying OrderPaymentOutcome.NotPaid(MarketNotice.PaymentNotKept)
            if (!isPlaced(key)) return@paying OrderPaymentOutcome.NotPaid(MarketNotice.NotConfirmedByRelay)
            payOption(key, null, PaymentOptionTag(PaymentMedium.LIGHTNING, lightningAddress), amount, null, payWith)
        }

    /** [payDirectly] with ecash of one of the seller's [mints], for sellers who prefer `ecash`. */
    suspend fun payDirectlyWithEcash(
        key: OrderKey,
        mints: List<String>,
        walletChecked: Boolean = false,
        withoutRecord: Boolean = false,
    ): OrderPaymentOutcome =
        paying(key) {
            unsettled(key, null)?.let { return@paying it }
            paidBefore(key) { true }?.let { return@paying it }
            if (!walletChecked && mayBePaidUnrecorded(key)) return@paying OrderPaymentOutcome.NotPaid(MarketNotice.SavedPaymentsLost)
            val amount = directAmount(key)
            if (isForgotten(withoutRecord)) return@paying OrderPaymentOutcome.NotPaid(MarketNotice.PaymentNotKept)
            if (!isPlaced(key)) return@paying OrderPaymentOutcome.NotPaid(MarketNotice.NotConfirmedByRelay)
            payEcash(key, null, mints, amount)
        }

    private fun isForgotten(withoutRecord: Boolean) = !store.outlivesSession && !withoutRecord

    /** Without a request the merchant may not even know the order: they have to before they get money for it. */
    private suspend fun isPlaced(key: OrderKey): Boolean =
        try {
            actions.isPlaced(key)
        } catch (e: CancellationException) {
            throw e
        } catch (e: UserNoticeException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not send the order again", e)
            false
        }

    /** [record], which was begun and isn't over, against its order at this moment: the seller may have cancelled since. */
    fun checkBegun(record: OrderPaymentRecord): BegunPaymentCheck {
        val order = record.key?.let { book[it] }
        if (order?.creation == null) return BegunPaymentCheck(setOf(RequestBlocker.UNKNOWN_ORDER))
        val request = order.requests.firstOrNull { it.id == record.requestId }
        val check = request?.let { PaymentRequestCheck.of(it, order, now()) }
        val blockers = check?.blockers.orEmpty().toMutableSet()
        if (order.isCancelled) blockers.add(RequestBlocker.CANCELLED)
        if (order.status == OrderStatus.COMPLETED) blockers.add(RequestBlocker.ALREADY_PAID)
        if (request == null) {
            if (record.requestId != null) blockers.add(RequestBlocker.UNKNOWN_ORDER)
            if (order.isConfirmed || order.hasPaymentClaim) blockers.add(RequestBlocker.ALREADY_PAID)
        }
        // An invoice from a Lightning address ends on its own.
        if (record.isLightning && PaymentProblem.EXPIRED in OrderMoneyChecks.ofInvoice(record.reference, record.amountInSats, now())) blockers.add(RequestBlocker.EXPIRED)

        val warnings = check?.warnings.orEmpty().toMutableSet()
        // Paid without a request, and then the seller asked for something.
        if (record.requestId == null && order.liveRequests(now()).isNotEmpty()) warnings.add(RequestWarning.REQUESTS_DIFFER)
        return BegunPaymentCheck(blockers, warnings)
    }

    /**
     * Asks the wallet that may have made an unclear Lightning payment what became of it. No other wallet is asked.
     * A wallet that can only be asked by paying the same invoice again is left alone once the seller doesn't
     * wait for it any more ([checkBegun]), or when [mayPay] says no: then it stays unclear.
     */
    suspend fun checkAgain(
        key: OrderKey,
        mayPay: (OrderPaymentRecord) -> Boolean = { true },
    ): OrderPaymentOutcome? =
        paying(key) {
            val record = store.paymentOf(key)?.takeIf { it.isUnclear && it.isLightning } ?: return@paying null
            val outcome =
                try {
                    record.payer?.let { wallet.checkInvoice(record.reference, it) { mayPay(record) && checkBegun(record).isWanted } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Could not ask a wallet about an order payment", e)
                    null
                }
            if (outcome == null) OrderPaymentOutcome.Unclear(record, record.unclearNotice()) else settle(record, outcome)
        }

    /**
     * The buyer looked in their wallet: the unclear payment did not go through. False, and nothing is
     * forgotten, while it still runs or when it turned into something else since: they couldn't know yet.
     */
    suspend fun giveUp(key: OrderKey): Boolean {
        val seen = store.paymentOf(key) ?: return false
        if (store.running.value == key) return false
        return paying(key) {
            val isWhatTheyMean = store.paymentOf(key) == seen && !seen.isSettled && seen.state != OrderPaymentState.PAID
            if (isWhatTheyMean) store.forgetUnsettled(key)
            isWhatTheyMean
        }
    }

    /** Another wallet was opened with [payment]. Until the buyer says how it went, nothing else pays the order. */
    suspend fun startedElsewhere(payment: PaymentElsewhere) {
        paying(payment.key) { if (store.paymentOf(payment.key)?.isSettled != false) store.save(payment.record(OrderPaymentState.ELSEWHERE, null)) }
    }

    /** The payment waiting in another wallet, to ask the buyer about after a restart. */
    fun waitingElsewhere(key: OrderKey): PaymentElsewhere? = store.paymentOf(key)?.takeIf { it.state == OrderPaymentState.ELSEWHERE }?.let { PaymentElsewhere(key, it.requestId, it.medium, it.reference, it.amountInSats) }

    /**
     * The buyer paid with another wallet. [proof] is the preimage or the transaction id, when they
     * have it; without one the receipt only says they paid.
     * @throws UserNoticeException when a preimage is not the invoice's.
     */
    suspend fun markAsPaid(
        payment: PaymentElsewhere,
        proof: String? = null,
    ): OrderPaymentOutcome =
        paying(payment.key) {
            val evidence = proof?.trim()?.ifEmpty { null }
            if (evidence != null && payment.medium == PaymentMedium.LIGHTNING.code) {
                val hash = LnInvoiceUtil.parseInvoice(payment.reference)?.paymentHash
                if (hash != null && !isPreimageOf(evidence, hash)) throw UserNoticeException(MarketNotice.ProofDoesNotMatch)
            }
            val before = store.paymentOf(payment.key)
            if (before?.state == OrderPaymentState.PAID) return@paying finish(payment.key, before, null)
            val record = payment.record(OrderPaymentState.PAID, evidence)
            // The money is with the seller. Forgotten and then not written down, it would be asked for again.
            store.replaceUnsettled(payment.key, record)
            finish(payment.key, record, null)
        }

    /** Sends the receipt of a payment, again if the seller says they didn't get it. Pays nothing. */
    suspend fun sendReceipt(key: OrderKey): OrderPaymentOutcome? =
        paying(key) {
            val record = store.paymentOf(key)?.takeIf { it.state == OrderPaymentState.PAID || it.state == OrderPaymentState.RECEIPT_SENT } ?: return@paying null
            finish(key, record, null)
        }

    /**
     * Puts ecash taken out for the order back into the wallet, when no receipt went out with it: what a
     * crash in between leaves. False when there is none.
     * @throws UserNoticeException when the seller may have it already, or the wallet can't take it.
     */
    suspend fun takeBack(key: OrderKey): Boolean =
        paying(key) {
            val record = store.paymentOf(key)?.takeIf { it.state == OrderPaymentState.PAID && it.medium == PaymentMedium.ECASH.code } ?: return@paying false
            val token = record.proof ?: return@paying false
            // On disk first: after a crash halfway it goes on going back, and is never sent to the seller spent.
            store.startReturn(record)
            wallet.returnEcash(token)
            store.endReturn(record)
            // A receipt whose signing was refused is in the book: it says something that isn't so any more.
            receiptWith(record)?.let(book::forget)
            true
        }

    // One payment of the account at a time, and to its end.
    private suspend fun <T> paying(
        key: OrderKey,
        block: suspend () -> T,
    ): T = store.payingFor(key, block)

    /** What an earlier payment of the order that isn't over answers instead of paying again; null when the way is clear. */
    private suspend fun unsettled(
        key: OrderKey,
        invoice: String?,
    ): OrderPaymentOutcome? {
        val record = store.paymentOf(key) ?: return null
        return when (record.state) {
            OrderPaymentState.RECEIPT_SENT -> {
                null
            }

            OrderPaymentState.PAID -> {
                finish(key, record, null)
            }

            // The very invoice that was opened elsewhere can be paid here: it is paid once at most.
            OrderPaymentState.ELSEWHERE -> {
                if (record.isLightning && invoice != null && invoice.equals(record.reference, ignoreCase = true)) {
                    null
                } else {
                    OrderPaymentOutcome.Unclear(record, record.unclearNotice())
                }
            }

            OrderPaymentState.PAYING, OrderPaymentState.UNCLEAR -> {
                OrderPaymentOutcome.Unclear(record, record.unclearNotice())
            }
        }
    }

    /** A payment of the order that is over and that the seller was told about. */
    private fun paidBefore(
        key: OrderKey,
        matches: (OrderPaymentRecord) -> Boolean,
    ): OrderPaymentOutcome? =
        store.flow.value.payments
            .lastOrNull { it.order == key.toValue() && it.isSettled && matches(it) }
            ?.let { OrderPaymentOutcome.Paid(it, receiptSent = true) }

    private fun directAmount(key: OrderKey): Long {
        val order = book[key]?.takeIf { it.creation != null && it.myRole == OrderRole.BUYER } ?: throw UserNoticeException(MarketNotice.OrderNotFound)
        if (order.isClosed || order.isConfirmed || order.hasPaymentClaim) throw UserNoticeException(MarketNotice.NotPossibleNow)
        return order.proposedSats?.takeIf { it > 0 } ?: throw UserNoticeException(MarketNotice.NotPossibleNow)
    }

    private suspend fun payOption(
        key: OrderKey,
        requestId: String?,
        option: PaymentOptionTag,
        amount: Long,
        requestExpiration: Long?,
        payWith: PayWith,
    ): OrderPaymentOutcome {
        val address = option.lightningAddress()
        val bolt11 =
            option.bolt11() ?: address?.let {
                val fetched =
                    try {
                        wallet.invoiceFor(it, amount)
                    } catch (e: LightningInvoiceResolver.LightningAddressError) {
                        return OrderPaymentOutcome.NotPaid(e.notice)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        return OrderPaymentOutcome.NotPaid(InvoiceNotice.Unexpected(e.message))
                    }
                // The address is only a destination: what it answered has to be for this amount too.
                val problems = OrderMoneyChecks.ofInvoice(fetched, amount, now(), requestExpiration)
                if (problems.isNotEmpty()) return OrderPaymentOutcome.NotPaid(MarketNotice.InvoiceDoesNotFit(problems))
                fetched
            }

        if (bolt11 != null) {
            val elsewhere = PaymentElsewhere(key, requestId, option.mediumCode, bolt11, amount)
            // No payer here takes an amount beside the invoice, so one without an amount is typed into another wallet.
            val hasAmount = LnInvoiceUtil.parseInvoice(bolt11)?.amountMsat != null
            if (!hasAmount || payWith == PayWith.AnotherWallet || !wallet.canPayInvoices()) return OrderPaymentOutcome.PayElsewhere(elsewhere)
            return payInvoice(elsewhere.record(OrderPaymentState.PAYING, null), (payWith as? PayWith.Wallet)?.id)
        }

        if (option.medium == PaymentMedium.ECASH) {
            val request = CashuRequest.parse(option.request)
            val refusal =
                when {
                    request == null -> MarketNotice.EcashRequestUnsupported.Reason.UNREADABLE
                    request.isLocked -> MarketNotice.EcashRequestUnsupported.Reason.LOCKED
                    request.unit != "sat" -> MarketNotice.EcashRequestUnsupported.Reason.OTHER_UNIT
                    request.amount != null && request.amount != amount -> MarketNotice.EcashRequestUnsupported.Reason.OTHER_AMOUNT
                    else -> null
                }
            if (request == null || refusal != null) {
                return OrderPaymentOutcome.NotPaid(MarketNotice.EcashRequestUnsupported(refusal ?: MarketNotice.EcashRequestUnsupported.Reason.UNREADABLE))
            }
            return payEcash(key, requestId, request.mints, amount)
        }

        return OrderPaymentOutcome.PayElsewhere(PaymentElsewhere(key, requestId, option.mediumCode, option.request.trim(), amount))
    }

    private suspend fun payInvoice(
        record: OrderPaymentRecord,
        payer: String?,
    ): OrderPaymentOutcome {
        val key = requireNotNull(record.key)
        var paying = record.copy(openedElsewhere = store.paymentOf(key)?.state == OrderPaymentState.ELSEWHERE)
        store.save(paying)

        var notWritten: Exception? = null
        val outcome =
            try {
                wallet.payInvoice(record.reference, payer) { id ->
                    val next = paying.copy(payer = id)
                    try {
                        store.save(next)
                    } catch (e: Exception) {
                        notWritten = e
                        throw e
                    }
                    paying = next
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "The wallet failed on an order payment", e)
                InvoiceOutcome.Unclear(PayerFailure.Unexpected(e.message ?: e.toString()))
            }

        // That wallet was never asked, and the ones before it refused.
        notWritten?.let {
            notPaid(paying)
            throw it
        }
        return settle(paying, outcome)
    }

    private suspend fun settle(
        paying: OrderPaymentRecord,
        outcome: InvoiceOutcome,
    ): OrderPaymentOutcome {
        val key = requireNotNull(paying.key)
        return when (outcome) {
            is InvoiceOutcome.Paid -> {
                val hash = LnInvoiceUtil.parseInvoice(paying.reference)?.paymentHash
                // A wallet that answers something else than the secret still paid: say so without a proof.
                val preimage = outcome.preimage?.takeIf { hash != null && isPreimageOf(it, hash) }
                val paid = paying.copy(state = OrderPaymentState.PAID, proof = preimage)
                // The money is gone whatever the disk says, and a failed write must not stop the receipt. On disk
                // it is then still being paid, which nothing pays again.
                store.noteOf(paid)
                finish(key, paid, outcome.notice?.let { InvoicePaymentNotice.PaidWithNotice(it) })
            }

            is InvoiceOutcome.Unclear -> {
                unclear(paying, InvoicePaymentNotice.Unclear(outcome.failure))
            }

            is InvoiceOutcome.Refused -> {
                notPaid(paying)
                OrderPaymentOutcome.NotPaid(
                    InvoicePaymentNotice.NotPaid(outcome.failure),
                    PaymentElsewhere(key, paying.requestId, paying.medium, paying.reference, paying.amountInSats),
                )
            }
        }
    }

    /** No wallet here paid it. The other one it was opened in may have, which is a reason to refuse too. */
    private suspend fun notPaid(record: OrderPaymentRecord) {
        val key = requireNotNull(record.key)
        if (record.openedElsewhere) {
            store.noteOf(record.copy(state = OrderPaymentState.ELSEWHERE, payer = null, openedElsewhere = false))
        } else {
            store.noteUnpaid(key)
        }
    }

    private suspend fun payEcash(
        key: OrderKey,
        requestId: String?,
        mints: List<String>,
        amount: Long,
    ): OrderPaymentOutcome {
        val mint =
            try {
                wallet.ecashMint(mints, amount)
            } catch (e: UserNoticeException) {
                return OrderPaymentOutcome.NotPaid(e.notice)
            }
        val paying = OrderPaymentRecord(key.toValue(), requestId, PaymentMedium.ECASH.code, mint, amount, OrderPaymentState.PAYING, startedAt = now())
        store.save(paying)

        var kept: OrderPaymentRecord? = null
        var isUnsaved = false
        val failure =
            try {
                wallet.takeEcash(mint, amount) { token ->
                    // Only the disk may keep it: with the write failed the wallet has to, so this throws.
                    val paid = paying.copy(state = OrderPaymentState.PAID, proof = token)
                    isUnsaved = true
                    store.save(paid)
                    isUnsaved = false
                    kept = paid
                }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "The wallet failed on an ecash payment", e)
                e
            }

        // With the token on disk it is the seller's to redeem, whatever the wallet failed at afterwards.
        kept?.let { return finish(key, it, null) }
        if (failure is UserNoticeException) {
            store.noteUnpaid(key)
            return OrderPaymentOutcome.NotPaid(if (isUnsaved) MarketNotice.EcashNotSaved else failure.notice)
        }
        return unclear(paying, MarketNotice.EcashUnclear)
    }

    private suspend fun unclear(
        record: OrderPaymentRecord,
        notice: UserNotice,
    ): OrderPaymentOutcome {
        val unclear = record.copy(state = OrderPaymentState.UNCLEAR)
        // A failed write leaves it as being paid, which blocks the order just the same.
        store.noteOf(unclear)
        return OrderPaymentOutcome.Unclear(unclear, notice)
    }

    /** [paid] is over once a relay has the receipt for the seller: one that is only queued dies with the app. */
    private suspend fun finish(
        key: OrderKey,
        paid: OrderPaymentRecord,
        notice: UserNotice?,
    ): OrderPaymentOutcome {
        if (paid.returning) return OrderPaymentOutcome.Unclear(paid, MarketNotice.EcashGoingBack)
        var started = false
        val sent =
            try {
                val starting: suspend () -> Unit = {
                    store.startReceipt(paid)
                    started = true
                }
                // A receipt whose send failed is already in the book: the same message goes out again.
                val earlier = receiptWith(paid)
                if (earlier != null) actions.resend(earlier, starting) else actions.sendReceipt(key, paid.amountInSats, listOf(paid.toProof()), onSending = starting)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not send the receipt of an order", e)
                null
            }
        if (sent?.isAccepted != true) return OrderPaymentOutcome.Paid(paid.copy(receiptTried = paid.receiptTried || started), receiptSent = false, MarketNotice.ReceiptNotSent)
        if (paid.isSettled) return OrderPaymentOutcome.Paid(paid, receiptSent = true, notice)
        val done = paid.copy(state = OrderPaymentState.RECEIPT_SENT, receiptTried = true)
        store.noteOf(done)
        return OrderPaymentOutcome.Paid(done, receiptSent = true, notice)
    }

    private fun receiptWith(record: OrderPaymentRecord): PaymentReceiptEvent? {
        val identity = record.toProof().identity()
        return record.key
            ?.let { book[it] }
            ?.receipts
            ?.firstOrNull { receipt -> receipt.paymentProofs().any { it.identity() == identity } }
    }

    /** Ecash whose token was not kept never reached the seller, unless its receipt says it did; any other payment may have. */
    fun isEcashLost(record: OrderPaymentRecord): Boolean = record.isUnclear && record.medium == PaymentMedium.ECASH.code && record.key?.let { book[it] }?.hasPaymentClaim != true

    private fun OrderPaymentRecord.unclearNotice(): MarketNotice = if (isEcashLost(this)) MarketNotice.EcashUnclear else MarketNotice.PaymentUnclear

    /** The saved payments of before a damaged file are gone, and this order is from then: it may be paid already. */
    fun mayBePaidUnrecorded(key: OrderKey): Boolean {
        val lostAt = store.flow.value.paymentsLostAt ?: return false
        return (book[key]?.creation?.createdAt ?: 0L) <= lostAt
    }

    private val OrderPaymentRecord.isUnclear get() = state == OrderPaymentState.PAYING || state == OrderPaymentState.UNCLEAR

    private fun PaymentElsewhere.record(
        state: OrderPaymentState,
        proof: String?,
    ) = OrderPaymentRecord(key.toValue(), requestId, medium, reference, amountInSats, state, proof, now())

    companion object {
        private const val TAG = "OrderPayments"
    }
}
