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
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.NwcReply
import com.vitorpamplona.amethyst.commons.model.payments.PayerFailure
import com.vitorpamplona.amethyst.commons.model.payments.PaymentAttempt
import com.vitorpamplona.amethyst.commons.model.payments.PaymentAttempts
import com.vitorpamplona.amethyst.commons.model.payments.PaymentSource
import com.vitorpamplona.amethyst.commons.notices.NwcFailure
import com.vitorpamplona.amethyst.commons.tor.MoneyOpRelayRouting
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * One payer of a list of invoices: an NWC wallet, a CLINK debit, or ecash melted at a mint.
 * Answers one [PaymentAttempt] per item, in the order of [items], once each has settled or
 * failed.
 */
fun interface InvoicePayer<T> {
    suspend fun pay(items: List<T>): List<PaymentAttempt>
}

/** What became of each item once every payer in the order had its turn. */
data class PaymentRouting<T>(
    val paid: List<T>,
    /** The proof of payment of each paid item whose payer returned one. */
    val preimages: Map<T, String> = emptyMap(),
    /** Paid, with something to tell the user (a melt that paid but could not be recorded). */
    val paidWithNotice: List<Pair<T, PayerFailure>>,
    /** May have paid, or may still: no other payer tried, and the user hears why. */
    val unclear: List<Pair<T, PayerFailure>>,
    /** Every payer refused before any money moved, each with the last payer's reason; null when there was no payer. */
    val refused: List<Pair<T, PayerFailure?>>,
) {
    val isEmpty get() = paid.isEmpty() && paidWithNotice.isEmpty() && unclear.isEmpty() && refused.isEmpty()
}

/**
 * Pays invoices through the user's payment order, falling back to the next payer only when
 * one refuses before any money moved.
 *
 * The first payer gets every item; whatever it refuses goes to the next one, and so on. An
 * answer that leaves the money unknown (no reply, a failed payment attempt, a mint that has not
 * said) ends that item there: a second payer could pay the recipient twice. The same invoice is
 * handed to each payer, so a payee who already took it cannot be paid twice either.
 */
object PaymentRouter {
    private const val TAG = "PaymentRouter"

    suspend fun <T> route(
        items: List<T>,
        payers: List<InvoicePayer<T>>,
        onProgress: (percent: Float) -> Unit = {},
    ): PaymentRouting<T> {
        val paid = mutableListOf<T>()
        val preimages = HashMap<T, String>()
        val paidWithNotice = mutableListOf<Pair<T, PayerFailure>>()
        val unclear = mutableListOf<Pair<T, PayerFailure>>()
        var pending: List<Pair<T, PayerFailure?>> = items.map { it to null }

        for ((stage, payer) in payers.withIndex()) {
            if (pending.isEmpty()) break
            val batch = pending.map { it.first }
            val attempts =
                try {
                    payer.pay(batch)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A payer that throws before answering may have sent requests: unclear, never retried.
                    Log.w(TAG, "Payer $stage failed", e)
                    List(batch.size) { PaymentAttempt.Unclear(PayerFailure.Unexpected(e.message ?: e.toString())) }
                }

            val next = mutableListOf<Pair<T, PayerFailure?>>()
            pending.forEachIndexed { index, (item, earlier) ->
                when (val attempt = attempts.getOrNull(index)) {
                    is PaymentAttempt.Paid -> {
                        paid += item
                        attempt.preimage?.let { preimages[item] = it }
                    }

                    is PaymentAttempt.PaidWithNotice -> {
                        paidWithNotice += item to attempt.failure
                    }

                    is PaymentAttempt.Unclear -> {
                        unclear += item to attempt.failure
                    }

                    is PaymentAttempt.Refused -> {
                        next += item to attempt.failure
                    }

                    PaymentAttempt.NotApplicable -> {
                        next += item to earlier
                    }

                    null -> {
                        unclear += item to PayerFailure.Unexpected("no answer")
                    }
                }
            }
            if (next.isNotEmpty() && stage < payers.lastIndex) {
                Log.i(TAG) { "${next.size} of ${batch.size} items not paid by payer $stage; trying the next one" }
            }
            pending = next
            onProgress((items.size - pending.size).toFloat() / items.size.coerceAtLeast(1))
        }

        return PaymentRouting(
            paid = paid,
            preimages = preimages,
            paidWithNotice = paidWithNotice,
            unclear = unclear,
            refused = pending,
        )
    }
}

