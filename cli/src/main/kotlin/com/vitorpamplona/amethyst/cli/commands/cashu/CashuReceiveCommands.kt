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
import com.vitorpamplona.amethyst.commons.cashu.ops.normalizeMintUrl
import com.vitorpamplona.amethyst.commons.cashu.ops.requireP2pkRedeemable
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip60Cashu.p2pk.P2PKUnredeemableException
import com.vitorpamplona.quartz.nip60Cashu.p2pk.anyP2pkLocked
import com.vitorpamplona.quartz.nip60Cashu.token.CashuTokenB64Parser

/**
 * `amy cashu receive <ln|complete|resume|token|nutzap-sweep>` — inbound flows,
 * all on the shared commons CashuWalletOps the Android wallet runs.
 */
object CashuReceiveCommands {
    val USAGE: String =
        """
        |Cashu inbound flows (NIP-60 / NIP-61):
        |  cashu receive ln SATS [--mint URL]         request a mint quote; prints the bolt11 +
        |                                              kind:7374 quote
        |  cashu receive complete QUOTE_ID            poll the quote; once the invoice is settled,
        |                                              mint proofs (kind:7375 + kind:7376)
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
            usage = "cashu receive <ln|complete|resume|token|nutzap-sweep>",
            help = USAGE,
            routes =
                mapOf(
                    "ln" to { rest -> ln(dataDir, rest) },
                    "complete" to { rest -> complete(dataDir, rest) },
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
        args.rejectUnknown("mint")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val mint = pickMint(args.flag("mint"), ctx.cashuSnapshot().mints) ?: return Output.error("no_mint", "no mint configured; pass --mint URL")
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
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val snap = ctx.cashuSnapshot()
            val quoteEvent =
                snap.pendingQuotes.firstOrNull { runCatching { it.quoteId(ctx.signer) }.getOrNull() == quoteId }
                    ?: return Output.error("mint_quote_gone", "no pending kind:7374 quote with id $quoteId")
            val mint = quoteEvent.mint() ?: snap.mints.firstOrNull() ?: return Output.error("no_mint", "quote has no mint")
            return try {
                // Poll the mint: a quote that isn't settled yet can't be minted.
                val status = ctx.cashuOps().checkMintQuote(mint, quoteId)
                if (!status.isSettled()) {
                    Output.emit(mapOf("status" to "pending", "quote_id" to quoteId, "mint_url" to mint))
                    return 0
                }
                // The kind:7374 stores only the quote id; recover the mint amount
                // from the quote's bolt11 invoice (what the mint settled).
                val amount = LnInvoiceUtil.getAmountInSats(status.request).toLong()
                val done = ctx.cashuOps().completeMintFromLightning(mint, quoteEvent, amount)
                Output.emit(
                    mapOf(
                        "status" to "paid",
                        "amount_sats" to done.mintedAmount,
                        "token_event_id" to done.tokenEvent.id,
                        "history_event_id" to done.historyEvent.id,
                    ),
                )
                0
            } catch (e: Exception) {
                Output.error("mint_unreachable", describe(e))
            }
        }
    }

    private suspend fun token(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val raw = args.positional(0, "token").trim()
        args.rejectUnknown()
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
                        ctx.cashuOps().redeemToken(
                            cashuToken = raw,
                            proofs = t.proofs,
                            mintUrl = t.mint,
                            walletP2pkPrivkeyHex = walletKey,
                            identityPrivkeyHex = identityKey,
                        )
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
        val mintFilter = args.flag("mint")?.let { normalizeMintUrl(it) }
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val snap = ctx.cashuSnapshot()
            val wallet = snap.walletEvent ?: return Output.error("no_wallet", "no wallet to redeem into")
            val privkey = runCatching { wallet.privkey(ctx.signer) }.getOrNull() ?: return Output.error("signer_error", "could not decrypt wallet key")
            // On a local nsec account, nutzaps a sender locked to the npub can be claimed too.
            val identityKey =
                ctx.localSigner
                    ?.keyPair
                    ?.privKey
                    ?.toHexKey()

            // Already-redeemed nutzaps would fail their whole batch at the mint ("already
            // spent"), so drop them first, the same way the app's auto-redeem does.
            val alreadyRedeemed = snap.history.flatMapTo(HashSet()) { h -> h.redeemedReferences().map { it.eventId } }
            val pending =
                snap.nutzapEvents.filter { nutzap ->
                    nutzap.id !in alreadyRedeemed &&
                        (mintFilter == null || nutzap.mintUrl()?.let { normalizeMintUrl(it) } == mintFilter)
                }

            // NIP-61: only the mints this wallet lists; a nutzap at any other mint is skipped
            // without contacting it.
            val walletMints = snap.mints + (snap.nutzapInfoEvent?.mints()?.map { it.mintUrl } ?: emptyList())

            // Each mint's nutzaps are swapped together, so one entry can cover several nutzaps.
            val result = ctx.cashuOps().redeemNutzaps(pending, privkey, walletMints, identityKey)
            val redeemed =
                result.redeemed.map { swap ->
                    mapOf(
                        "nutzap_ids" to swap.nutzaps.map { it.id },
                        "amount_sats" to swap.completed.amount,
                        "token_event_id" to swap.completed.tokenEvent.id,
                        "history_event_id" to swap.completed.historyEvent.id,
                    )
                }
            val skipped =
                result.unredeemable.map { (nutzap, reason) -> mapOf("nutzap_id" to nutzap.id, "reason" to reason) } +
                    result.belowFee.map { nutzap ->
                        mapOf("nutzap_id" to nutzap.id, "reason" to "worth no more than the mint's input fee, even with the other nutzaps at this mint")
                    } +
                    result.notSaved.flatMap { lost ->
                        lost.nutzaps.map { nutzap ->
                            mapOf(
                                "nutzap_id" to nutzap.id,
                                "reason" to "redeemed at the mint but the new proofs were not saved (${describe(lost.error)}); " +
                                    "recover them with `amy cashu maintenance restore ${lost.mintUrl}`",
                            )
                        }
                    } +
                    result.failed.map { (nutzap, e) -> mapOf("nutzap_id" to nutzap.id, "reason" to describe(e)) }
            Output.emit(mapOf("redeemed" to redeemed, "skipped" to skipped))
        }
        return 0
    }

    private fun describe(e: Throwable): String = e.message ?: e::class.simpleName ?: "error"
}
