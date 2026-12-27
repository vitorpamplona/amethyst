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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Output
import kotlinx.coroutines.CancellationException

/**
 * What became of a payment, in the fields and exit codes every money verb shares. A caller that
 * retries failures must be able to tell the one it can retry from the one that may still settle:
 *
 * - `paid: true`: done.
 * - `paid: false` with a `pay_error`: nothing was paid; exit 1, `payment_failed`.
 * - `pay_unconfirmed: true` as well: nobody said. It may have gone through or still go through, so
 *   it must not be paid again; exit 124, `payment_unconfirmed`.
 */
internal object PayOutcome {
    /** The exit code of an unknown outcome, as of every timeout. */
    const val EXIT_UNKNOWN = 124

    fun paid(
        with: String?,
        preimage: String?,
        feesMillisats: Long? = null,
        extra: Map<String, Any?> = emptyMap(),
    ): Map<String, Any?> = mapOf("paid" to true, "preimage" to preimage, "paid_with" to with) + fees(feesMillisats) + extra

    /** Whole sats like every other amount, and the exact figure: most Lightning fees are under one sat. */
    fun fees(feesMillisats: Long?): Map<String, Any?> = if (feesMillisats == null) emptyMap() else mapOf("fees_paid_sats" to feesMillisats / 1000, "fees_paid_msat" to feesMillisats)

    fun failed(
        error: String,
        extra: Map<String, Any?> = emptyMap(),
    ): Map<String, Any?> = mapOf("paid" to false, "pay_error" to error) + extra

    fun unknown(
        error: String,
        extra: Map<String, Any?> = emptyMap(),
    ): Map<String, Any?> = mapOf("paid" to false, "pay_unconfirmed" to true, "pay_error" to error) + extra

    /**
     * Runs the call that pays. One that throws may have sent the payment first, so it is [unknown]:
     * the caller goes on to report it, with whatever else it paid.
     */
    suspend fun orUnknown(pay: suspend () -> Map<String, Any?>): Map<String, Any?> =
        try {
            pay()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            unknown("${reason(e)}; it may still pay, do not pay it again")
        }

    /**
     * Runs one share of a payment with several recipients. A share that throws did so before it
     * paid ([orUnknown] holds the rest), and must not hide what the others were paid. Without a
     * payer ([paying] false) the share was only to get an invoice.
     */
    suspend fun share(
        paying: Boolean,
        step: suspend () -> Map<String, Any?>?,
    ): Map<String, Any?>? =
        try {
            step()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (paying) failed(reason(e)) else mapOf("invoice_error" to reason(e))
        }

    private fun reason(e: Exception) = e.message ?: e::class.simpleName ?: "error"

    fun isUnknown(result: Map<String, Any?>): Boolean = result["pay_unconfirmed"] == true

    /** True for a result that was meant to pay (or to get an invoice) and did not. */
    fun isFailed(result: Map<String, Any?>): Boolean = result["paid"] == false || result["invoice_error"] != null

    /** Reports an unknown outcome and returns its exit code. */
    fun unconfirmed(
        detail: String,
        extra: Map<String, Any?> = emptyMap(),
    ): Int {
        Output.error("payment_unconfirmed", detail, extra)
        return EXIT_UNKNOWN
    }

    /**
     * The exit code of a verb that already printed [results], one per recipient: 0 when none of
     * them went wrong. An unknown outcome wins over a failure, since it is the one a retry of the
     * whole command would pay twice.
     */
    fun exit(results: List<Map<String, Any?>>): Int {
        val unknown = results.count { isUnknown(it) }
        val failed = results.count { isFailed(it) && !isUnknown(it) }
        return when {
            unknown > 0 -> unconfirmed("$unknown of ${results.size} payments may still go through; check them before paying again", mapOf("unconfirmed" to unknown, "failed" to failed))
            failed == 0 -> 0
            results.all { it["invoice_error"] != null } -> Output.error("invoice_failed", results.first()["invoice_error"].toString(), mapOf("failed" to failed))
            else -> Output.error("payment_failed", "$failed of ${results.size} recipients were not paid", mapOf("failed" to failed))
        }
    }
}
