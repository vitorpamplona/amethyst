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
import com.vitorpamplona.amethyst.cli.commands.InvoiceInfo
import com.vitorpamplona.amethyst.cli.commands.route
import com.vitorpamplona.amethyst.cli.stores.CashuUnsavedClaims
import com.vitorpamplona.amethyst.commons.cashu.CashuWalletReader
import com.vitorpamplona.amethyst.commons.cashu.ops.isMintQuoteGone
import com.vitorpamplona.amethyst.commons.cashu.ops.requireP2pkRedeemable
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip60Cashu.p2pk.P2PKUnredeemableException
import com.vitorpamplona.quartz.nip60Cashu.p2pk.anyP2pkLocked
import com.vitorpamplona.quartz.nip60Cashu.quote.CashuMintQuoteEvent
import com.vitorpamplona.quartz.nip60Cashu.token.CashuToken
import com.vitorpamplona.quartz.nip60Cashu.token.CashuTokenB64Parser
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * `amy cashu receive <ln|quotes|complete|cancel|resume|token|nutzap-sweep>` — inbound flows,
 * all on the shared commons CashuWalletOps the Android wallet runs.
 */
object CashuReceiveCommands {
    val USAGE: String =
        """
        |Cashu inbound flows (NIP-60 / NIP-61):
        |  cashu receive ln SATS [--mint URL]         request a mint quote; prints the bolt11 +
        |                                              kind:7374 quote
        |  cashu receive quotes                       invoices not completed yet, asked of their mint
        |  cashu receive complete QUOTE_ID            once the invoice is settled, mint proofs
        |        [--wait SECS]                         (kind:7375 + kind:7376); --wait polls until
        |                                              it is, exit 124 when it wasn't
        |  cashu receive cancel QUOTE_ID              abandon an invoice nobody paid
        |  cashu receive resume QUOTE_ID              deprecated alias of `complete`
        |  cashu receive token TOKEN                  redeem a cashuB… token into the wallet
        |  cashu receive nutzap-sweep [--mint URL]    redeem inbound NIP-61 nutzaps locked to
        |                                              your wallet key, one swap per mint
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            name = "cashu receive",
            tail = tail,
            usage = "cashu receive <ln|quotes|complete|cancel|resume|token|nutzap-sweep>",
            help = USAGE,
            routes =
                mapOf(
                    "ln" to { rest -> ln(dataDir, rest) },
                    "complete" to { rest -> complete(dataDir, rest) },
                    "quotes" to { rest -> quotes(dataDir, rest) },
                    "cancel" to { rest -> cancel(dataDir, rest) },
                    // Kept as a deprecated alias of `complete`.
                    "resume" to { rest ->
                        System.err.println("[amy] `cashu receive resume` is deprecated — use `cashu receive complete`.")
                        complete(dataDir, rest)
                    },
                    "token" to { rest -> token(dataDir, rest) },
                    "nutzap-sweep" to { rest -> nutzapSweep(dataDir, rest) },
                ),
        )

    /** Resolve the mint to use: --mint, else the wallet's first configured mint. */
    private fun pickMint(
        flag: String?,
        mints: List<String>,
    ): String? = flag?.trimEnd('/') ?: mints.firstOrNull()

    private suspend fun ln(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val sats = args.positional(0, "sats").toLongOrNull() ?: return Output.error("bad_args", "sats must be a positive integer")
        if (sats <= 0) return Output.error("bad_args", "sats must be positive")
        val mintFlag = args.flag("mint")
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(1)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val mint = pickMint(mintFlag, ctx.cashuSnapshot().mints) ?: return Output.error("no_mint", "no mint configured; pass --mint URL")
            return try {
                val started = ctx.cashuOps().startMintFromLightning(mint, sats)
                Output.emit(
                    mapOf(
                        "quote_id" to started.mintQuote.quote,
                        "invoice" to started.invoice,
                        "mint_url" to mint,
                        "amount_sats" to sats,
                        "kind_7374_event_id" to started.quoteEvent.id,
                    ),
                )
                0
            } catch (e: Exception) {
                Output.error("mint_unreachable", describe(e))
            }
        }
    }

    private suspend fun complete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val quoteId = args.positional(0, "quote-id")
        val waitSecs = args.flag("wait")?.let { requireNotNull(it.toLongOrNull()?.takeIf { secs -> secs > 0 }) { "--wait is a positive number of seconds" } }
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val snap = ctx.cashuSnapshot()
            val quoteEvent = pendingQuote(ctx, snap, quoteId) ?: return Output.error("mint_quote_gone", "no pending kind:7374 quote with id $quoteId")
            val mint = quoteEvent.mint() ?: snap.mints.firstOrNull() ?: return Output.error("no_mint", "quote has no mint")
            val until = waitSecs?.let { TimeSource.Monotonic.markNow() + it.seconds }
            return try {
                // Poll the mint: a quote that isn't settled yet can't be minted.
                var status = ctx.cashuOps().checkMintQuote(mint, quoteId)
                while (!status.isSettled() && until != null && !until.hasPassedNow()) {
                    delay(POLL_MS)
                    status = ctx.cashuOps().checkMintQuote(mint, quoteId)
                }
                if (!status.isSettled()) {
                    val pending = mapOf("status" to "pending", "quote_id" to quoteId, "mint_url" to mint, "invoice" to status.request, "amount_sats" to InvoiceInfo.of(status.request)?.sats)
                    if (until != null) return Output.error("timeout", "the invoice was not paid within ${waitSecs}s; it still can be", pending)
                    Output.emit(pending)
                    return 0
                }
                // The kind:7374 stores only the quote id; recover the mint amount
                // from the quote's bolt11 invoice (what the mint settled).
                val amount = LnInvoiceUtil.getAmountInSats(status.request).toLong()
                val done =
                    CashuSpendLock.withLock(dataDir) {
                        ctx.cashu.unsaved.track(quoteEvent.id, CashuUnsavedClaims.Claim(mint, amount, "mint_quote")) {
                            ctx.cashuOps().completeMintFromLightning(mint, quoteEvent, amount)
                        }
                    }
                Output.emit(
                    mapOf(
                        "status" to "paid",
                        "amount_sats" to done.mintedAmount,
                        "token_event_id" to done.tokenEvent.id,
                        "history_event_id" to done.historyEvent.id,
                    ),
                )
                0
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!e.isMintQuoteGone()) return Output.error("mint_unreachable", describe(e))
                // It expired, or was issued before and its deletion didn't land: drop it, as the app does.
                ctx.cashuOps().cancelMintQuote(quoteEvent)
                Output.error("mint_quote_gone", "$mint no longer knows this quote; it was dropped", mapOf("quote_id" to quoteId))
            }
        }
    }

    /** The pending kind:7374 of [quoteId], or named by its own event id. */
    private suspend fun pendingQuote(
        ctx: Context,
        snap: CashuWalletReader.WalletSnapshot,
        quoteId: String,
    ): CashuMintQuoteEvent? = snap.pendingQuotes.firstOrNull { it.id == quoteId || runCatchingCancellable { it.quoteId(ctx.signer) }.getOrNull() == quoteId }

    private suspend fun quotes(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val sync = args.bool("sync")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            if (sync) ctx.cashu.sync()
            val snap = ctx.cashuSnapshot()
            val ops = ctx.cashuOps()
            val quotes =
                snap.pendingQuotes.map { event ->
                    val id = runCatchingCancellable { event.quoteId(ctx.signer) }.getOrNull()
                    val mint = event.mint()
                    val base = mapOf("quote_id" to id, "mint_url" to mint, "event_id" to event.id, "created_at" to event.createdAt)
                    base +
                        if (id == null || mint == null) {
                            mapOf("status" to "unreadable")
                        } else {
                            runCatchingCancellable { ops.checkMintQuote(mint, id) }.fold(
                                { status ->
                                    val invoice = InvoiceInfo.of(status.request)
                                    mapOf(
                                        "status" to if (status.isSettled()) "paid" else "pending",
                                        "amount_sats" to invoice?.sats,
                                        "invoice" to status.request,
                                        "expires_at" to invoice?.expiresAt,
                                    )
                                },
                                { e -> mapOf("status" to if (e.isMintQuoteGone()) "gone" else "unknown", "reason" to describe(e)) },
                            )
                        }
                }
            Output.emit(mapOf("count" to quotes.size, "quotes" to quotes))
            return 0
        }
    }

    private suspend fun cancel(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val quoteId = args.positional(0, "quote-id")
        val force = args.bool("force")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val event = pendingQuote(ctx, ctx.cashuSnapshot(), quoteId) ?: return Output.error("mint_quote_gone", "no pending kind:7374 quote with id $quoteId")
            val id = runCatchingCancellable { event.quoteId(ctx.signer) }.getOrNull()
            val mint = event.mint()
            // The kind:7374 is all that finishes a paid invoice: never drop one of those by mistake.
            if (!force && id != null && mint != null) {
                val status =
                    runCatchingCancellable { ctx.cashuOps().checkMintQuote(mint, id) }.getOrElse { e ->
                        if (e.isMintQuoteGone()) null else return Output.error("mint_unreachable", "could not check that the invoice wasn't paid (${describe(e)}); pass --force to cancel anyway")
                    }
                if (status?.isSettled() == true) return Output.error("already_paid", "this invoice was paid; get its ecash with `amy cashu receive complete $id`")
            }
            ctx.cashuOps().cancelMintQuote(event)
            Output.emit(mapOf("cancelled" to true, "quote_id" to id, "event_id" to event.id))
            return 0
        }
    }

    private suspend fun token(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val raw = args.positional(0, "token").trim()
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val parsed = CashuTokenB64Parser.parse(raw) ?: return Output.error("bad_args", "could not parse cashu token")
        if (parsed.isEmpty()) return Output.error("bad_args", "token has no proofs")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            return try {
                // Keys that can unlock a P2PK-locked token: the wallet's kind:17375
                // key, plus — for a local key account — the identity key (some
                // senders, e.g. Bey Wallet, P2PK-lock ecash to the recipient npub).
                // Only decrypt the wallet key when a proof is actually locked (a
                // signer round-trip on bunker accounts, wasted on a plain token).
                val locked = parsed.any { it.proofs.anyP2pkLocked() }
                val walletKey =
                    if (locked) ctx.cashuSnapshot().walletEvent?.let { runCatching { it.privkey(ctx.signer) }.getOrNull() } else null
                val identityKey =
                    if (locked) {
                        ctx.localSigner
                            ?.keyPair
                            ?.privKey
                            ?.toHexKey()
                    } else {
                        null
                    }
                // All-or-nothing: reject an unsignable P2PK lock before redeeming
                // any group, so a multi-mint token never ends up half-redeemed.
                if (locked) requireP2pkRedeemable(parsed.flatMap { it.proofs }, walletKey, identityKey)
                var total = 0L
                var lastTokenEventId: String? = null
                var lastHistoryEventId: String? = null
                var mint = ""
                for (t in parsed) {
                    val redeemed =
                        CashuSpendLock.withLock(dataDir) {
                            ctx.cashu.unsaved.track(tokenId(t), CashuUnsavedClaims.Claim(t.mint, t.totalAmount, "token")) {
                                ctx.cashuOps().redeemToken(
                                    cashuToken = raw,
                                    proofs = t.proofs,
                                    mintUrl = t.mint,
                                    walletP2pkPrivkeyHex = walletKey,
                                    identityPrivkeyHex = identityKey,
                                )
                            }
                        }
                    total += redeemed.amount
                    lastTokenEventId = redeemed.tokenEvent.id
                    lastHistoryEventId = redeemed.historyEvent.id
                    mint = t.mint
                }
                Output.emit(
                    mapOf(
                        "amount_sats" to total,
                        "mint_url" to mint,
                        "token_event_id" to lastTokenEventId,
                        "history_event_id" to lastHistoryEventId,
                    ),
                )
                0
            } catch (e: P2PKUnredeemableException) {
                Output.error("p2pk_locked", "token is P2PK-locked to a key this wallet can't sign for (${e.lockPubKeyHex})")
            } catch (e: Exception) {
                Output.error("mint_proofs_spent", describe(e))
            }
        }
    }

    private suspend fun nutzapSweep(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val mint = args.flag("mint")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val result = CashuNutzaps.sweep(ctx, mint)
            Output.emit(mapOf("redeemed" to CashuNutzaps.redeemed(result), "skipped" to CashuNutzaps.skipped(result)))
        }
        return 0
    }

    /** The same for a token however often it is redeemed, and nothing of its secrets. */
    private fun tokenId(token: CashuToken): String =
        sha256(
            token.proofs
                .map { it.secret }
                .sorted()
                .joinToString("\n")
                .encodeToByteArray(),
        ).toHexKey()

    private const val POLL_MS = 3_000L

    private fun describe(e: Throwable): String = e.message ?: e::class.simpleName ?: "error"
}
