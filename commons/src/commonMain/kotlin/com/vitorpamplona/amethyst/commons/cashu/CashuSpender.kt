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
package com.vitorpamplona.amethyst.commons.cashu

import com.vitorpamplona.amethyst.commons.cashu.ops.CashuWalletOps
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltCompleted
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltNotPaidException
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltRecordAbortedException
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltUnconfirmedException
import com.vitorpamplona.amethyst.commons.cashu.ops.MintQuoteStarted
import com.vitorpamplona.amethyst.commons.cashu.ops.TokenEntry
import com.vitorpamplona.amethyst.commons.model.nip60Cashu.NutzapFunding
import com.vitorpamplona.amethyst.commons.model.nip60Cashu.NutzapTarget
import com.vitorpamplona.amethyst.commons.model.nip60Cashu.RebalanceCompleted
import com.vitorpamplona.amethyst.commons.notices.CashuMeltNotice
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MeltQuoteBolt11ResponseDto
import com.vitorpamplona.quartz.nip61Nutzaps.info.NutzapInfoEvent
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.compareToValue
import com.vitorpamplona.quartz.utils.concurrent.ConcurrentMap
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import com.vitorpamplona.quartz.utils.toLongValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The spending policy of a NIP-60 wallet, with no cache behind it: the app's
 * `CashuWalletState` and `amy cashu send` both spend through it, so they lock, choose a mint and
 * refuse a bad melt quote the same way. The callers own the proofs; this only decides.
 */