/**
 * How one kind of invoice reads to the payers: its BOLT11, its amount, and what the NWC
 * request and a settled melt record about it.
 */
class InvoiceItems<T>(
    val invoiceOf: (T) -> String,
    val amountSatsOf: (T) -> Long,
    /** The note a NWC payment counts toward while it is pending, so its zap amount shows. */
    val zappedNote: Note? = null,
    val nwcMetadataOf: (T) -> Map<String, Any?>? = { null },
    val onMeltSettled: suspend (item: T, preimage: String?, paidSats: Long) -> Unit = { _, _, _ -> },
)

/** Builds the [InvoicePayer] of each [PaymentSource] for an account. */
class AccountInvoicePayers(
    private val account: Account,
    private val moneyOpRelays: MoneyOpRelayRouting,
) {
    fun <T> payerFor(
        source: PaymentSource,
        items: InvoiceItems<T>,
    ): InvoicePayer<T> =
        when (source) {
            is PaymentSource.Nwc -> nwc(source, items)
            is PaymentSource.ClinkDebit -> clinkDebit(source, items)
            is PaymentSource.Cashu -> cashuMelt(items)
        }

    /** Every Lightning payer of the account's order, in order. */
    fun <T> orderedPayers(items: InvoiceItems<T>): List<InvoicePayer<T>> = account.settings.lightningPayers().map { payerFor(it, items) }

    private fun <T> nwc(
        source: PaymentSource.Nwc,
        items: InvoiceItems<T>,
    ) = InvoicePayer<T> { batch ->
        coroutineScope {
            batch
                .map { item ->
                    async {
                        try {
                            when (
                                val reply =
                                    account.zaps.payInvoiceOverNwc(
                                        bolt11 = items.invoiceOf(item),
                                        walletUri = source.wallet.uri,
                                        zappedNote = items.zappedNote,
                                        metadata = items.nwcMetadataOf(item),
                                    )
                            ) {
                                is NwcReply.Answered -> PaymentAttempts.nwc(reply.response)
                                NwcReply.TimedOut -> PaymentAttempts.nwcTimeout
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // Thrown while building, signing or sending the request: nothing reached the wallet.
                            Log.w(TAG, "NWC request to ${source.wallet.name} not sent", e)
                            PaymentAttempt.Refused(PayerFailure.Nwc(NwcFailure.Refused(e.message ?: e.toString())))
                        }
                    }
                }.awaitAll()
        }
    }

    private fun <T> clinkDebit(
        source: PaymentSource.ClinkDebit,
        items: InvoiceItems<T>,
    ) = InvoicePayer<T> { batch ->
        val pointer = source.wallet.pointer
        if (pointer.relays.isEmpty()) {
            // Nothing can be sent without a relay to send it to.
            return@InvoicePayer List(batch.size) { PaymentAttempt.Refused(PayerFailure.ClinkDebit(null)) }
        }
        coroutineScope {
            batch
                .map { item ->
                    async {
                        PaymentAttempts.clinkDebit(ClinkDebitPayer.payInvoice(account, moneyOpRelays, pointer, items.invoiceOf(item)))
                    }
                }.awaitAll()
        }
    }

    private fun <T> cashuMelt(items: InvoiceItems<T>) =
        InvoicePayer<T> { batch ->
            CashuMeltRail<T>(
                wallet = account.cashuWalletState,
                invoiceOf = items.invoiceOf,
                amountSatsOf = items.amountSatsOf,
                onSettled = items.onMeltSettled,
                onReport = { _, _ -> },
            ).attempts(batch)
        }

    private companion object {
        const val TAG = "AccountInvoicePayers"
    }
}
