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

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.commands.PayOutcome
import com.vitorpamplona.amethyst.commons.cashu.CashuSpender
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltNotPaidException
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltUnconfirmedException
import com.vitorpamplona.amethyst.commons.cashu.ops.MintQuoteStarted
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.CancellationException

/**
 * `amy cashu move SATS --from MINT --to MINT`: the app's top-up from another mint
 * ([CashuSpender.rebalance]), a melt at one mint that pays an invoice of the other.
 */
internal object CashuMoveCommand {
    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val satsArg = args.positional(0, "sats")
        val sats = requireNotNull(satsArg.toLongOrNull()?.takeIf { it > 0 }) { "sats must be a positive integer (got '$satsArg')" }
        val fromFlag = requireNotNull(args.flag("from")) { "cashu move needs --from MINT" }
        val toFlag = requireNotNull(args.flag("to")) { "cashu move needs --to MINT" }
        val dryRun = args.bool("dry-run")
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(1)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val snap = ctx.cashuSnapshot()
            val known = snap.mints + snap.balancesByMint.keys
            val from = CashuSendCommands.walletMint(fromFlag, known)
            val to = CashuSendCommands.walletMint(toFlag, snap.mints)
            require(from != to) { "--from and --to are the same mint" }
            // Proofs at a mint the wallet doesn't list are the ones a move is meant to bring home.
            if (to !in snap.mints) return Output.error("no_mint", "$to is not a mint of this wallet; add it with `amy cashu wallet edit --add-mint`")
            if (dryRun) return preview(ctx, from, to, sats)

            val spender = CashuSpender(ctx.cashuOps())
            var quote: MintQuoteStarted? = null
            var paid = false
            val target = mapOf("from" to from, "to" to to, "amount_sats" to sats)
            return try {
                val done =
                    spender.rebalance(
                        sourceMintUrl = from,
                        targetMintUrl = to,
                        sats = sats,
                        balanceAtSource = { spender.freshEntriesAt(from, ctx.cashuSnapshot().tokenEntries).sumOf { it.content.totalAmount() } },
                        melt = { melt ->
                            CashuSendCommands.lockedSpend(dataDir, ctx, spender, from) { entries ->
                                // The mint names the price: refuse one that isn't the invoice's, or whose fee is out of line.
                                spender.validateMeltQuote(from, checkNotNull(quote).invoice, melt.amount, melt.feeReserve)
                                ctx.cashuOps().meltToLightning(from, melt, entries.filter { it.content.mint == from })
                            }
                        },
                        onQuote = { quote = it },
                        onFundsMoved = { paid = true },
                        issue = { started ->
                            CashuSpendLock.withLock(dataDir) { ctx.cashuOps().completeMintFromLightning(to, started.quoteEvent, sats) }
                        },
                    )
                Output.emit(target + mapOf("moved_sats" to done.movedSats, "fee_reserve_sats" to done.feeSats, "quote_id" to quote?.mintQuote?.quote))
                0
            } catch (e: CancellationException) {
                throw e
            } catch (e: MeltUnconfirmedException) {
                PayOutcome.unconfirmed(
                    "${CashuMelt.describe(e)}; do not move it again, `amy cashu receive complete` finishes it if it was paid",
                    target + mapOf("quote_id" to quote?.mintQuote?.quote),
                )
            } catch (e: Exception) {
                if (paid) {
                    // Left the source: only the target's quote is still open, and a second move would pay again.
                    return Output.error(
                        "move_unfinished",
                        "$from paid, but $to has not issued the ecash yet; finish it with `amy cashu receive complete` (${CashuMelt.describe(e)})",
                        target + mapOf("quote_id" to quote?.mintQuote?.quote),
                    )
                }
                // Nobody will pay this quote any more.
                quote?.let { runCatchingCancellable { ctx.cashuOps().cancelMintQuote(it.quoteEvent) } }
                val code =
                    when {
                        e is MeltNotPaidException -> "payment_failed"
                        e is IllegalStateException -> "insufficient_funds"
                        else -> CashuMelt.codeOf(e)
                    }
                Output.error(code, CashuMelt.describe(e), target)
            }
        }
    }

    /** Quotes both ends without publishing or spending anything. */
    private suspend fun preview(
        ctx: Context,
        from: String,
        to: String,
        sats: Long,
    ): Int {
        val invoice =
            try {
                ctx.cashuOps().quoteOnlyInvoice(to, sats)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Output.error("mint_unreachable", "$to: ${CashuMelt.describe(e)}")
            }
        val quote = CashuMelt.quote(ctx, invoice, from)
        Output.emit(
            mapOf(
                "dry_run" to true,
                "from" to from,
                "to" to to,
                "amount_sats" to sats,
                "fee_reserve_sats" to quote.feeReserveSats,
                "input_fee_sats" to quote.inputFeeSats,
                "max_total_sats" to quote.maxTotalSats,
                "mint_balance_sats" to quote.balanceSats,
                "sufficient" to (quote.balanceSats >= quote.maxTotalSats),
            ),
        )
        return 0
    }
}
