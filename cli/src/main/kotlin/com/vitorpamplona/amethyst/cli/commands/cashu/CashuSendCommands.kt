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
import com.vitorpamplona.amethyst.cli.commands.route
import com.vitorpamplona.amethyst.commons.cashu.CashuSpender
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltNotPaidException
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltRecordAbortedException
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltUnconfirmedException
import com.vitorpamplona.amethyst.commons.cashu.ops.TokenEntry
import com.vitorpamplona.amethyst.commons.cashu.ops.describeMintError
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip61Nutzaps.info.NutzapInfoEvent
import java.io.File

/**
 * `amy cashu send <ln|token|nutzap>` — outbound flows on the shared
 * commons CashuWalletOps. All spends scrub the source mint first (NUT-07 +
 * NIP-09), exactly like the Android wallet, so a stale proof can't trip
 * "proofs already spent".
 */
object CashuSendCommands {
    val USAGE: String =
        """
        |Cashu outbound flows (NIP-60 / NIP-61; spends scrub the source mint first):
        |  cashu send ln INVOICE [--mint URL]             melt proofs to pay a bolt11
        |  cashu send token SATS [--mint URL] [--memo S]  export a cashuB… token of SATS
        |  cashu send nutzap USER SATS                    send a P2PK-locked nutzap to USER
        |        [--zapped EVENT_ID] [--message S]         (resolves their kind:10019; --zapped
        |        [--mint URL]                              attributes the zap to an event)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            name = "cashu send",
            tail = tail,
            usage = "cashu send <ln|token|nutzap>",
            help = USAGE,
            routes =
                mapOf(
                    "ln" to { rest -> ln(dataDir, rest) },
                    "token" to { rest -> token(dataDir, rest) },
                    "nutzap" to { rest -> nutzap(dataDir, rest) },
                ),
        )

    /**
     * The wallet's own URL for the `--mint` the user typed: exact first, then ignoring a trailing
     * slash, so what is spent from and compared is always the URL the proofs carry.
     */
    private fun walletMint(
        flag: String,
        mints: List<String>,
    ): String = mints.firstOrNull { it == flag } ?: mints.firstOrNull { it.trimEnd('/') == flag.trimEnd('/') } ?: flag

    private suspend fun ln(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val invoice = args.positional(0, "invoice").trim()
        args.rejectUnknown("mint")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val snap = ctx.cashuSnapshot()
            // The app's pick: the mint that covers the invoice with fee slack, unless --mint names one.
            val invoiceSats = runCatching { CashuSpender.invoiceSatsBounds(invoice).first }.getOrNull() ?: return Output.error("bad_args", "not a readable bolt11 invoice")
            val mint =
                args.flag("mint")?.let { walletMint(it, snap.mints) }
                    ?: CashuSpender.meltMintFor(invoiceSats, snap.tokenEntries)
                    ?: return Output.error("insufficient_funds", if (snap.mints.isEmpty()) "no mint configured; pass --mint URL" else "no mint holds $invoiceSats sat plus fees")
            val spender = CashuSpender(ctx.cashuOps())
            return try {
                val done =
                    lockedSpend(dataDir, ctx, spender, mint) { entries ->
                        // Scrub stale proofs at this mint, then quote; the quote must match the
                        // invoice and fit the fee slack before anything is spent (as the app's melt).
                        val available = spender.freshEntriesAt(mint, entries)
                        if (available.isEmpty()) return@lockedSpend null
                        val quote = spender.checkedMeltQuote(mint, invoice, ::describeMintError)
                        ctx.cashuOps().meltToLightning(mint, quote, available)
                    } ?: return Output.error("insufficient_funds", "no proofs available at $mint")
                Output.emit(
                    mapOf(
                        "amount_sats" to done.paidAmount,
                        "fee_paid_sats" to done.fees,
                        "preimage" to done.preimage,
                        "history_event_id" to done.historyEvent.id,
                    ),
                )
                0
            } catch (e: Exception) {
                // An agent retries a failure: only `payment_failed` says that is safe.
                when (e) {
                    is MeltRecordAbortedException -> Output.error("paid_unrecorded", describe(e))
                    is MeltUnconfirmedException -> Output.error("payment_unconfirmed", describe(e))
                    is MeltNotPaidException -> Output.error("payment_failed", describe(e))
                    else -> Output.error("mint_unreachable", describe(e))
                }
            }
        }
    }

    private suspend fun token(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val sats = args.positional(0, "sats").toLongOrNull() ?: return Output.error("bad_args", "sats must be a positive integer")
        if (sats <= 0) return Output.error("bad_args", "sats must be positive")
        val memo = args.flag("memo")
        args.rejectUnknown("mint")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val snap = ctx.cashuSnapshot()
            val mint = args.flag("mint")?.let { walletMint(it, snap.mints) } ?: snap.mints.firstOrNull() ?: return Output.error("no_mint", "no mint configured; pass --mint URL")
            val spender = CashuSpender(ctx.cashuOps())
            return try {
                var balance = 0L
                val done =
                    lockedSpend(dataDir, ctx, spender, mint) { entries ->
                        val available = spender.freshEntriesAt(mint, entries)
                        balance = available.sumOf { it.content.totalAmount() }
                        if (balance < sats) null else ctx.cashuOps().sendAsToken(mint, sats, available, memo)
                    } ?: return Output.error("insufficient_funds", "mint $mint has only $balance sat")
                Output.emit(
                    mapOf(
                        "token" to done.cashuToken,
                        "amount_sats" to done.amount,
                        "mint_url" to mint,
                        "history_event_id" to done.historyEvent.id,
                    ),
                )
                0
            } catch (e: Exception) {
                Output.error("mint_unreachable", describe(e))
            }
        }
    }

    private suspend fun nutzap(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val userArg = args.positional(0, "user")
        val sats = args.positional(1, "sats").toLongOrNull() ?: return Output.error("bad_args", "sats must be a positive integer")
        if (sats <= 0) return Output.error("bad_args", "sats must be positive")
        val message = args.flag("message") ?: ""
        val zappedId = args.flag("zapped")
        args.rejectUnknown("mint")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val recipient = ctx.requireUserHex(userArg)
            val snap = ctx.cashuSnapshot()

            // Resolve the recipient's kind:10019 (cache then relay).
            val info = resolveNutzapInfo(ctx, recipient) ?: return Output.error("no_mint", "recipient has no kind:10019 nutzap info")
            if (info.p2pkPubkey() == null) return Output.error("nutzap_locked_to_wrong_key", "recipient kind:10019 has no P2PK pubkey")

            // The app's pick: the shared mint (exact URL) where we hold the most. A --mint the
            // user named is used as is or refused, never swapped for another mint.
            val preferred = args.flag("mint")?.let { walletMint(it, snap.mints) }
            when (preferred?.let { CashuSpender.nutzapMintRefusal(it, snap.mints.toSet(), info) }) {
                null -> {}

                CashuSpender.NutzapMintRefusal.NotOurs -> {
                    return Output.error("no_mint", "--mint $preferred is not a mint of this wallet")
                }

                CashuSpender.NutzapMintRefusal.NotAccepted -> {
                    return Output.error("no_mint", "recipient does not accept nutzaps at $preferred; recipient mints=${info.mints().map { it.mintUrl }}")
                }
            }
            val funding =
                CashuSpender.nutzapFunding(snap.mints.toSet(), snap.tokenEntries, info, preferred)
                    ?: return Output.error("no_mint", "no shared mint; recipient mints=${info.mints().map { it.mintUrl }}")
            val mint = funding.target.mintUrl
            val recipientP2pk = funding.target.recipientP2pkPubkeyHex
            if (funding.bestSingleMintSats < sats) {
                return Output.error("insufficient_funds", if (preferred != null) "mint $mint has only ${funding.bestSingleMintSats} sat" else "no shared mint holds $sats sat (best: ${funding.bestSingleMintSats} at $mint)")
            }

            val zapped =
                zappedId?.let { id ->
                    val ev = ctx.store.query<Event>(Filter(ids = listOf(id), limit = 1)).firstOrNull()
                    ev?.let { EventHintBundle(it) }
                }

            val spender = CashuSpender(ctx.cashuOps())
            return try {
                var balance = 0L
                val sent =
                    lockedSpend(dataDir, ctx, spender, mint) { entries ->
                        // NUT-07 heal first, as the app's sendNutzap does.
                        val available = spender.freshEntriesAt(mint, entries)
                        balance = available.sumOf { it.content.totalAmount() }
                        if (balance < sats) null else ctx.cashuOps().sendNutzap(mint, sats, recipient, recipientP2pk, zapped, message, available)
                    } ?: return Output.error("insufficient_funds", "mint $mint has only $balance sat")
                Output.emit(
                    mapOf(
                        "nutzap_event_id" to sent.nutzapEvent.id,
                        "recipient_pubkey" to recipient,
                        "mint_url" to mint,
                        "amount_sats" to sent.amount,
                        "history_event_id" to sent.historyEvent.id,
                    ),
                )
                0
            } catch (e: Exception) {
                Output.error("mint_unreachable", describe(e))
            }
        }
    }

    /**
     * Runs [block] under the account's cross-process spend lock ([CashuSpendLock]) and
     * [spender]'s per-mint lock, on the wallet's proofs as they stand once both are held: a
     * spend another amy process just finished is in the store by then, so its proofs are not
     * picked again.
     */
    private suspend fun <T> lockedSpend(
        dataDir: DataDir,
        ctx: Context,
        spender: CashuSpender,
        mint: String,
        block: suspend (List<TokenEntry>) -> T,
    ): T =
        lockedSpend(
            lockFile = CashuSpendLock.fileFor(dataDir),
            mintLock = { inner -> spender.withSpendLock(mint) { inner() } },
            readEntries = { ctx.cashuSnapshot().tokenEntries },
            block = block,
        )

    /**
     * [lockedSpend]'s order, apart from the wallet it reads: the cross-process lock on [lockFile],
     * then [mintLock], and only then [readEntries], so [block] never spends from a snapshot taken
     * before another spend let go.
     */
    internal suspend fun <E, T> lockedSpend(
        lockFile: File,
        mintLock: suspend (suspend () -> T) -> T,
        readEntries: suspend () -> List<E>,
        block: suspend (List<E>) -> T,
    ): T =
        CashuSpendLock.withLock(lockFile) {
            mintLock { block(readEntries()) }
        }

    /** Recipient kind:10019 from the local store, falling back to a relay drain. */
    private suspend fun resolveNutzapInfo(
        ctx: Context,
        pubkey: String,
    ): NutzapInfoEvent? {
        val filter = Filter(authors = listOf(pubkey), kinds = listOf(NutzapInfoEvent.KIND), limit = 1)
        (ctx.store.query<Event>(filter).firstOrNull() as? NutzapInfoEvent)?.let { return it }
        ctx.drain(ctx.bootstrapRelays().associateWith { listOf(filter) })
        return ctx.store.query<Event>(filter).firstOrNull() as? NutzapInfoEvent
    }

    private fun describe(e: Throwable): String = e.message ?: e::class.simpleName ?: "error"
}
