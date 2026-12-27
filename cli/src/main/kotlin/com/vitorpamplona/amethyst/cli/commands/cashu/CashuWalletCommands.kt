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
import com.vitorpamplona.amethyst.cli.commands.ActionSupport
import com.vitorpamplona.amethyst.cli.commands.RawEventSupport
import com.vitorpamplona.amethyst.cli.commands.route
import com.vitorpamplona.amethyst.commons.cashu.ops.WalletNotPublishedException
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip60Cashu.wallet.CashuWalletEvent
import com.vitorpamplona.quartz.nip61Nutzaps.info.NutzapInfoEvent
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.runCatchingCancellable

/** `amy cashu wallet …`: the kind:17375 wallet and the kind:10019 that says where nutzaps go. */
object CashuWalletCommands {
    val USAGE: String =
        """
        |Cashu wallet lifecycle (NIP-60):
        |  cashu wallet create [--mint URL] [--mints a,b]  publish a kind:17375 wallet + kind:10019
        |        [--privkey HEX] [--relay r1,r2]            nutzap info (advertises your inbox relays
        |                                                   for nutzaps unless --relay overrides).
        |                                                   Refused when you have a wallet already
        |  cashu wallet edit [--add-mint a,b]              change its mints or nutzap relays, keeping
        |        [--remove-mint a,b] [--relay r1,r2]        its key
        |  cashu wallet show [--sync]                      P2PK pubkey, mints, nutzap relays,
        |                                                   balances, proof/history/pending counts
        |  cashu wallet export-key                         decrypt + print the wallet's P2PK key
        |  cashu wallet stop-nutzaps                       withdraw the nutzap advertisement; the
        |                                                   wallet and its ecash stay
        |  cashu wallet start-nutzaps [--relay r1,r2]      advertise it again
        |  cashu wallet rotate-key [--privkey HEX] --yes   new (or imported) P2PK key, same mints.
        |                                                   Claims pending nutzaps first: those
        |                                                   locked to the old key are lost after it,
        |                                                   so nothing changes when a mint or a relay
        |                                                   you take nutzaps on does not answer.
        |                                                   Run export-key before: `maintenance
        |                                                   restore` finds old ecash with the old key
        |  cashu wallet destroy --yes                      withdraw the nutzap advertisement and
        |                                                   NIP-09 delete the wallet (token events
        |                                                   stay — the ecash still lives at the mint)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            name = "cashu wallet",
            tail = tail,
            usage = "cashu wallet <create|edit|show|export-key|stop-nutzaps|start-nutzaps|rotate-key|destroy>",
            help = USAGE,
            routes =
                mapOf(
                    "create" to { rest -> create(dataDir, rest) },
                    "edit" to { rest -> edit(dataDir, rest) },
                    "stop-nutzaps" to { rest -> stopNutzaps(dataDir, rest) },
                    "start-nutzaps" to { rest -> startNutzaps(dataDir, rest) },
                    "rotate-key" to { rest -> rotateKey(dataDir, rest) },
                    "show" to { rest -> show(dataDir, rest) },
                    "export-key" to { rest -> exportKey(dataDir, rest) },
                    "destroy" to { rest -> destroy(dataDir, rest) },
                ),
        )

    private fun Args.csv(key: String): List<String> =
        flag(key)
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

    private suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val mints = (args.csv("mint") + args.csv("mints") + args.positional.toList()).distinct()
        val privkey = args.flag("privkey")
        val explicitRelays = RawEventSupport.relayFlag(args).toList()
        args.rejectUnknown()
        args.rejectRepeated()
        if (mints.isEmpty()) return Output.error("bad_args", "at least one --mint URL is required")
        mints.forEach(::requireMintUrl)
        requireKey(privkey)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // A second kind:17375 replaces the first with a new key: nutzaps locked to the old one
            // are lost, and so is what only its seed can restore. Asked of the relays, since the
            // store misses a wallet made on another device.
            newestWallet(ctx)?.let {
                return Output.error("exists", "you have a Cashu wallet already; change it with `amy cashu wallet edit` or give it a new key with `rotate-key`", mapOf("wallet_event_id" to it.id))
            }
            // Match Amethyst: kind:10019 advertises the account's NIP-65
            // inbox (read) relays as nutzap-receiving relays unless the caller
            // overrides with --relay, so senders publish kind:9321 where we
            // read incoming events.
            val nutzapRelays = explicitRelays.ifEmpty { ctx.nip65ReadRelays().toList() }
            val created =
                try {
                    ctx.cashuOps().publishWalletEvents(mints, privkey, nutzapRelays, currentWallet = null, currentInfo = storedInfo(ctx))
                } catch (e: WalletNotPublishedException) {
                    return notPublished(ctx, e)
                } catch (e: IllegalArgumentException) {
                    return Output.error("bad_args", e.message)
                }
            Output.emit(
                mapOf(
                    "wallet_event_id" to created.walletEvent.id,
                    "nutzap_info_event_id" to created.nutzapInfo.id,
                    "p2pk_pubkey" to created.p2pkPubkeyHex,
                    "mints" to mints,
                ),
            )
        }
        return 0
    }

    private suspend fun show(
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
            // "Not in the store" is not the same as "does not exist": a wallet created on another
            // client is on the relays and simply hasn't been pulled down here yet, and telling the
            // user to `create` one in that state would publish a fresh kind:17375 over a replaceable
            // slot that already holds theirs. Point at `sync` first.
            if (snap.walletEvent == null) {
                return Output.error(
                    "no_wallet",
                    "no kind:17375 wallet in the local store — run `cashu sync` to pull an existing one, or `cashu wallet create`",
                )
            }
            Output.emit(
                mapOf(
                    "wallet_event_id" to snap.walletEvent?.id,
                    "p2pk_pubkey" to snap.nutzapInfoEvent?.p2pkPubkey(),
                    "accepts_nutzaps" to accepts(snap.nutzapInfoEvent),
                    "nutzap_relays" to
                        snap.nutzapInfoEvent
                            ?.relays()
                            .orEmpty()
                            .map { it.url },
                    "mints" to snap.mints,
                    "balance_sats" to snap.balanceSats,
                    "balances_by_mint" to snap.balancesByMint,
                    // Ecash at mints the wallet doesn't list: `cashu move` brings it to one it does.
                    "unlisted_mints" to snap.balancesByMint.keys.filter { it !in snap.mints },
                    "proofs_count" to snap.tokenEntries.sumOf { it.content.proofs.size },
                    "history_count" to snap.history.size,
                    "pending_quotes" to snap.pendingQuotes.size,
                ),
            )
        }
        return 0
    }

    private suspend fun exportKey(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            val wallet = ctx.cashuSnapshot().walletEvent ?: return Output.error("no_wallet", "no wallet to export a key from")
            val priv =
                runCatching { wallet.privkey(ctx.signer) }.getOrNull()
                    ?: return Output.error("signer_error", "could not decrypt the wallet P2PK key")
            Output.emit(mapOf("privkey_hex" to priv))
        }
        return 0
    }

    private suspend fun destroy(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val yes = args.bool("yes")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        if (!yes) return Output.error("bad_args", "this deletes your Cashu wallet and its key from your relays; run `amy cashu wallet export-key` first, then pass --yes")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val wallet = ctx.cashuSnapshot().walletEvent ?: return Output.error("no_wallet", "no wallet to destroy")
            // Withdraws the nutzap advertisement and NIP-09 deletes the
            // kind:17375; leaves token events (the ecash still lives at the mint).
            try {
                CashuSpendLock.withLock(dataDir) {
                    ctx.cashu.unsaved.changeKey(::UnsavedClaimsException) { ctx.cashuOps().deleteWallet(wallet, storedInfo(ctx)) }
                }
            } catch (e: UnsavedClaimsException) {
                return unsaved(ctx, e)
            } catch (e: WalletNotPublishedException) {
                return notPublished(ctx, e)
            }
            Output.emit(mapOf("destroyed_wallet_event_id" to wallet.id))
        }
        return 0
    }

    private fun requireMintUrl(url: String) = require(url.startsWith("https://") || url.startsWith("http://")) { "a mint is an http(s) URL, got '$url'" }

    private fun requireKey(privkey: String?) = require(privkey == null || Hex.isHexKey(privkey)) { "--privkey must be 64 hex characters" }

    /** Whether [info] says where to send nutzaps; an emptied kind:10019 is the withdrawn one. */
    private fun accepts(info: NutzapInfoEvent?): Boolean = info != null && info.p2pkPubkey() != null && info.mints().isNotEmpty()

    private suspend fun storedInfo(ctx: Context): NutzapInfoEvent? = ctx.latestReplaceable(ctx.identity.pubKeyHex, NutzapInfoEvent.KIND) as? NutzapInfoEvent

    /**
     * Reports a wallet event no relay took, with each relay's reason. [changed] is what the command
     * published before it.
     */
    private fun notPublished(
        ctx: Context,
        e: WalletNotPublishedException,
        changed: Map<String, Any?> = emptyMap(),
    ): Int = RawEventSupport.publishGuard(ctx.cashu.walletAck, e.event.id, mapOf("kind" to e.event.kind) + changed) ?: Output.error("rejected", e.message, changed)

    private suspend fun unsaved(
        ctx: Context,
        e: UnsavedClaimsException,
        fields: Map<String, Any?> = emptyMap(),
    ): Int = Output.error("nutzaps_unredeemed", e.message, mapOf("unsaved" to CashuNutzaps.unsavedFields(ctx)) + fields)

    private suspend fun newestWallet(ctx: Context): CashuWalletEvent? = ActionSupport.newestOwn(ctx, Filter(kinds = listOf(CashuWalletEvent.KIND), limit = 1)) as? CashuWalletEvent

    /** The wallet as the relays have it, for an edit that republishes all of it. */
    private class Current(
        val event: CashuWalletEvent,
        val mints: List<String>,
        val privkey: String,
        val info: NutzapInfoEvent?,
    )

    /** Throws [CliFailure] when there is no wallet or it can't be opened: publishing over either would lose its key. */
    private suspend fun current(ctx: Context): Current {
        val event = newestWallet(ctx) ?: throw CliFailure("no_wallet", "you have no Cashu wallet; `amy cashu wallet create` makes one")
        val info = ActionSupport.newestOwn(ctx, Filter(kinds = listOf(NutzapInfoEvent.KIND), limit = 1)) as? NutzapInfoEvent
        val opened = runCatchingCancellable { event.mints(ctx.signer) to event.privkey(ctx.signer) }.getOrNull()
        val key = opened?.second ?: throw CliFailure("signer_error", "could not decrypt the wallet; nothing was changed")
        return Current(event, opened.first, key, info)
    }

    /** `--relay`, else the relays advertised now, else the inbox ones, as `create` picks them. */
    private suspend fun nutzapRelays(
        ctx: Context,
        explicit: Set<NormalizedRelayUrl>,
        info: NutzapInfoEvent?,
    ): List<NormalizedRelayUrl> = explicit.toList().ifEmpty { info?.relays().orEmpty() }.ifEmpty { ctx.nip65ReadRelays().toList() }

    private suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val add = args.csv("add-mint")
        val remove = args.csv("remove-mint")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(0)
        if (add.isEmpty() && remove.isEmpty() && relays.isEmpty()) return Output.error("bad_args", "nothing to change; pass --add-mint, --remove-mint or --relay")
        add.forEach(::requireMintUrl)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val now = current(ctx)
            val dropped = remove.map { CashuSendCommands.walletMint(it, now.mints) }
            dropped.firstOrNull { it !in now.mints }?.let { return Output.error("bad_args", "$it is not a mint of this wallet") }
            val added = add.map { CashuSendCommands.walletMint(it, now.mints) }
            val mints = (now.mints - dropped.toSet() + added).distinct()
            if (mints.isEmpty()) return Output.error("bad_args", "a wallet needs at least one mint; add another first, or `amy cashu wallet destroy` it")
            val accepting = accepts(now.info)
            if (relays.isNotEmpty() && !accepting) return Output.error("bad_args", "this wallet takes no nutzaps; `amy cashu wallet start-nutzaps --relay` sets where they go")
            var wallet = now.event
            val info =
                try {
                    if (mints != now.mints) wallet = ctx.cashuOps().publishWallet(mints, now.privkey, now.event)
                    // A withdrawn kind:10019 stays withdrawn.
                    if (accepting) ctx.cashuOps().publishNutzapInfo(mints, now.privkey, nutzapRelays(ctx, relays, now.info), now.info) else null
                } catch (e: WalletNotPublishedException) {
                    return notPublished(ctx, e, if (wallet === now.event) emptyMap() else mapOf("wallet_event_id" to wallet.id))
                }
            val left = ctx.cashuSnapshot().balancesByMint.filterKeys { it in dropped }
            Output.emit(
                mapOf(
                    "wallet_event_id" to wallet.id,
                    "nutzap_info_event_id" to info?.id,
                    "mints" to mints,
                    "accepts_nutzaps" to accepting,
                    "nutzap_relays" to info?.relays().orEmpty().map { it.url },
                    // Still yours, at a mint the wallet no longer lists.
                    "balance_at_removed_mints" to left,
                ),
            )
            return 0
        }
    }

    private suspend fun stopNutzaps(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val now = current(ctx)
            val accepting = accepts(now.info)
            try {
                if (accepting) ctx.cashuOps().stopNutzaps(now.info)
            } catch (e: WalletNotPublishedException) {
                return notPublished(ctx, e)
            }
            Output.emit(mapOf("accepts_nutzaps" to false, "changed" to accepting))
            return 0
        }
    }

    private suspend fun startNutzaps(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val now = current(ctx)
            val info =
                try {
                    ctx.cashuOps().publishNutzapInfo(now.mints, now.privkey, nutzapRelays(ctx, relays, now.info), now.info)
                } catch (e: WalletNotPublishedException) {
                    return notPublished(ctx, e)
                }
            Output.emit(
                mapOf(
                    "accepts_nutzaps" to true,
                    "nutzap_info_event_id" to info.id,
                    "p2pk_pubkey" to info.p2pkPubkey(),
                    "mints" to now.mints,
                    "nutzap_relays" to info.relays().map { it.url },
                ),
            )
            return 0
        }
    }

    private suspend fun rotateKey(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val privkey = args.flag("privkey")
        val yes = args.bool("yes")
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(0)
        requireKey(privkey)
        if (!yes) return Output.error("bad_args", "nutzaps still locked to the old key are lost, and ecash only it can restore; run `amy cashu wallet export-key` first, then pass --yes")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val now = current(ctx)
            val accepting = accepts(now.info)
            // A relay that did not answer may hold a nutzap only the old key opens.
            val missing = ctx.cashu.sync().missing(if (accepting) now.info?.relays().orEmpty() else emptyList())
            if (missing.isNotEmpty()) {
                return Output.error(
                    "nutzaps_unknown",
                    "relays where nutzaps for you may wait did not answer, and what they hold would be lost with the old key; the key was not changed. Try again, or stop advertising a dead relay with `amy cashu wallet edit --relay`",
                    mapOf("unanswered_relays" to missing.map { it.url }),
                )
            }
            val swept = CashuNutzaps.sweep(ctx)
            // A mint that didn't answer may still hold sats only the old key opens. Claims not saved, now or
            // by an earlier run, are refused below.
            if (swept.failed.isNotEmpty()) {
                return Output.error(
                    "nutzaps_unredeemed",
                    "${swept.failed.size} nutzaps could not be claimed yet and would be lost with the old key; the key was not changed",
                    mapOf("redeemed" to CashuNutzaps.redeemed(swept), "skipped" to CashuNutzaps.skipped(swept)),
                )
            }
            val previous = now.info?.p2pkPubkey()
            val ops = ctx.cashuOps()
            val key = privkey ?: RandomInstance.bytes(32).toHexKey()
            // The wallet holds the only copy of the key, so it goes first: a key no relay stored is
            // never advertised.
            val wallet =
                try {
                    CashuSpendLock.withLock(dataDir) {
                        ctx.cashu.unsaved.changeKey(::UnsavedClaimsException) { ops.publishWallet(now.mints, key, now.event) }
                    }
                } catch (e: UnsavedClaimsException) {
                    return unsaved(ctx, e, mapOf("redeemed" to CashuNutzaps.redeemed(swept), "skipped" to CashuNutzaps.skipped(swept)))
                } catch (e: WalletNotPublishedException) {
                    return notPublished(ctx, e, mapOf("redeemed" to CashuNutzaps.redeemed(swept)))
                }
            val info =
                try {
                    if (accepting) ops.publishNutzapInfo(now.mints, key, nutzapRelays(ctx, emptySet(), now.info), now.info) else null
                } catch (e: WalletNotPublishedException) {
                    return Output.error(
                        "old_key_advertised",
                        "the wallet has its new key, but no relay took the kind:10019 that advertises it, so nutzaps still come locked to the old one; run `amy cashu wallet start-nutzaps` now",
                        mapOf("wallet_event_id" to wallet.id, "previous_p2pk_pubkey" to previous, "redeemed" to CashuNutzaps.redeemed(swept)) + RawEventSupport.ackFields(ctx.cashu.walletAck),
                    )
                }
            Output.emit(
                mapOf(
                    "wallet_event_id" to wallet.id,
                    "nutzap_info_event_id" to info?.id,
                    "p2pk_pubkey" to info?.p2pkPubkey(),
                    "previous_p2pk_pubkey" to previous,
                    "redeemed" to CashuNutzaps.redeemed(swept),
                    "skipped" to CashuNutzaps.skipped(swept),
                ),
            )
            return 0
        }
    }
}
