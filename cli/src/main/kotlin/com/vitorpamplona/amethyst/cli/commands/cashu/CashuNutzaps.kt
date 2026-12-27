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
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.cashu.CashuUnsavedClaim
import com.vitorpamplona.amethyst.commons.cashu.CashuWalletReader
import com.vitorpamplona.amethyst.commons.cashu.ops.NutzapRedemption
import com.vitorpamplona.amethyst.commons.cashu.ops.normalizeMintUrl
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** The NIP-61 nutzaps this account received: `amy cashu nutzaps`, and claiming them. */
internal object CashuNutzaps {
    /** Received nutzaps this wallet has not redeemed yet, only those at [mint] when given. */
    fun pending(
        snap: CashuWalletReader.WalletSnapshot,
        mint: String? = null,
    ): List<NutzapEvent> {
        val done = redeemedIds(snap)
        val only = mint?.let { normalizeMintUrl(it) }
        return snap.nutzapEvents.filter { nutzap -> nutzap.id !in done && (only == null || nutzap.mintUrl()?.let { normalizeMintUrl(it) } == only) }
    }

    private fun redeemedIds(snap: CashuWalletReader.WalletSnapshot): Set<String> = snap.history.flatMapTo(HashSet()) { h -> h.redeemedReferences().map { it.eventId } }

    /** NIP-61: only these mints are contacted; a nutzap names its own mint, and anyone can send one. */
    private fun walletMints(snap: CashuWalletReader.WalletSnapshot): List<String> = snap.mints + (snap.nutzapInfoEvent?.mints()?.map { it.mintUrl } ?: emptyList())

    /**
     * Claims the pending nutzaps, every mint's in one swap, which notes in [com.vitorpamplona.amethyst.cli.CashuContext.unsaved] those whose
     * proofs may not have been saved. Throws [CliFailure] without a wallet to claim into.
     */
    suspend fun sweep(
        ctx: Context,
        mint: String? = null,
    ): NutzapRedemption = CashuSpendLock.withLock(ctx.dataDir) { sweepLocked(ctx, mint) }

    private suspend fun sweepLocked(
        ctx: Context,
        mint: String?,
    ): NutzapRedemption {
        val snap = ctx.cashuSnapshot()
        val wallet = snap.walletEvent ?: throw CliFailure("no_wallet", "no wallet to redeem into")
        val privkey = runCatching { wallet.privkey(ctx.signer) }.getOrNull() ?: throw CliFailure("signer_error", "could not decrypt wallet key")
        // On a local nsec account, nutzaps a sender locked to the npub can be claimed too.
        val identityKey =
            ctx.localSigner
                ?.keyPair
                ?.privKey
                ?.toHexKey()
        // Already-redeemed nutzaps would fail their whole batch at the mint ("already spent"):
        // [pending] drops them first, the same way the app's auto-redeem does.
        val pending = pending(snap, mint)
        ctx.cashu.unsaved.drop(redeemedIds(snap))
        return ctx.cashuOps().redeemNutzaps(pending, privkey, walletMints(snap), identityKey)
    }

    /** The claims noted in [com.vitorpamplona.amethyst.cli.CashuContext.unsaved], for a refusal's fields. */
    suspend fun unsavedFields(ctx: Context): List<Map<String, Any?>> =
        ctx.cashu.unsaved
            .all()
            .map { (id, claim) -> mapOf("id" to id, "kind" to claim.kind, "mint_url" to claim.mint, "amount_sats" to claim.amount) }

    /** The swaps [result] made; each covers all of one mint's nutzaps, so an entry can name several. */
    fun redeemed(result: NutzapRedemption): List<Map<String, Any?>> =
        result.redeemed.map { swap ->
            mapOf(
                "nutzap_ids" to swap.nutzaps.map { it.id },
                "amount_sats" to swap.completed.amount,
                "token_event_id" to swap.completed.tokenEvent.id,
                "history_event_id" to swap.completed.historyEvent.id,
            )
        }

    /** The nutzaps [result] left, and why. */
    fun skipped(result: NutzapRedemption): List<Map<String, Any?>> =
        result.unredeemable.map { (nutzap, reason) -> mapOf("nutzap_id" to nutzap.id, "reason" to reason) } +
            result.belowFee.map { nutzap ->
                mapOf("nutzap_id" to nutzap.id, "reason" to "worth no more than the mint's input fee, even with the other nutzaps at this mint")
            } +
            result.notSaved.flatMap { lost ->
                lost.nutzaps.map { nutzap ->
                    mapOf(
                        "nutzap_id" to nutzap.id,
                        "reason" to "redeemed at the mint but the new proofs were not saved (${CashuMelt.describe(lost.error)}); " +
                            "recover them with `amy cashu maintenance restore ${lost.mintUrl}`",
                    )
                }
            } +
            result.failed.map { (nutzap, e) -> mapOf("nutzap_id" to nutzap.id, "reason" to CashuMelt.describe(e)) }

    /** What the proofs [nutzap] carries add up to; null when one is malformed. Nothing says the mint agrees. */
    internal fun claimedAmount(nutzap: NutzapEvent): Long? =
        runCatching {
            nutzap.proofs().sumOf { proof ->
                checkNotNull(
                    Json
                        .parseToJsonElement(proof)
                        .jsonObject
                        .getValue("amount")
                        .jsonPrimitive.longOrNull,
                )
            }
        }.getOrNull()

    suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val pendingOnly = args.bool("pending")
        val sync = args.bool("sync")
        val limit = args.intFlag("limit", 50)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        require(limit > 0) { "--limit must be positive" }
        Context.open(dataDir).use { ctx ->
            if (sync) ctx.cashu.sync()
            val snap = ctx.cashuSnapshot()
            val done = redeemedIds(snap)
            val accepted = walletMints(snap).mapTo(HashSet()) { normalizeMintUrl(it) }
            val all = if (pendingOnly) snap.nutzapEvents.filter { it.id !in done } else snap.nutzapEvents
            Output.emit(
                mapOf(
                    "total" to all.size,
                    "nutzaps" to
                        all.take(limit).map { nutzap ->
                            mapOf(
                                "event_id" to nutzap.id,
                                "sender" to nutzap.pubKey,
                                "amount" to claimedAmount(nutzap),
                                "unit" to (nutzap.unit() ?: "sat"),
                                "mint_url" to nutzap.mintUrl(),
                                "zapped_event_id" to nutzap.zappedEventId(),
                                "message" to nutzap.content,
                                "created_at" to nutzap.createdAt,
                                "redeemed" to (nutzap.id in done),
                                // One at any other mint is never claimed, nor its mint contacted.
                                "mint_accepted" to (nutzap.mintUrl()?.let { normalizeMintUrl(it) } in accepted),
                            )
                        },
                ),
            )
            return 0
        }
    }
}

/** Only the wallet's current key restores what [owed] may have left at the mints, so it is not given up. */
internal class UnsavedClaimsException(
    owed: Collection<CashuUnsavedClaim>,
) : RuntimeException(
        owed.groupBy { it.mint }.let { byMint ->
            "nothing was changed: ecash the mint may have issued to this wallet was never saved, and without the current key it is lost for good. " +
                "At stake: ${byMint.entries.joinToString { (mint, claims) -> "${atMost(claims)} at $mint" }}. " +
                "Run ${byMint.keys.joinToString(" and ") { "`amy cashu maintenance restore $it`" }}, then try again"
        },
    )

private fun atMost(claims: List<CashuUnsavedClaim>): String = if (claims.any { it.amount == null }) "an unknown amount" else "up to ${claims.sumOf { it.amount ?: 0L }} sats"
