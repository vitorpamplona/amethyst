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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.AmyNwcStore
import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcBackupActions
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcBackupFormat
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcBackupState
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcConnectionCheck
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcWalletEntryNorm
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.toConnectionString
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * `amy nwc backup …`: the encrypted kind:30078 backup of the NWC wallets, the app's own
 * ([NwcBackupActions]), read from and written to the same place. amy never publishes one by
 * itself: its wallets are only those of this machine.
 */
internal object NwcBackupCommands {
    val USAGE: String =
        """
        |NWC wallet backup (kind:30078, encrypted to your own key):
        |  nwc backup status                          is there a backup, from which app, with what
        |  nwc backup publish [--replace]             back up the wallets stored here. Refused when
        |                                              the backup has wallets this machine lacks
        |                                              (restore them first), unless --replace
        |  nwc backup restore [--dry-run]             store the wallets of the backups of Amethyst,
        |                                              Wisp, Sidecar and zap.cooking
        |  nwc backup delete --yes                    empty and delete Amethyst's backup
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "nwc backup",
            tail,
            "nwc backup <status|publish|restore|delete>",
            help = USAGE,
            routes =
                mapOf(
                    "status" to { rest -> status(dataDir, rest) },
                    "publish" to { rest -> publish(dataDir, rest) },
                    "restore" to { rest -> restore(dataDir, rest) },
                    "delete" to { rest -> delete(dataDir, rest) },
                ),
        )

    private suspend fun relays(ctx: Context): Set<NormalizedRelayUrl> = ctx.outboxRelays() + ctx.nip65ReadRelays()

    /** The live backup events; fails when no relay answered, since "none" would let one be overwritten. */
    private suspend fun fetch(ctx: Context): List<Event> {
        val filters = NwcBackupActions.filters(ctx.signer.pubKey)
        val relays = relays(ctx)
        if (relays.isEmpty() || !ctx.drainResult(relays.associateWith { filters }, 10_000).anyRelayServed) {
            throw CliFailure("no_relays", "no relay answered when asked for the backup")
        }
        return NwcBackupFormat.liveBackups(filters.flatMap { ctx.store.query<Event>(it) })
    }

    private fun describe(found: NwcBackupState.RestorableWallet) =
        mapOf(
            "name" to found.wallet.name,
            "wallet_pubkey" to
                found.wallet.uri
                    .normalize()
                    ?.pubKeyHex,
            "app" to NwcBackupFormat.appName(found.dTag),
            "saved_at" to found.savedAt,
        )

    private suspend fun status(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val events = fetch(ctx)
            val wallets = NwcBackupActions.open(events, ctx.signer)?.wallets.orEmpty()
            Output.emit(
                mapOf(
                    "found" to events.isNotEmpty(),
                    "backups" to events.map { mapOf("app" to NwcBackupFormat.appName(NwcBackupFormat.dTagOf(it.tags).orEmpty()), "event_id" to it.id, "saved_at" to it.createdAt) },
                    "count" to wallets.size,
                    "wallets" to wallets.map(::describe),
                ),
            )
            return 0
        }
    }

    private suspend fun publish(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val replace = args.bool("replace")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        val store = AmyNwcStore(dataDir)
        val stored = store.list()
        // Never an empty list: the last real backup must stay restorable.
        if (stored.isEmpty()) return Output.error("no_wallet", "no NWC wallet stored; the backup is left as it is")
        val wallets =
            stored.map { wallet ->
                when (val usable = store.usable(wallet)) {
                    is AmyNwcStore.Usable.Ok -> usable.entry
                    is AmyNwcStore.Usable.Broken -> return Output.error("bad_wallet", usable.message)
                }
            }
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val outbox = ctx.outboxRelays()
            if (outbox.isEmpty()) return RawEventSupport.noRelays()
            val current = fetch(ctx).filter { NwcBackupFormat.dTagOf(it.tags) == NwcBackupFormat.D_TAG }
            val dropped = missingHere(NwcBackupActions.open(current, ctx.signer)?.wallets.orEmpty(), wallets)
            if (dropped.isNotEmpty() && !replace) {
                return Output.error("would_drop", "the backup has ${dropped.size} wallets this machine lacks; `amy nwc backup restore` them first, or pass --replace", mapOf("wallets" to dropped.map(::describe)))
            }
            val event = NwcBackupActions.backup(ctx.signer, NwcBackupFormat.encode(wallets, wallets.first().id))
            return RawEventSupport.publishAndEmit(ctx, event, outbox, mapOf("count" to wallets.size, "wallets" to wallets.map { it.name }, "dropped" to dropped.map(::describe)))
        }
    }

    /** The [backup]'s wallets whose connection is not among [here]. */
    internal fun missingHere(
        backup: List<NwcBackupState.RestorableWallet>,
        here: List<NwcWalletEntryNorm>,
    ): List<NwcBackupState.RestorableWallet> {
        val connections = here.mapTo(HashSet()) { Triple(it.uri.pubKeyHex, it.uri.relayUri, it.uri.secret) }
        return backup.filter { found ->
            val uri = found.wallet.uri.normalize()
            uri != null && Triple(uri.pubKeyHex, uri.relayUri, uri.secret) !in connections
        }
    }

    @OptIn(ExperimentalUuidApi::class)
    private suspend fun restore(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val dryRun = args.bool("dry-run")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val found = NwcBackupActions.open(fetch(ctx), ctx.signer) ?: return Output.error("not_found", "no NWC backup of this account could be found and read")
            val store = AmyNwcStore(dataDir)
            val here = store.list().mapNotNull { (store.usable(it) as? AmyNwcStore.Usable.Ok)?.entry }
            val missing = missingHere(found.wallets, here)
            val (good, bad) =
                missing.partition {
                    it.wallet.uri
                        .normalize()
                        ?.let { uri -> NwcConnectionCheck.check(uri.toConnectionString()) is NwcConnectionCheck.Result.Valid } == true
                }
            if (!dryRun) good.forEach { store.add(Uuid.random().toString(), it.wallet.name, checkNotNull(it.wallet.uri.normalize())) }
            Output.emit(
                (if (dryRun) mapOf("dry_run" to true) else emptyMap()) +
                    mapOf(
                        "restored" to good.map(::describe),
                        "already_stored" to found.wallets.size - missing.size,
                        "unusable" to bad.map(::describe),
                    ),
            )
            return 0
        }
    }

    private suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val yes = args.bool("yes")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        if (!yes) return Output.error("bad_args", "this deletes the backup of your NWC wallets from your relays; pass --yes")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val relays = relays(ctx)
            if (relays.isEmpty()) return RawEventSupport.noRelays()
            val tombstone = NwcBackupActions.tombstone(ctx.signer)
            return RawEventSupport.publishAndEmit(ctx, tombstone, relays, mapOf("deleted" to true)) {
                val deletion = ctx.signer.sign(DeletionRequestEvent.build(listOf(tombstone)))
                ctx.publish(deletion, relays)
                mapOf("deletion_event_id" to deletion.id)
            }
        }
    }
}
