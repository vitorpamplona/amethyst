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
package com.vitorpamplona.amethyst.cli.commands.cashu

import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.commands.PayOutcome
import com.vitorpamplona.amethyst.commons.cashu.CashuSpender
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltCompleted
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltNotPaidException
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltRecordAbortedException
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltUnconfirmedException
import com.vitorpamplona.amethyst.commons.cashu.ops.describeMintError
import kotlinx.coroutines.CancellationException

/**
 * Paying one BOLT-11 invoice with the wallet's ecash, once: what `cashu send ln` and
 * `--with cashu` share, on the app's own [CashuSpender] and wallet operations.
 */
internal object CashuMelt {
    sealed interface Outcome {
        /** The [PayOutcome] fields of this outcome, for a command that pays several invoices. */
        fun fields(): Map<String, Any?>
    }

    class Paid(
        val mint: String,
        val done: MeltCompleted,
    ) : Outcome {
        override fun fields() = PayOutcome.paid("cashu", done.preimage, done.fees * 1000, mapOf("mint_url" to mint))
    }

    /** Paid, but the wallet's own records of it could not be published. */
    class Unrecorded(
        val mint: String,
        val paidSats: Long,
        val detail: String,
    ) : Outcome {
        override fun fields() = PayOutcome.paid("cashu", null, null, mapOf("mint_url" to mint, "unrecorded" to true, "warning" to detail))
    }

    /** Not paid, and paying again is safe. [code] says why. */
    class Refused(
        val code: String,
        val detail: String,
    ) : Outcome {
        override fun fields() = PayOutcome.failed(detail)
    }

    /** The mint did not say whether it paid. */
    class Unknown(
        val detail: String,
    ) : Outcome {
        override fun fields() = PayOutcome.unknown(detail)
    }

    /** What a melt will cost at most: the mint gives back what it doesn't spend of [feeReserveSats]. */
    class Quote(
        val mint: String,
        val amountSats: Long,
        val feeReserveSats: Long,
        val inputFeeSats: Long,
        val balanceSats: Long,
    ) {
        val maxTotalSats get() = amountSats + feeReserveSats + inputFeeSats
    }

    /**
     * The mint [invoice] is paid from: [mint] when the user named one, else the app's pick, the
     * one that covers it with fee slack. Throws [CliFailure] when there is none.
     */
    private suspend fun mintFor(
        ctx: Context,
        invoice: String,
        mint: String?,
    ): String {
        val snap = ctx.cashuSnapshot()
        val sats = runCatching { CashuSpender.invoiceSatsBounds(invoice).first }.getOrNull()?.takeIf { it > 0 } ?: throw CliFailure("bad_args", "not a readable bolt11 invoice with an amount")
        return mint?.let { CashuSendCommands.walletMint(it, snap.mints) }
            ?: CashuSpender.meltMintFor(sats, snap.tokenEntries)
            ?: throw CliFailure("insufficient_funds", if (snap.mints.isEmpty()) "no mint configured; pass --mint URL" else "no mint holds $sats sat plus fees")
    }

    /** What paying [invoice] would cost. Spends nothing. */
    suspend fun quote(
        ctx: Context,
        invoice: String,
        mint: String?,
    ): Quote {
        val url = mintFor(ctx, invoice, mint)
        val ops = ctx.cashuOps()
        val quote =
            try {
                CashuSpender(ops).checkedMeltQuote(url, invoice, ::describeMintError)
            } catch (e: MeltNotPaidException) {
                throw CliFailure("payment_failed", describe(e))
            }
        val inputFee =
            try {
                ops.activeKeysetInputFeeFor(url, quote.amount + quote.feeReserve)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw CliFailure("mint_unreachable", describe(e))
            }
        return Quote(
            mint = url,
            amountSats = quote.amount,
            feeReserveSats = quote.feeReserve,
            inputFeeSats = inputFee,
            balanceSats = ctx.cashuSnapshot().balancesByMint[url] ?: 0L,
        )
    }

    /** Pays [invoice] once and never again, whatever comes of it. */
    suspend fun pay(
        ctx: Context,
        dataDir: DataDir,
        invoice: String,
        mint: String?,
    ): Outcome {
        val url =
            try {
                mintFor(ctx, invoice, mint)
            } catch (e: CliFailure) {
                return Refused(e.code, e.message ?: e.code)
            }
        val spender = CashuSpender(ctx.cashuOps())
        return try {
            CashuSendCommands.lockedSpend(dataDir, ctx, spender, url) { entries ->
                // Scrub stale proofs at this mint, then quote; the quote must match the
                // invoice and fit the fee slack before anything is spent (as the app's melt).
                val available = spender.freshEntriesAt(url, entries)
                if (available.isEmpty()) return@lockedSpend Refused("insufficient_funds", "no proofs available at $url")
                val quote = spender.checkedMeltQuote(url, invoice, ::describeMintError)
                Paid(url, ctx.cashuOps().meltToLightning(url, quote, available))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: MeltRecordAbortedException) {
            Unrecorded(url, e.failure.paidSats, describe(e))
        } catch (e: MeltUnconfirmedException) {
            Unknown(describe(e))
        } catch (e: MeltNotPaidException) {
            Refused("payment_failed", describe(e))
        } catch (e: Exception) {
            Refused(codeOf(e), describe(e))
        }
    }

    /** What a verb that asks a mint reports for [e]: a file of ours that doesn't read is not the mint's doing. */
    fun codeOf(e: Throwable): String = (e as? CliFailure)?.code ?: "mint_unreachable"

    fun describe(e: Throwable): String = e.message ?: e::class.simpleName ?: "error"
}
