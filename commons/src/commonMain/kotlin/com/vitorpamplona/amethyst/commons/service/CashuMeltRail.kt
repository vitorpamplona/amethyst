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

import com.vitorpamplona.amethyst.commons.cashu.MeltFunding
import com.vitorpamplona.amethyst.commons.cashu.MeltWallet
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltNotPaidException
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltRecordAbortedException
import com.vitorpamplona.amethyst.commons.cashu.ops.describeMintError
import com.vitorpamplona.amethyst.commons.cashu.ops.toCashuMeltNotice
import com.vitorpamplona.amethyst.commons.model.payments.PayerFailure
import com.vitorpamplona.amethyst.commons.model.payments.PaymentAttempt
import com.vitorpamplona.amethyst.commons.notices.CashuMeltNotice
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch

/**
 * The cashu rail, shared by the zap and the podcast (V4V) paths: settles a list of invoices
 * by melting ecash, one lane per invoice, and says what each failure means for the money.
 *
 * The plan comes first and covers every invoice ([MeltWallet.planMeltFunding]). When the
 * wallet cannot fund them all nothing is melted and the user is told why. That ends the
 * payment: the user picked this wallet, and when it cannot pay nothing goes to another wallet
 * or to a wallet app on its own. What to do next is theirs to decide. The default NWC wallet
 * fails the same way. Never a partial plan either — for a split the user saw one amount and
 * tapped once, so paying only some recipients is worse than paying none.
 *
 * Different mints melt in parallel, one mint serializes on its spend lock. Synchronous,
 * unlike the NWC rail: each invoice settles with a preimage or fails before the lane ends, so
 * the caller's UI completes on real settlement. No outer timeout, on purpose: a lane
 * cancelled on a timer can land after the mint spent the proofs, silently skipping the change,
 * delete and history bookkeeping that keeps that money. The mint client's request timeouts
 * bound a stuck melt.
 *
 * What a lane's failure says about the money decides what is reported:
 *  - [MeltNotPaidException]: nothing was spent (refused quote, refused melt) and the wallet
 *    rolled itself back. Reported with the melt's own reason; the other lanes are not touched.
 *  - [MeltRecordAbortedException]: the invoice WAS paid and only the wallet's bookkeeping
 *    failed. Counted as settled and reported with its own notice — a "failed" title would
 *    invite a retry that pays the recipient twice.
 *  - anything else (denied signer, inconclusive melt state): reported, never retried.
 */
internal class CashuMeltRail<T>(
    private val wallet: MeltWallet,
    private val invoiceOf: (T) -> String,
    private val amountSatsOf: (T) -> Long,
    /** A settled melt: with its preimage, or without when only the payment is known. */
    private val onSettled: suspend (item: T, preimage: String?, paidSats: Long) -> Unit,
    /** For the user: the melt's reason. [item] is null when the report is about the whole list. */
    private val onReport: suspend (item: T?, notice: CashuMeltNotice) -> Unit,
) {
    suspend fun pay(
        items: List<T>,
        onProgress: (percent: Float) -> Unit = {},
    ) {
        if (items.isEmpty()) return
        when (val funding = wallet.planMeltFunding(items.map(amountSatsOf))) {
            is MeltFunding.Planned -> {
                melt(funding.byMint, items, onProgress) { index, attempt -> attempt.meltNotice()?.let { onReport(items[index], it) } }
            }

            is MeltFunding.NotReady, is MeltFunding.TooShort -> {
                Log.i(TAG) { "Cashu melt not planned (${funding::class.simpleName}); nothing is melted" }
                onReport(null, funding.cannotFund(items.sumOf(amountSatsOf)))
            }
        }
    }

    /**
     * Like [pay], for the payment order: answers what happened to each item, in order, and
     * reports nothing. A wallet that cannot fund the whole list melts nothing and refuses
     * every item, so the next payer in the order may pay them.
     */
    suspend fun attempts(
        items: List<T>,
        onProgress: (percent: Float) -> Unit = {},
    ): List<PaymentAttempt> {
        if (items.isEmpty()) return emptyList()
        return when (val funding = wallet.planMeltFunding(items.map(amountSatsOf))) {
            is MeltFunding.Planned -> {
                val results = arrayOfNulls<PaymentAttempt>(items.size)
                melt(funding.byMint, items, onProgress) { index, attempt -> results[index] = attempt }
                results.map { it ?: PaymentAttempt.Unclear(PayerFailure.CashuMelt(CashuMeltNotice.Unconfirmed("no outcome"))) }
            }

            is MeltFunding.NotReady, is MeltFunding.TooShort -> {
                Log.i(TAG) { "Cashu melt not planned (${funding::class.simpleName}); nothing is melted" }
                val refused = PaymentAttempt.Refused(PayerFailure.CashuMelt(funding.cannotFund(items.sumOf(amountSatsOf))))
                List(items.size) { refused }
            }
        }
    }

    @OptIn(ExperimentalAtomicApi::class)
    private suspend fun melt(
        byMint: Map<String, List<Int>>,
        items: List<T>,
        onProgress: (percent: Float) -> Unit,
        onLane: suspend (index: Int, attempt: PaymentAttempt) -> Unit,
    ) {
        val done = AtomicInt(0)

        fun tick() = onProgress(done.incrementAndFetch().toFloat() / items.size)

        val lanes = byMint.flatMap { (mintUrl, indexes) -> indexes.map { mintUrl to it } }
        runSpendLanes(lanes) { (mintUrl, index) ->
            val item = items[index]
            try {
                val melt = wallet.settle(mintUrl, invoiceOf(item))
                Log.i(TAG) { "Cashu melt settled ${melt.paidAmount} sat (fee ${melt.fees})" }
                onSettled(item, melt.preimage, melt.paidAmount)
                onLane(index, PaymentAttempt.Paid(melt.preimage))
                tick()
            } catch (e: CancellationException) {
                throw e
            } catch (e: MeltRecordAbortedException) {
                Log.i(TAG) { "Cashu melt settled ${e.failure.paidSats} sat but recording failed" }
                onSettled(item, null, e.failure.paidSats)
                onLane(index, PaymentAttempt.PaidWithNotice(PayerFailure.CashuMelt(e.failure)))
                tick()
            } catch (e: MeltNotPaidException) {
                Log.i(TAG) { "Cashu melt did not pay the invoice: ${e.failure}" }
                onLane(index, PaymentAttempt.Refused(PayerFailure.CashuMelt(e.failure)))
                tick()
            } catch (e: Exception) {
                Log.i(TAG) { "Cashu melt failed: ${describeMintError(e)}" }
                onLane(index, PaymentAttempt.Unclear(PayerFailure.CashuMelt(e.toCashuMeltNotice())))
                tick()
            }
        }
    }

    private fun PaymentAttempt.meltNotice(): CashuMeltNotice? =
        when (this) {
            is PaymentAttempt.Paid, PaymentAttempt.NotApplicable -> null
            is PaymentAttempt.PaidWithNotice -> (failure as? PayerFailure.CashuMelt)?.notice
            is PaymentAttempt.Refused -> (failure as? PayerFailure.CashuMelt)?.notice
            is PaymentAttempt.Unclear -> (failure as? PayerFailure.CashuMelt)?.notice
        }

    private companion object {
        const val TAG = "CashuMeltRail"
    }
}
