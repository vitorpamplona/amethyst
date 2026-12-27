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
import com.vitorpamplona.amethyst.cli.commands.ActionSupport
import com.vitorpamplona.amethyst.cli.commands.InvoiceInfo
import com.vitorpamplona.amethyst.cli.commands.NoteSupport
import com.vitorpamplona.amethyst.cli.commands.PayOutcome
import com.vitorpamplona.amethyst.cli.commands.RawEventSupport
import com.vitorpamplona.amethyst.cli.commands.route
import com.vitorpamplona.amethyst.commons.cashu.CashuSpender
import com.vitorpamplona.amethyst.commons.cashu.ops.NutzapSendAbortedException
import com.vitorpamplona.amethyst.commons.cashu.ops.TokenEntry
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip61Nutzaps.info.NutzapInfoEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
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
        |  cashu send ln INVOICE [--mint URL]             melt proofs to pay a bolt11; --dry-run
        |        [--dry-run]                               prints the amount and the most it can cost
        |  cashu send token SATS [--mint URL] [--memo S]  export a cashuB… token of SATS
        |        [--dry-run]
        |  cashu send nutzap USER SATS                    send a P2PK-locked nutzap to USER
        |        [--zapped EVENT] [--message S]           (resolves their kind:10019; --zapped
        |        [--mint URL] [--dry-run]                  attributes the zap to an event)
        |
        |  `payment_unconfirmed` (exit 124) means the mint may still pay: never send again.
        |  `paid_undelivered` means a nutzap is spent but no relay took it: send that event again
        |  with `amy notes broadcast`, not another nutzap.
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
    internal fun walletMint(
        flag: String,
        mints: List<String>,
    ): String = mints.firstOrNull { it == flag } ?: mints.firstOrNull { it.trimEnd('/') == flag.trimEnd('/') } ?: flag

    private suspend fun ln(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val invoice = args.positional(0, "invoice").trim()
        val mint = args.flag("mint")
        val dryRun = args.bool("dry-run")
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(1)
        val given = InvoiceInfo.of(invoice) ?: return Output.error("bad_args", "not a readable bolt11 invoice")
        if (given.expiresAt <= TimeUtils.now()) return Output.error("expired", "this invoice expired; ask for a new one", mapOf("expires_at" to given.expiresAt))
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            if (dryRun) {
                val quote = CashuMelt.quote(ctx, invoice, mint)
                Output.emit(
                    mapOf(
                        "dry_run" to true,
                        "amount_sats" to quote.amountSats,
                        "fee_reserve_sats" to quote.feeReserveSats,
                        "input_fee_sats" to quote.inputFeeSats,
                        "max_total_sats" to quote.maxTotalSats,
                        "mint_url" to quote.mint,
                        "mint_balance_sats" to quote.balanceSats,
                        "sufficient" to (quote.balanceSats >= quote.maxTotalSats),
                        "description" to given.description,
                        "expires_at" to given.expiresAt,
                    ),
                )
                return 0
            }
            // An agent retries a failure: only a refusal says that is safe.
            return when (val outcome = CashuMelt.pay(ctx, dataDir, invoice, mint)) {
                is CashuMelt.Paid -> {
                    Output.emit(
                        mapOf(
                            "amount_sats" to outcome.done.paidAmount,
                            "fee_paid_sats" to outcome.done.fees,
                            "preimage" to outcome.done.preimage,
                            "mint_url" to outcome.mint,
                            "history_event_id" to outcome.done.historyEvent.id,
                        ),
                    )
                    0
                }

                is CashuMelt.Unrecorded -> {
                    Output.error("paid_unrecorded", outcome.detail, mapOf("amount_sats" to outcome.paidSats, "mint_url" to outcome.mint))
                }

                is CashuMelt.Unknown -> {
                    PayOutcome.unconfirmed(outcome.detail, mapOf("amount_sats" to given.sats))
                }

                is CashuMelt.Refused -> {
                    Output.error(outcome.code, outcome.detail)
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
        val mintFlag = args.flag("mint")
        val dryRun = args.bool("dry-run")
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(1)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val snap = ctx.cashuSnapshot()
            val mint = mintFlag?.let { walletMint(it, snap.mints) } ?: snap.mints.firstOrNull() ?: return Output.error("no_mint", "no mint configured; pass --mint URL")
            if (dryRun) return previewSwap(ctx, mint, sats, snap.balancesByMint[mint] ?: 0L)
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Output.error(CashuMelt.codeOf(e), describe(e))
            }
        }
    }

    /** What sending [sats] from [mint] would take. Spends nothing. */
    private suspend fun previewSwap(
        ctx: Context,
        mint: String,
        sats: Long,
        balance: Long,
        extra: Map<String, Any?> = emptyMap(),
    ): Int {
        val fee =
            try {
                ctx.cashuOps().activeKeysetInputFeeFor(mint, sats)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Output.error("mint_unreachable", describe(e))
            }
        Output.emit(
            mapOf(
                "dry_run" to true,
                "amount_sats" to sats,
                "input_fee_sats" to fee,
                "mint_url" to mint,
                "mint_balance_sats" to balance,
                "sufficient" to (balance >= sats + fee),
            ) + extra,
        )
        return 0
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
        val zappedRef = args.flag("zapped")?.let { EventRef.parse(it) }
        val mintFlag = args.flag("mint")
        val dryRun = args.bool("dry-run")
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(2)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val recipient = ctx.requireUserHex(userArg)
            val snap = ctx.cashuSnapshot()

            // Resolve the recipient's kind:10019 (cache then relay).
            val info = resolveNutzapInfo(ctx, recipient) ?: return Output.error("no_mint", "recipient has no kind:10019 nutzap info")
            if (info.p2pkPubkey() == null) return Output.error("nutzap_locked_to_wrong_key", "recipient kind:10019 has no P2PK pubkey")

            // The app's pick: the shared mint (exact URL) where we hold the most. A --mint the
            // user named is used as is or refused, never swapped for another mint.
            val preferred = mintFlag?.let { walletMint(it, snap.mints) }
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

            // Before anything is spent: a zap whose event can't be found would go out as a plain
            // profile nutzap, and the money with it.
            val zapped =
                zappedRef?.let { ref ->
                    val event = EventLocator.locate(NoteSupport.access(ctx), ref, refresh = false, timeoutMs = 8_000)?.event ?: return Output.error("not_found", "the --zapped event could not be found; nothing was sent")
                    ActionSupport.hinted(ctx, event)
                }
            if (dryRun) return previewSwap(ctx, mint, sats, funding.bestSingleMintSats, mapOf("recipient_pubkey" to recipient, "zapped_event_id" to zapped?.event?.id, "recipient_relays" to info.relays().map { it.url }))

            val spender = CashuSpender(ctx.cashuOps())
            return try {
                var balance = 0L
                val sent =
                    lockedSpend(dataDir, ctx, spender, mint) { entries ->
                        // NUT-07 heal first, as the app's sendNutzap does.
                        val available = spender.freshEntriesAt(mint, entries)
                        balance = available.sumOf { it.content.totalAmount() }
                        if (balance < sats) null else ctx.cashuOps().sendNutzap(mint, sats, recipient, recipientP2pk, zapped, message, available, recipientRelays = funding.target.recipientRelays)
                    } ?: return Output.error("insufficient_funds", "mint $mint has only $balance sat")
                val fields =
                    mapOf(
                        "nutzap_event_id" to sent.nutzapEvent.id,
                        "recipient_pubkey" to recipient,
                        "mint_url" to mint,
                        "amount_sats" to sent.amount,
                        "history_event_id" to sent.historyEvent.id,
                    )
                undelivered(ctx, fields)?.let { return it }
                Output.emit(
                    fields +
                        RawEventSupport.ackFields(
                            ctx.cashu.nutzap
                                ?.ack
                                .orEmpty(),
                        ),
                )
                0
            } catch (e: CancellationException) {
                throw e
            } catch (e: NutzapSendAbortedException) {
                val salvage =
                    mapOf(
                        "amount_sats" to sats,
                        "returned_sats" to e.notice.returnedSats,
                        "unrecoverable_sats" to e.notice.unrecoverableSats,
                        "recoverable_from_seed_sats" to e.notice.recoverableFromSeedSats,
                    )
                if (e.notice.sent) undelivered(ctx, salvage + mapOf("recipient_pubkey" to recipient, "mint_url" to mint))?.let { return it }
                Output.error(if (e.notice.sent) "paid_unrecorded" else "payment_failed", describe(e), salvage)
            } catch (e: Exception) {
                Output.error(CashuMelt.codeOf(e), describe(e))
            }
        }
    }

    /**
     * The error for a nutzap no relay took, null when one did. Its sats are locked to the recipient
     * by now, so a second `nutzap` would spend as much again: what is missing is only the event,
     * which is in the local store to be sent as it is.
     */
    private fun undelivered(
        ctx: Context,
        fields: Map<String, Any?>,
    ): Int? {
        val sent = ctx.cashu.nutzap?.takeIf { it.undelivered } ?: return null
        return Output.error(
            "paid_undelivered",
            "the sats are spent and locked to the recipient, but no relay took the nutzap; send the same event again with `amy notes broadcast ${sent.event.id}`, not another nutzap",
            fields + mapOf("nutzap_event_id" to sent.event.id) + RawEventSupport.ackFields(sent.ack),
        )
    }

    /**
     * Runs [block] under the account's cross-process spend lock ([CashuSpendLock]) and
     * [spender]'s per-mint lock, on the wallet's proofs as they stand once both are held: a
     * spend another amy process just finished is in the store by then, so its proofs are not
     * picked again.
     */
    internal suspend fun <T> lockedSpend(
        dataDir: DataDir,
        ctx: Context,
        spender: CashuSpender,
        mint: String,
        block: suspend (List<TokenEntry>) -> T,
    ): T =
        lockedSpend(
            lockFile = CashuSpendLock.fileFor(dataDir),
            mintLock = { inner -> spender.withSpendLock(mint) { inner() } },
            readEntries = {
                CashuSpendLock.requireReadable(dataDir)
                ctx.cashuSnapshot().tokenEntries
            },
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

    /**
     * Recipient's kind:10019, asked of the relays first: a stored one may name a key they rotated
     * since, and sats locked to that are lost to both. Their deletion of it is asked for too: a
     * relay that dropped a withdrawn one answers with nothing, which alone would leave the stored
     * copy standing.
     */
    private suspend fun resolveNutzapInfo(
        ctx: Context,
        pubkey: String,
    ): NutzapInfoEvent? {
        val filter = Filter(authors = listOf(pubkey), kinds = listOf(NutzapInfoEvent.KIND), limit = 1)
        val theirs = ctx.relaysOf(pubkey)?.dialableWriteRelays().orEmpty()
        val withdrawn = Filter(authors = listOf(pubkey), kinds = listOf(DeletionRequestEvent.KIND), tags = mapOf("a" to listOf(Address.assemble(NutzapInfoEvent.KIND, pubkey))))
        ctx.drain((ctx.bootstrapRelays() + theirs).associateWith { listOf(filter, withdrawn) })
        return ctx.store.query<Event>(filter).firstOrNull() as? NutzapInfoEvent
    }

    private fun describe(e: Throwable): String = e.message ?: e::class.simpleName ?: "error"
}
