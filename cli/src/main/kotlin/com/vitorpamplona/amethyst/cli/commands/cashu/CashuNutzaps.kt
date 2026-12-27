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
import com.vitorpamplona.amethyst.cli.stores.CashuUnsavedClaims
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
     * Claims the pending nutzaps, every mint's in one swap, noting in [com.vitorpamplona.amethyst.cli.CashuContext.unsaved] those whose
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
        val accepted = walletMints(snap).mapTo(HashSet()) { normalizeMintUrl(it) }
        val unsaved = ctx.cashu.unsaved
        unsaved.drop(redeemedIds(snap))
        val new = unsaved.begin(claims(pending.filter { nutzap -> nutzap.mintUrl()?.let { normalizeMintUrl(it) } in accepted }))
        val result = ctx.cashuOps().redeemNutzaps(pending, privkey, walletMints(snap), identityKey)
        settle(unsaved, new, result)
        return result
    }

    private fun claims(nutzaps: List<NutzapEvent>): Map<String, CashuUnsavedClaims.Claim> = nutzaps.associate { it.id to CashuUnsavedClaims.Claim(normalizeMintUrl(it.mintUrl().orEmpty()), claimedAmount(it), "nutzap") }

    /**
     * Drops from [unsaved] what [result] saved, and of the claims [new] to this run what the mint did
     * not carry out. An older one stays even when the mint now calls it spent: that is what a claim
     * whose proofs were lost looks like.
     */
    internal fun settle(
        unsaved: CashuUnsavedClaims,
        new: Set<String>,
        result: NutzapRedemption,
    ) {
        val saved = result.redeemed.flatMap { swap -> swap.nutzaps.map { it.id } }
        val untouched =
            (result.unredeemable.keys + result.belowFee + result.failed.filterValues { CashuUnsavedClaims.notMade(it) }.keys)
                .map { it.id }
                .filter { it in new }
        unsaved.drop(saved + untouched)
        unsaved.put(claims(result.notSaved.flatMap { it.nutzaps }))
    }

    /** The claims noted in [com.vitorpamplona.amethyst.cli.CashuContext.unsaved], for a refusal's fields. */
    fun unsavedFields(ctx: Context): List<Map<String, Any?>> =
        ctx.cashu.unsaved
            .all()
            .map { (id, claim) -> mapOf("id" to id, "kind" to claim.kind, "mint_url" to claim.mint, "amount_sats" to claim.amount) }

    /**
     * Refuses to give up the wallet's key while its seed may be the only way to some ecash. Hold the
     * spend lock across this and the change, so no claim starts under the old key in between.
     */
    fun requireNoneUnsaved(ctx: Context) {
        val mints =
            ctx.cashu.unsaved
                .all()
                .values
                .mapTo(LinkedHashSet()) { it.mint }
        if (mints.isNotEmpty()) throw UnsavedClaimsException(mints)
    }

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

/** Claims at [mints] may have left proofs that only the wallet's current key restores. */
internal class UnsavedClaimsException(
    val mints: Set<String>,
) : RuntimeException(
        "ecash claimed at ${mints.joinToString()} was not saved, and only the current key can restore it; nothing was changed. " +
            "Run ${mints.joinToString(" and ") { "`amy cashu maintenance restore $it`" }}, then try again",
    )
