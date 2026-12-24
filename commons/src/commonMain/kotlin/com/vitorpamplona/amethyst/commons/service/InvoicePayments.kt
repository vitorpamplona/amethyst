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
package com.vitorpamplona.amethyst.commons.service

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.CashuMeltZapEntry
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.payments.PayerFailure
import com.vitorpamplona.amethyst.commons.model.payments.PaymentSource
import com.vitorpamplona.amethyst.commons.notices.InvoicePaymentNotice
import com.vitorpamplona.amethyst.commons.notices.UserNotice
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.toLongValue
import kotlinx.coroutines.CancellationException

/** What became of one invoice paid through [InvoicePayments]. */
sealed interface InvoiceOutcome {
    /** Paid. [preimage] proves it when the payer returned one; [notice] is what failed after the payment, if anything. */
    data class Paid(
        val preimage: String?,
        val notice: PayerFailure? = null,
    ) : InvoiceOutcome

    /** It may have paid, or may still: nothing else tried, and nothing should, since a second payer could pay twice. */
    data class Unclear(
        val failure: PayerFailure,
    ) : InvoiceOutcome

    /** No in-app payer paid and no money moved; [failure] is the last payer's reason, null when none is on. */
    data class Refused(
        val failure: PayerFailure?,
    ) : InvoiceOutcome
}

/** What to tell the user about [this], or null for a clean payment. */
fun InvoiceOutcome.notice(): UserNotice? =
    when (this) {
        is InvoiceOutcome.Paid -> notice?.let { InvoicePaymentNotice.PaidWithNotice(it) }
        is InvoiceOutcome.Unclear -> InvoicePaymentNotice.Unclear(failure)
        is InvoiceOutcome.Refused -> InvoicePaymentNotice.NotPaid(failure)
    }

/**
 * Pays one BOLT11 invoice through the account's payment order: the first Lightning payer
 * that is on, then the next when one refuses before any money moved ([PaymentRouter]).
 * Every screen that pays an invoice in the app goes through here, so they all pay in the
 * order the user set, and fall back the same way.
 *
 * Confirming the amount is the caller's job: the zap button is a deliberate small tap,
 * while an invoice in a note, a napplet or a media server asks first.
 */
class InvoicePayments(
    private val account: Account,
) {
    private val payers = AccountInvoicePayers(account, account.moneyOpRelays)

    /** The Lightning payers, in order, that would pay an invoice now. */
    fun payers(): List<PaymentSource> = account.settings.lightningPayers()

    /** Whether any in-app payer is on. */
    fun canPay(): Boolean = payers().isNotEmpty()

    /**
     * Pays [bolt11]. With [only], that payer alone pays (a screen where the user picked
     * one); otherwise the payment order does. With [zappedNote], the payment counts toward
     * that note's zaps while it settles, as a zap's does.
     */
    suspend fun pay(
        bolt11: String,
        only: PaymentSource? = null,
        zappedNote: Note? = null,
    ): InvoiceOutcome {
        val sats = amountSats(bolt11)
        val payer = account.signer.pubKey
        val items =
            InvoiceItems<String>(
                invoiceOf = { it },
                amountSatsOf = { sats },
                zappedNote = zappedNote,
                onMeltSettled = { invoice, preimage, paidSats ->
                    zappedNote?.addCashuMeltZap(CashuMeltZapEntry(invoice, preimage, paidSats, TimeUtils.now(), payer))
                },
            )
        val sources = only?.let { listOf(it) } ?: payers()
        val routing = PaymentRouter.route(listOf(bolt11), sources.map { payers.payerFor(it, items) })
        return routing.outcomeOf(bolt11)
    }

    companion object {
        /** The amount of [bolt11] in sats, or 0 for one without an amount or that does not parse. */
        fun amountSats(bolt11: String): Long =
            try {
                LnInvoiceUtil.getAmountInSats(bolt11).toLongValue()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                0L
            }
    }
}

/** The outcome of [item] in a routing of a single invoice. */
fun <T> PaymentRouting<T>.outcomeOf(item: T): InvoiceOutcome {
    if (item in paid) return InvoiceOutcome.Paid(preimages[item])
    paidWithNotice.firstOrNull { it.first == item }?.let { return InvoiceOutcome.Paid(null, it.second) }
    unclear.firstOrNull { it.first == item }?.let { return InvoiceOutcome.Unclear(it.second) }
    return InvoiceOutcome.Refused(refused.firstOrNull { it.first == item }?.second)
}
