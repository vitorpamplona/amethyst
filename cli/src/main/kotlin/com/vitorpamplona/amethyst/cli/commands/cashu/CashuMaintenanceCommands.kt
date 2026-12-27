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
import com.vitorpamplona.amethyst.cli.commands.route
import com.vitorpamplona.amethyst.commons.cashu.ops.RestoreOutcome
import com.vitorpamplona.amethyst.commons.cashu.ops.describeMintError
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.CancellationException

/**
 * `amy cashu maintenance <scrub|restore|migrate-keysets>` — wallet hygiene,
 * all on the shared commons CashuWalletOps.
 */
object CashuMaintenanceCommands {
    val USAGE: String =
        """
        |Cashu wallet hygiene:
        |  cashu maintenance scrub [--mint URL]             NUT-07 + NIP-09 prune of spent proofs
        |  cashu maintenance restore MINT_URL|--all         NUT-09 restore unspent proofs from the
        |                                                    wallet seed; --all asks every mint the
        |                                                    wallet lists, holds ecash at or ever used
        |  cashu maintenance migrate-keysets [--mint URL]   consolidate proofs onto each mint's
        |                                                    active keyset
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            name = "cashu maintenance",
            tail = tail,
            usage = "cashu maintenance <scrub|restore|migrate-keysets>",
            help = USAGE,
            routes =
                mapOf(
                    "scrub" to { rest -> scrub(dataDir, rest) },
                    "restore" to { rest -> restore(dataDir, rest) },
                    "migrate-keysets" to { rest -> migrate(dataDir, rest) },
                ),
        )

    /** What [scrubAll] did, [failed] naming the mints it could not ask. */
    internal class Scrub(
        val scrubbed: List<Map<String, Any?>>,
        val kept: Int,
        val failed: List<Map<String, Any?>>,
    )

    /** NUT-07: drops the proofs their mint calls spent, at every mint or only [mintFilter]. */
    internal suspend fun scrubAll(
        ctx: Context,
        mintFilter: String? = null,
    ): Scrub {
        val scrubbed = mutableListOf<Map<String, Any?>>()
        val failed = mutableListOf<Map<String, Any?>>()
        var kept = 0
        entriesByMint(ctx, mintFilter).forEach { (mint, entries) ->
            val stale =
                runCatchingCancellable { ctx.cashuOps().scrubStaleProofs(mint, entries) }
                    .onFailure { failed += mapOf("mint_url" to mint, "reason" to describeMintError(it)) }
                    .getOrDefault(emptyList())
                    .mapTo(HashSet()) { it.id }
            entries.filter { it.event.id in stale }.mapTo(scrubbed) { mapOf("event_id" to it.event.id, "amount_sats" to it.content.totalAmount(), "mint_url" to mint) }
            kept += entries.count { it.event.id !in stale }
        }
        return Scrub(scrubbed, kept, failed)
    }

    private suspend fun entriesByMint(
        ctx: Context,
        mintFilter: String?,
    ) = ctx
        .cashuSnapshot()
        .tokenEntries
        .groupBy { it.content.mint }
        .filterKeys { mintFilter == null || it.trimEnd('/') == mintFilter }

    /** A mint that didn't answer is not "nothing to do": the exit code when there are [failed] ones. */
    private fun unfinished(
        failed: List<Map<String, Any?>>,
        fields: Map<String, Any?>,
    ): Int? = if (failed.isEmpty()) null else Output.error("mint_unreachable", "${failed.size} mints could not be checked", fields + mapOf("failed" to failed))

    private suspend fun scrub(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val mintFilter = args.flag("mint")?.trimEnd('/')
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val done = scrubAll(ctx, mintFilter)
            val fields = mapOf("scrubbed" to done.scrubbed, "kept_count" to done.kept)
            unfinished(done.failed, fields)?.let { return it }
            Output.emit(fields)
        }
        return 0
    }

    private suspend fun restore(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val all = args.bool("all")
        val mint = (if (all) args.positionalOrNull(0) else args.positional(0, "mint-url"))?.trimEnd('/')
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        require(mint == null || !all) { "pass a mint or --all, not both" }
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            if (mint == null) return restoreAll(ctx)
            return try {
                Output.emit(restored(mint, ctx.cashuRestore(mint) ?: return Output.error("no_wallet", "no wallet seed to restore from")))
                0
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Output.error(CashuMelt.codeOf(e), e.message ?: "restore failed")
            }
        }
    }

    private fun restored(
        mint: String,
        outcome: RestoreOutcome,
    ) = mapOf(
        "mint_url" to mint,
        "sats_recovered" to outcome.amountRecoveredSats,
        "proofs_recovered" to outcome.proofsRecovered,
        "token_event_id" to outcome.tokenEvent?.id,
        // The scan of the active keyset, where recent change lives, failed:
        // this mint was not fully checked, and its counter was not aligned.
        "active_keyset_error" to outcome.activeKeysetError?.let { describeMintError(it) },
    )

    /** The app's "Recover from seed": every mint the wallet lists or holds ecash at, plus every one this data dir ever used. */
    private suspend fun restoreAll(ctx: Context): Int {
        val snap = ctx.cashuSnapshot()
        if (snap.walletEvent == null) return Output.error("no_wallet", "no wallet seed to restore from")
        val mints = (snap.mints + snap.balancesByMint.keys + ctx.cashu.knownMints()).distinctBy { it.trimEnd('/') }
        val done = mutableListOf<Map<String, Any?>>()
        val failed = mutableListOf<Map<String, Any?>>()
        var sats = 0L
        for (mint in mints) {
            runCatchingCancellable { ctx.cashuRestore(mint) ?: throw CliFailure("no_wallet", "no wallet seed to restore from") }
                .onSuccess {
                    sats += it.amountRecoveredSats
                    done += restored(mint, it)
                }.onFailure {
                    if (it is CliFailure) throw it
                    failed += mapOf("mint_url" to mint, "reason" to describeMintError(it))
                }
        }
        val fields = mapOf("sats_recovered" to sats, "mints" to done)
        unfinished(failed, fields)?.let { return it }
        Output.emit(fields)
        return 0
    }

    private suspend fun migrate(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val mintFilter = args.flag("mint")?.trimEnd('/')
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // A migration swaps the account's proofs: under the spend lock, so a concurrent
            // `amy cashu send` neither spends them mid-swap nor gets them swapped away.
            val failed = mutableListOf<Map<String, Any?>>()
            val migrated =
                CashuSpendLock.withLock(dataDir) {
                    val done = mutableListOf<Map<String, Any?>>()
                    for ((mint, entries) in entriesByMint(ctx, mintFilter)) {
                        val report = { e: Throwable -> failed += mapOf("mint_url" to mint, "reason" to describeMintError(e)) }
                        val activeId = runCatchingCancellable { ctx.cashuOps().fetchActiveKeysetId(mint) }.onFailure(report).getOrNull() ?: continue
                        val stale = entries.filter { entry -> entry.content.proofs.any { it.id != activeId } }
                        if (stale.isEmpty()) continue
                        val result = runCatchingCancellable { ctx.cashuOps().migrateToActiveKeyset(mint, stale, activeId) }.onFailure(report).getOrNull() ?: continue
                        done.add(
                            mapOf(
                                "mint_url" to mint,
                                "old_event_ids" to stale.map { it.event.id },
                                "amount_sats" to result.amountMigrated,
                                "proofs_migrated" to result.proofsMigrated,
                            ),
                        )
                    }
                    done
                }
            unfinished(failed, mapOf("migrated" to migrated))?.let { return it }
            Output.emit(mapOf("migrated" to migrated))
        }
        return 0
    }
}
