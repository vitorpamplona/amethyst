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
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.isPreimageOf
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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

    /** [payer] is the id of the one wallet that may pay; null leaves it to the payment order. */
    suspend fun payInvoice(
        bolt11: String,
        payer: String? = null,
    ): InvoiceOutcome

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
                PaymentMedium.LIGHTNING -> "lightning:$reference"
                PaymentMedium.BITCOIN -> "bitcoin:$reference?amount=${satsToBtc(amountInSats)}"
                else -> reference
            }

    private fun satsToBtc(sats: Long): String = "${sats / SATS_PER_BTC}.${(sats % SATS_PER_BTC).toString().padStart(8, '0')}"

    companion object {
        private const val SATS_PER_BTC = 100_000_000L
    }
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
     * [accepted] are the warnings the buyer saw and said yes to.
     */
    suspend fun pay(
        key: OrderKey,
        request: PaymentRequestEvent,
        option: PaymentOptionTag,
        accepted: Set<RequestWarning> = emptySet(),
        payWith: PayWith = PayWith.PaymentOrder,
    ): OrderPaymentOutcome =
        paying {
            unsettled(key, option.bolt11())?.let { return@paying it }
            paidBefore(key) { it.requestId == request.id || it.reference.equals(option.bolt11(), ignoreCase = true) }?.let { return@paying it }

            val check = check(key, request)
            val amount = check.amountInSats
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
    ): OrderPaymentOutcome =
        paying {
            unsettled(key, null)?.let { return@paying it }
            paidBefore(key) { true }?.let { return@paying it }
            if (!walletChecked && mayBePaidUnrecorded(key)) return@paying OrderPaymentOutcome.NotPaid(MarketNotice.SavedPaymentsLost)
            val amount = directAmount(key)
            payOption(key, null, PaymentOptionTag(PaymentMedium.LIGHTNING, lightningAddress), amount, null, payWith)
        }

    /** [payDirectly] with ecash of one of the seller's [mints], for sellers who prefer `ecash`. */
    suspend fun payDirectlyWithEcash(
        key: OrderKey,
        mints: List<String>,
        walletChecked: Boolean = false,
    ): OrderPaymentOutcome =
        paying {
            unsettled(key, null)?.let { return@paying it }
            paidBefore(key) { true }?.let { return@paying it }
            if (!walletChecked && mayBePaidUnrecorded(key)) return@paying OrderPaymentOutcome.NotPaid(MarketNotice.SavedPaymentsLost)
            payEcash(key, null, mints, directAmount(key))
        }

    /** Asks the wallet for an unclear Lightning payment again. The same invoice, so it can't be taken twice. */
    suspend fun checkAgain(key: OrderKey): OrderPaymentOutcome? =
        paying {
            val record = store.paymentOf(key)?.takeIf { it.isUnclear && it.isLightning } ?: return@paying null
            if (!wallet.canPayInvoices()) return@paying OrderPaymentOutcome.Unclear(record, record.unclearNotice())
            payInvoice(record)
        }

    /** The buyer looked in their wallet: the unclear payment did not go through. */
    suspend fun giveUp(key: OrderKey) {
        paying { if (store.paymentOf(key)?.state != OrderPaymentState.PAID) store.forgetUnsettled(key) }
    }

    /** Another wallet was opened with [payment]. Until the buyer says how it went, nothing else pays the order. */
    suspend fun startedElsewhere(payment: PaymentElsewhere) {
        paying { if (store.paymentOf(payment.key)?.isSettled != false) store.save(payment.record(OrderPaymentState.ELSEWHERE, null)) }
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
        paying {
            val evidence = proof?.trim()?.ifEmpty { null }
            if (evidence != null && payment.medium == PaymentMedium.LIGHTNING.code) {
                val hash = LnInvoiceUtil.parseInvoice(payment.reference)?.paymentHash
                if (hash != null && !isPreimageOf(evidence, hash)) throw UserNoticeException(MarketNotice.ProofDoesNotMatch)
            }
            val before = store.paymentOf(payment.key)
            if (before?.state == OrderPaymentState.PAID) return@paying finish(payment.key, before, null)
            val record = payment.record(OrderPaymentState.PAID, evidence)
            store.forgetUnsettled(payment.key)
            store.save(record)
            finish(payment.key, record, null)
        }

    /** Sends the receipt of a payment whose first try failed. Pays nothing. */
    suspend fun sendReceipt(key: OrderKey): OrderPaymentOutcome? =
        paying {
            val record = store.paymentOf(key)?.takeIf { it.state == OrderPaymentState.PAID } ?: return@paying null
            finish(key, record, null)
        }

    /**
     * Puts ecash taken out for the order back into the wallet, when no receipt went out with it: what a
     * crash in between leaves. False when there is none.
     * @throws UserNoticeException when the seller may have it already, or the wallet can't take it.
     */
    suspend fun takeBack(key: OrderKey): Boolean =
        paying {
            val record = store.paymentOf(key)?.takeIf { it.state == OrderPaymentState.PAID && it.medium == PaymentMedium.ECASH.code } ?: return@paying false
            val token = record.proof ?: return@paying false
            if (record.receiptTried) throw UserNoticeException(MarketNotice.NotPossibleNow)
            wallet.returnEcash(token)
            store.forgetUnsettled(key)
            true
        }

    // One payment at a time, and to its end: a cancelled screen must not leave money unaccounted for.
    private suspend fun <T> paying(block: suspend () -> T): T = store.paying.withLock { withContext(NonCancellable) { block() } }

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
            return payInvoice(elsewhere.record(OrderPaymentState.PAYING, null).copy(payer = (payWith as? PayWith.Wallet)?.id))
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

    private suspend fun payInvoice(record: OrderPaymentRecord): OrderPaymentOutcome {
        val key = requireNotNull(record.key)
        val before = store.paymentOf(key)
        val asksAgain = record.isUnclear && before == record
        val paying = record.copy(state = OrderPaymentState.PAYING)
        store.save(paying)

        val outcome =
            try {
                wallet.payInvoice(record.reference, record.payer)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "The wallet failed on an order payment", e)
                InvoiceOutcome.Unclear(PayerFailure.Unexpected(e.message ?: e.toString()))
            }

        return when (outcome) {
            is InvoiceOutcome.Paid -> {
                val hash = LnInvoiceUtil.parseInvoice(record.reference)?.paymentHash
                // A wallet that answers something else than the secret still paid: say so without a proof.
                val preimage = outcome.preimage?.takeIf { hash != null && isPreimageOf(it, hash) }
                val paid = paying.copy(state = OrderPaymentState.PAID, proof = preimage)
                recordPaid(paid)
                finish(key, paid, outcome.notice?.let { InvoicePaymentNotice.PaidWithNotice(it) })
            }

            is InvoiceOutcome.Unclear -> {
                unclear(paying, InvoicePaymentNotice.Unclear(outcome.failure))
            }

            is InvoiceOutcome.Refused -> {
                // The wallet may refuse because it already paid this invoice the first time.
                if (asksAgain) return unclear(paying, MarketNotice.PaymentUnclear)
                store.forgetUnsettled(key)
                // The other wallet it was opened in may have paid it, which is a reason to refuse too.
                if (before?.state == OrderPaymentState.ELSEWHERE) store.save(before)
                OrderPaymentOutcome.NotPaid(
                    InvoicePaymentNotice.NotPaid(outcome.failure),
                    PaymentElsewhere(key, record.requestId, record.medium, record.reference, record.amountInSats),
                )
            }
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
        val failure =
            try {
                wallet.takeEcash(mint, amount) { token ->
                    val paid = paying.copy(state = OrderPaymentState.PAID, proof = token)
                    kept = paid
                    recordPaid(paid)
                }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "The wallet failed on an ecash payment", e)
                e
            }

        // With the token in hand it is the seller's to redeem, whatever the wallet failed at afterwards.
        kept?.let { return finish(key, it, null) }
        if (failure is UserNoticeException) {
            store.forgetUnsettled(key)
            return OrderPaymentOutcome.NotPaid(failure.notice)
        }
        return unclear(paying, MarketNotice.EcashUnclear)
    }

    /** The money is gone whatever the disk says: a failed write must not stop the receipt. */
    private suspend fun recordPaid(record: OrderPaymentRecord) =
        try {
            store.save(record)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not write down a payment that went through", e)
        }

    private suspend fun unclear(
        record: OrderPaymentRecord,
        notice: UserNotice,
    ): OrderPaymentOutcome {
        val unclear = record.copy(state = OrderPaymentState.UNCLEAR)
        store.save(unclear)
        return OrderPaymentOutcome.Unclear(unclear, notice)
    }

    private suspend fun finish(
        key: OrderKey,
        tried: OrderPaymentRecord,
        notice: UserNotice?,
    ): OrderPaymentOutcome =
        try {
            // From here on the seller may have it, whatever fails: ecash can't be taken back any more.
            val record = if (tried.receiptTried) tried else tried.copy(receiptTried = true).also { recordPaid(it) }
            val identity = record.toProof().identity()
            // A receipt whose send failed is already in the book: the same message goes out again.
            val earlier = book[key]?.receipts?.firstOrNull { receipt -> receipt.paymentProofs().any { it.identity() == identity } }
            if (earlier != null) actions.resend(earlier) else actions.sendReceipt(key, record.amountInSats, listOf(record.toProof()))
            val done = record.copy(state = OrderPaymentState.RECEIPT_SENT)
            recordPaid(done)
            OrderPaymentOutcome.Paid(done, receiptSent = true, notice)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not send the receipt of an order", e)
            OrderPaymentOutcome.Paid(tried, receiptSent = false, MarketNotice.ReceiptNotSent)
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