class CashuSpender(
    private val ops: CashuWalletOps,
) {
    /**
     * One [Mutex] per mint URL. Proof selection is not transactional at the mint: two spends
     * that snapshot the same entries pick overlapping proofs and one fails "proofs already
     * spent", so every spend at a mint runs under its lock. One per mint keeps unrelated mints
     * paying in parallel. Not reentrant: a locked entry point must never call another.
     */
    private val spendMutexes = ConcurrentMap<String, Mutex>()

    /** Runs [block] under [mintUrl]'s spend lock. */
    suspend fun <T> withSpendLock(
        mintUrl: String,
        block: suspend () -> T,
    ): T = spendMutexes.getOrPut(mintUrl) { Mutex() }.withLock { block() }

    /**
     * Asks [mintUrl] for a melt quote of [invoice] and refuses it unless it matches the invoice
     * and its fee fits the slack ([validateMeltQuote]). Nothing is spent when it throws
     * [MeltNotPaidException].
     */
    suspend fun checkedMeltQuote(
        mintUrl: String,
        invoice: String,
        describeError: (Exception) -> String,
    ) = try {
        ops.requestMeltQuote(mintUrl, invoice)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw MeltNotPaidException(CashuMeltNotice.NoQuote(describeError(e)), e)
    }.also { validateMeltQuote(mintUrl, invoice, it.amount, it.feeReserve) }

    /**
     * A melt's trust boundary: it may pay without the user seeing the numbers, so the quote
     * must match the invoice and its fee must fit the plan's slack ([MeltPlanner.quoteRefusal]).
     * A mint that inflates either could otherwise pull the whole per-mint balance into a melt.
     * Throws [MeltNotPaidException] before anything is spent.
     */
    suspend fun validateMeltQuote(
        mintUrl: String,
        invoice: String,
        quoteAmountSats: Long,
        quoteFeeReserveSats: Long,
    ) {
        val (floorSats, ceilSats) = invoiceSatsBounds(invoice)

        // The mint's NUT-02 input fee on the swapped-down inputs; 0 when the lookup fails.
        val inputFeeSats =
            runCatchingCancellable { ops.activeKeysetInputFeeFor(mintUrl, quoteAmountSats + quoteFeeReserveSats) }
                .onFailure { Log.w("CashuSpender") { "input-fee lookup failed for $mintUrl; skipping that half of the quote check" } }
                .getOrDefault(0L)

        MeltPlanner.quoteRefusal(floorSats, ceilSats, quoteAmountSats, quoteFeeReserveSats, inputFeeSats)?.let { refusal ->
            throw MeltNotPaidException(refusal)
        }
    }

    /**
     * Heals [mintUrl]'s stale proofs (NUT-07 + NIP-09) and returns the [entries] left to spend
     * from there, so a ghost proof can't trip "proofs already spent". The app runs its own
     * scrub, which also updates its indexes; amy, which keeps none, uses this one.
     */
    suspend fun freshEntriesAt(
        mintUrl: String,
        entries: List<TokenEntry>,
    ): List<TokenEntry> {
        val atMint = entries.filter { it.content.mint == mintUrl }
        val stale = ops.scrubStaleProofs(mintUrl, atMint).mapTo(HashSet()) { it.id }
        return atMint.filter { it.event.id !in stale }
    }

    /**
     * Moves [sats] from [sourceMintUrl] to [targetMintUrl]: a mint quote at the target, its
     * invoice paid with a melt at the source, the proofs issued at the target. No new sats enter
     * the wallet.
     *
     * [balanceAtSource] heals and sums what the source holds; [melt] spends it under its lock.
     * [onQuote] hands over the target's quote, which a move cut short after the melt is finished
     * from. [onFundsMoved] fires once the melt paid, or may have: from there on a retry would pay
     * a second time, and the kind:7374 is what finishes the move instead.
     */
    suspend fun rebalance(
        sourceMintUrl: String,
        targetMintUrl: String,
        sats: Long,
        balanceAtSource: suspend () -> Long,
        melt: suspend (MeltQuoteBolt11ResponseDto) -> MeltCompleted,
        onProgress: ((Float) -> Unit)? = null,
        onQuote: (MintQuoteStarted) -> Unit = {},
        onFundsMoved: () -> Unit = {},
        /** Issues the ecash at the target. amy holds its cross-process lock around it. */
        issue: suspend (MintQuoteStarted) -> Unit = { val _ = ops.completeMintFromLightning(targetMintUrl, it.quoteEvent, sats) },
    ): RebalanceCompleted {
        require(sats > 0) { "Amount must be positive" }
        require(sourceMintUrl != targetMintUrl) { "Source and target mints must differ" }

        // 1. Mint quote at the destination — publishes a resumable kind:7374.
        onProgress?.invoke(0.1f)
        val mintFlow = ops.startMintFromLightning(targetMintUrl, sats)
        onQuote(mintFlow)

        // 2. Quote the melt at the source and make sure it covers amount + fee
        //    BEFORE spending. Abandon the unpaid mint quote otherwise so it
        //    doesn't linger in the pending banner.
        onProgress?.invoke(0.25f)
        val meltQuote = ops.requestMeltQuote(sourceMintUrl, mintFlow.invoice)
        val sourceBalance = balanceAtSource()
        val required = meltQuote.amount + meltQuote.feeReserve
        if (sourceBalance < required) {
            val _ = runCatchingCancellable { ops.cancelMintQuote(mintFlow.quoteEvent) }
            throw IllegalStateException("$sourceMintUrl has $sourceBalance sat — needs $required to move $sats")
        }

        // 3. Pay the destination invoice by melting at the source.
        onProgress?.invoke(0.5f)
        try {
            val _ = melt(meltQuote)
        } catch (e: MeltRecordAbortedException) {
            // The destination invoice IS paid; only the source's records failed (the
            // exception already salvaged what it could). Carry on and issue at the target.
            Log.w("CashuSpender", "Rebalance melt paid $targetMintUrl but its records at $sourceMintUrl failed", e)
        } catch (e: MeltUnconfirmedException) {
            // May still pay. Never melt again on a retry: the kind:7374 lets the pending-quote
            // banner finish the mint if it lands.
            onFundsMoved()
            throw e
        }
        // Funds have now LEFT the source. Signal the caller immediately so a
        // failure in the steps below (slow confirmation, completeMint error)
        // never causes a retry to melt a second time — the destination quote is
        // paid and resumable via the pending-quote banner instead.
        onFundsMoved()

        // 4. The melt paid the invoice; confirm + issue proofs at the target.
        //    The melt settled synchronously, but a healthy mint can still lag a
        //    while before flipping the quote to PAID, so give it a generous
        //    ~60s steady budget rather than a tight escalating one — a merely
        //    slow mint shouldn't strand funds that have already left the source.
        onProgress?.invoke(0.75f)
        var paid = false
        var attempt = 0
        while (!paid && attempt < SETTLE_ATTEMPTS) {
            paid = ops.checkMintQuote(targetMintUrl, mintFlow.mintQuote.quote).isSettled()
            if (!paid) {
                delay(SETTLE_DELAY_MS)
                attempt++
            }
        }
        if (!paid) {
            // Funds already left the source; the destination invoice is paid or
            // will be. Leave the kind:7374 so the pending banner can finish it.
            throw IllegalStateException("Paid $targetMintUrl but it hasn't confirmed yet — finish from the pending quote banner")
        }
        issue(mintFlow)
        onProgress?.invoke(1.0f)

        return RebalanceCompleted(
            sourceMintUrl = sourceMintUrl,
            targetMintUrl = targetMintUrl,
            movedSats = sats,
            feeSats = meltQuote.feeReserve,
        )
    }

    /** Why a mint the user named cannot fund a nutzap ([nutzapMintRefusal]). */
    enum class NutzapMintRefusal {
        /** Not a mint of our wallet. */
        NotOurs,

        /** The recipient's kind:10019 does not list it (exact URL, as NIP-61 compares). */
        NotAccepted,
    }

    companion object {
        /** How long [rebalance] waits for the target mint to see its invoice paid. */
        private const val SETTLE_ATTEMPTS = 30
        private const val SETTLE_DELAY_MS = 2_000L

        /**
         * Why [mintUrl], which the user named, cannot fund a nutzap to the owner of [info]: null
         * when it can. [nutzapFunding] alone falls back to the best shared mint; a front end
         * that let the user pick one refuses instead.
         */
        fun nutzapMintRefusal(
            mintUrl: String,
            ourMints: Set<String>,
            info: NutzapInfoEvent,
        ): NutzapMintRefusal? =
            when {
                mintUrl !in ourMints -> NutzapMintRefusal.NotOurs
                info.mints().none { it.mintUrl == mintUrl } -> NutzapMintRefusal.NotAccepted
                else -> null
            }

        /** An invoice's amount in whole sats, rounded down and up (a msat invoice sits between). */
        fun invoiceSatsBounds(invoice: String): Pair<Long, Long> {
            val invoiceSats = LnInvoiceUtil.getAmountInSats(invoice)
            val floorSats = invoiceSats.toLongValue()
            val ceilSats = if (invoiceSats.compareToValue(BigDecimal(floorSats)) == 0) floorSats else floorSats + 1
            return floorSats to ceilSats
        }

        /** Sats held per mint. */
        fun balances(entries: List<TokenEntry>): Map<String, Long> =
            entries
                .groupBy { it.content.mint }
                .mapValues { (_, atMint) -> atMint.sumOf { it.content.totalAmount() } }

        /**
         * The mint that melts an invoice of [amountSats] with fee slack, from the balances
         * alone ([MeltPlanner.plan]); null when no single mint can.
         */
        fun meltMintFor(
            amountSats: Long,
            entries: List<TokenEntry>,
        ): String? = MeltPlanner.plan(listOf(amountSats), balances(entries))?.keys?.firstOrNull()

        /**
         * Where a nutzap to the owner of [info] is funded from: of the mints we hold
         * ([ourMints]) that they accept, the one where we hold the most, compared by exact URL
         * as NIP-61 lists them. [preferredMint] wins when it is such a mint (a screen that just
         * funded it); a caller whose user named the mint checks [nutzapMintRefusal] first, so it
         * is never swapped for another. [NutzapFunding.bestSingleMintSats] is the balance at the
         * mint chosen. Null when they publish no P2PK key or share no mint with us.
         *
         * The most-balance pick matters: the first shared mint can be empty and fail with "No
         * proofs available" while another shared mint holds the funds.
         */
        fun nutzapFunding(
            ourMints: Set<String>,
            entries: List<TokenEntry>,
            info: NutzapInfoEvent,
            preferredMint: String? = null,
        ): NutzapFunding? {
            if (ourMints.isEmpty()) return null
            val p2pk = info.p2pkPubkey() ?: return null
            val sharedMints =
                info
                    .mints()
                    .map { it.mintUrl }
                    .filter { it in ourMints }
                    .distinct()
            if (sharedMints.isEmpty()) return null

            // One pass over the entries, not one per shared mint: the app runs this on every
            // rendered zap chip, over the wallet's whole proof set.
            val satsPerMint = HashMap<String, Long>(sharedMints.size)
            var totalWalletSats = 0L
            entries.forEach { entry ->
                val amount = entry.content.totalAmount()
                totalWalletSats += amount
                val mint = entry.content.mint
                if (mint in ourMints) satsPerMint[mint] = (satsPerMint[mint] ?: 0L) + amount
            }

            var bestMint = sharedMints.first()
            var bestMintSats = 0L
            for (mint in sharedMints) {
                val balance = satsPerMint[mint] ?: 0L
                if (balance > bestMintSats) {
                    bestMintSats = balance
                    bestMint = mint
                }
            }
            val chosen = preferredMint?.takeIf { it in sharedMints } ?: bestMint

            return NutzapFunding(
                target = NutzapTarget(mintUrl = chosen, recipientP2pkPubkeyHex = p2pk, recipientRelays = info.relays()),
                bestSingleMintSats = satsPerMint[chosen] ?: 0L,
                totalWalletSats = totalWalletSats,
            )
        }
    }
}
