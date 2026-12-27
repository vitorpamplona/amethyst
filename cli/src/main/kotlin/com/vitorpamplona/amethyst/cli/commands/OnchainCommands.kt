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

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.onchainBackend
import com.vitorpamplona.amethyst.commons.model.nipBCOnchainZaps.OnchainFunds
import com.vitorpamplona.amethyst.commons.model.nipBCOnchainZaps.OnchainWalletState
import com.vitorpamplona.amethyst.commons.onchain.DustRecipientException
import com.vitorpamplona.amethyst.commons.onchain.OnchainTxView
import com.vitorpamplona.amethyst.commons.onchain.OnchainWithdrawCheck
import com.vitorpamplona.amethyst.commons.onchain.OnchainWithdrawPlanner
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapCheck
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapPlanner
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapSendResult
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapSender
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapShare
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapSplitter
import com.vitorpamplona.amethyst.commons.onchain.WithdrawDestination
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip57Zaps.splits.ZapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.splits.ZapSplitSetupLnAddress
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplitSetup
import com.vitorpamplona.quartz.nipBCOnchainZaps.builder.OnchainZapBuilder
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.OnchainBackend
import com.vitorpamplona.quartz.nipBCOnchainZaps.taproot.TaprootAddress
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope

/**
 * `amy onchain …`: the NIP-BC Bitcoin wallet every key has (its Taproot address) and the zaps paid
 * from it, through the app's own [OnchainWalletState], planners and [OnchainZapSender]. The explorer
 * is the app's default unless `--explorer` names another, a regtest Esplora for tests.
 *
 * A payment is previewed on the same coins first, so the fee is known before anything is signed and
 * the send stops if it would pay more. One whose broadcast got no answer is `payment_unconfirmed`
 * with its txid, never sent again: a second transaction could pay twice.
 */
object OnchainCommands {
    val USAGE: String =
        """
        |On-chain wallet and zaps (NIP-BC):
        |  onchain balance [--explorer URL]           your Taproot address, confirmed and unconfirmed
        |                                              sats, and the most one payment can send
        |  onchain address [USER]                     the Taproot address to fund (offline)
        |  onchain history [--limit N] [--after TXID] transactions, newest first, with the zap each
        |    [--zaps-only|--non-zaps] [--timeout SECS]  one paid; --after pages past a TXID
        |  onchain fees                               the explorer's fee rates in sat/vB
        |  onchain send ADDRESS SATS|--max            pay a Bitcoin address, a bitcoin: URI or an
        |    [--fee-rate SAT/VB] [--max-fee SATS]       sp1… silent payment address
        |    [--dry-run]
        |  onchain zap user USER SATS                 pay USER's Taproot address from yours and
        |    [--fee-rate SAT/VB] [--max-fee SATS]       publish the kind:8333 receipt
        |    [--comment X] [--dry-run] [--timeout SECS]
        |  onchain zap event EVENT SATS [...]         same, attributed to an event; its zap splits
        |                                              are paid in the same transaction
        |
        |  All but address take --explorer URL (an Esplora API). --fee-rate defaults to the explorer's
        |  normal rate. --dry-run shows the amount and fee; nothing is signed or sent. A broadcast
        |  nobody answered is `payment_unconfirmed` (exit 124) with the txid to look up: it may be in
        |  the network, so don't send it again.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "onchain",
            tail,
            "onchain <balance|address|history|fees|send|zap>",
            help = USAGE,
            routes =
                mapOf(
                    "balance" to { rest -> balance(dataDir, rest) },
                    "address" to { rest -> address(dataDir, rest) },
                    "history" to { rest -> history(dataDir, rest) },
                    "fees" to { rest -> fees(dataDir, rest) },
                    "send" to { rest -> send(dataDir, rest) },
                    "zap" to { rest -> zap(dataDir, rest) },
                ),
        )

    private suspend fun address(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val userArg = args.positionalOrNull(0)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        Context.open(dataDir).use { ctx ->
            val user = userArg?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val address = runCatching { TaprootAddress.fromPubKey(user) }.getOrNull() ?: return Output.error("bad_key", "this public key has no Taproot address")
            Output.emit(mapOf("pubkey" to user, "address" to address))
            return 0
        }
    }

    /** The wallet as [backend] sees it now, or null when it could not be asked. */
    private suspend fun funds(
        pubKey: HexKey,
        backend: OnchainBackend,
    ): OnchainFunds? =
        coroutineScope {
            val scope: CoroutineScope = this
            OnchainWalletState(pubKey, scope, { backend }, Dispatchers.IO).let {
                it.refreshAndWait(force = true)
                it.funds.value
            }
        }

    private fun explorerFailed() = Output.error("explorer_unreachable", "could not read the wallet from the Bitcoin explorer")

    private suspend fun balance(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val explorer = args.flag("explorer")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            val me = ctx.identity.pubKeyHex
            val funds = funds(me, ctx.onchainBackend(explorer)) ?: return explorerFailed()
            Output.emit(
                mapOf(
                    "address" to TaprootAddress.fromPubKey(me),
                    "confirmed_sats" to funds.confirmedSats,
                    "unconfirmed_sats" to funds.unconfirmedSats,
                    "total_sats" to funds.totalSats,
                    // Fee taken out, at this rate: less than confirmed_sats.
                    "max_spendable_sats" to funds.maxSpendableSats,
                    "fee_rate" to funds.feeRateSatPerVByte,
                    "utxo_count" to funds.utxos.size,
                ),
            )
            return 0
        }
    }

    private suspend fun fees(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val explorer = args.flag("explorer")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            val rates =
                try {
                    ctx.onchainBackend(explorer).feeEstimates()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    return Output.error("explorer_unreachable", e.message ?: "the explorer did not answer")
                }
            Output.emit(mapOf("fast" to rates.fastSatPerVbyte, "normal" to rates.normalSatPerVbyte, "slow" to rates.slowSatPerVbyte, "unit" to "sat/vB"))
            return 0
        }
    }

    private suspend fun history(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val explorer = args.flag("explorer")
        val limit = args.intFlag("limit", 25)
        require(limit > 0) { "--limit must be positive" }
        val after = args.flag("after")
        val zapsOnly = args.bool("zaps-only")
        val nonZaps = args.bool("non-zaps")
        require(!(zapsOnly && nonZaps)) { "pick one of --zaps-only, --non-zaps" }
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val txs =
                try {
                    ctx.onchainBackend(explorer).getTxsForAddress(TaprootAddress.fromPubKey(me), after)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    return Output.error("explorer_unreachable", e.message ?: "the explorer did not answer")
                }
            // Receipts we signed are in our outbox, those of what we got in our inbox.
            val sent = Filter(kinds = listOf(OnchainZapEvent.KIND), authors = listOf(me))
            val got = Filter(kinds = listOf(OnchainZapEvent.KIND), tags = mapOf("p" to listOf(me)))
            ctx.drain((ctx.outboxRelays() + ctx.nip65ReadRelays()).associateWith { listOf(sent, got) }, timeoutMs)
            val receipts = (ctx.store.query<Event>(sent) + ctx.store.query<Event>(got)).filterIsInstance<OnchainZapEvent>()
            val views = OnchainTxView.join(txs, OnchainTxView.byTxid(receipts.asSequence())).filter { if (zapsOnly) it.zap != null else !nonZaps || it.zap == null }
            val page = views.take(limit)
            Output.emit(
                mapOf(
                    "address" to TaprootAddress.fromPubKey(me),
                    "count" to page.size,
                    // What to pass to --after for the next page; the explorer's page may end before --limit.
                    "next_after" to (if (page.size < views.size) page.last().tx.txid else txs.lastOrNull { it.confirmations > 0 }?.txid),
                    "transactions" to
                        page.map {
                            mapOf(
                                "txid" to it.tx.txid,
                                "direction" to if (it.isIncoming) "in" else "out",
                                "net_sats" to it.tx.netValueSats,
                                "confirmations" to it.tx.confirmations,
                                "block_time" to it.tx.blockTime,
                                "counterparty_addresses" to it.tx.counterpartyAddresses,
                                "zap" to (it.zap != null),
                                "zap_event_id" to it.zap?.id,
                                "counterparty" to it.counterpartyPubkeyHex(),
                                "comment" to it.zap?.content?.ifBlank { null },
                            )
                        },
                ),
            )
            return 0
        }
    }

    /** `--fee-rate`, or null to use the explorer's. */
    private fun feeRateFlag(args: Args): Double? = args.flag("fee-rate")?.let { requireNotNull(it.toDoubleOrNull()?.takeIf { rate -> rate > 0 && rate.isFinite() }) { "--fee-rate must be a positive number of sat/vB" } }

    private fun maxFeeFlag(args: Args): Long? = args.flag("max-fee")?.let { requireNotNull(it.toLongOrNull()?.takeIf { sats -> sats > 0 }) { "--max-fee must be a positive number of sats" } }

    /** Stops before anything is signed when the previewed fee is over `--max-fee`. */
    private fun checkMaxFee(
        feeSats: Long,
        maxFee: Long?,
    ) {
        if (maxFee != null && feeSats > maxFee) throw CliFailure("fee_too_high", "the fee would be $feeSats sats, over --max-fee $maxFee; nothing was sent")
    }

    private fun insufficient(maxSats: Long) = Output.error("insufficient_funds", "the wallet can send at most $maxSats sats at this fee rate", mapOf("max_sats" to maxSats))

    private suspend fun send(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = setOf("max"))
        val destination = args.positional(0, "address").trim()
        val max = args.bool("max")
        val satsArg = args.positionalOrNull(1)
        val feeRateFlag = feeRateFlag(args)
        val maxFee = maxFeeFlag(args)
        val dryRun = args.bool("dry-run")
        val explorer = args.flag("explorer")
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(2)
        val request = OnchainWithdrawPlanner.parseDestination(destination) ?: return Output.error("bad_args", "not a Bitcoin mainnet address, bitcoin: URI or silent payment address")
        require(!max || satsArg == null) { "give an amount or --max, not both" }
        val typed = satsArg?.let { requireNotNull(it.toLongOrNull()?.takeIf { sats -> sats > 0 }) { "sats must be a positive integer (got '$it')" } }
        require(max || typed != null || request.amountSats != null) { "give an amount in sats, or --max" }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.signer.pubKey
            val backend = ctx.onchainBackend(explorer)
            val funds = funds(me, backend) ?: return explorerFailed()
            val feeRate = feeRateFlag ?: funds.feeRateSatPerVByte
            val amount = if (max) OnchainWithdrawPlanner.maxSendableSats(funds.utxos, feeRate) else typed ?: request.amountSats
            val ready =
                when (val check = OnchainWithdrawPlanner.check(destination, amount, feeRate, me, funds.utxos, ctx.signer.supportsSilentPayments())) {
                    is OnchainWithdrawCheck.Ready -> check
                    is OnchainWithdrawCheck.InsufficientFunds -> return insufficient(check.maxSats)
                    is OnchainWithdrawCheck.BelowDust -> return Output.error("bad_args", "nodes don't relay less than ${check.minSats} sats to this address")
                    OnchainWithdrawCheck.OwnAddress -> return Output.error("bad_args", "this is the wallet's own address")
                    OnchainWithdrawCheck.SilentPaymentUnsupported -> return Output.error("not_supported", "this account's signer can't make silent payments")
                    OnchainWithdrawCheck.NoAmount -> return insufficient(0)
                    OnchainWithdrawCheck.NoAddress, OnchainWithdrawCheck.InvalidAddress -> return Output.error("bad_args", "not a payable Bitcoin mainnet address")
                    OnchainWithdrawCheck.WaitingForFees, OnchainWithdrawCheck.WaitingForBalance -> return explorerFailed()
                }
            val plan =
                mapOf(
                    "to" to ready.destination.display,
                    "amount_sats" to ready.amountSats,
                    "fee_sats" to ready.feeSats,
                    "total_sats" to ready.totalSats,
                    "change_sats" to ready.changeSats,
                    "fee_rate" to feeRate,
                )
            if (dryRun) {
                Output.emit(mapOf("dry_run" to true) + plan)
                return 0
            }
            checkMaxFee(ready.feeSats, maxFee)
            val cap = maxFee ?: ready.feeSats
            val result =
                when (val to = ready.destination) {
                    is WithdrawDestination.Address -> OnchainZapSender.sendToAddress(backend, ctx.signer, me, to.address.address, ready.amountSats, feeRate, cap)
                    is WithdrawDestination.SilentPayment -> OnchainZapSender.sendToSilentPayment(backend, ctx.signer, me, to.address, ready.amountSats, feeRate, cap)
                }
            return report(result) { plan + mapOf("txid" to it.txid, "fee_sats" to it.feeSats, "total_sats" to ready.amountSats + it.feeSats, "change_sats" to it.changeSats) }
        }
    }

    private suspend fun zap(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val mode = args.positional(0, "user or event")
        require(mode == "user" || mode == "event") { "onchain zap <user|event> <target> <sats> [--fee-rate N] [--max-fee SATS] [--comment X] [--dry-run] [--explorer URL]" }
        val target = args.positional(1, mode)
        val satsArg = args.positional(2, "sats")
        val sats = requireNotNull(satsArg.toLongOrNull()?.takeIf { it > 0 }) { "sats must be a positive integer (got '$satsArg')" }
        val feeRateFlag = feeRateFlag(args)
        val maxFee = maxFeeFlag(args)
        val comment = args.flag("comment") ?: ""
        val dryRun = args.bool("dry-run")
        val explorer = args.flag("explorer")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(3)
        if (mode == "event") EventRef.parse(target)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.signer.pubKey
            val zapped = if (mode == "event") ZapReadCommands.locate(ctx, target, timeoutMs) else null
            val splits = zapped?.zapSplitSetup().orEmpty()
            // The app's dialog: pubkey splits are paid in one transaction; an address-only split has no
            // key to pay on-chain and is reported, and our own share is dropped.
            val people = OnchainZapSplitter.prepare(splits.filterIsInstance<ZapSplitSetup>().map { it.pubKeyHex to it.weight }, me)
            val skipped = splits.filterIsInstance<ZapSplitSetupLnAddress>().map { it.lnAddress }
            val recipients = people.ifEmpty { listOf((zapped?.pubKey ?: ctx.requireUserHex(target)) to 1.0) }
            if (recipients.any { it.first == me }) return Output.error("bad_args", "the on-chain wallet can't zap itself")
            val shares =
                try {
                    OnchainZapSplitter.distribute(sats, recipients, OnchainZapBuilder.DUST_THRESHOLD_SATS)
                } catch (e: DustRecipientException) {
                    return Output.error("bad_args", e.message, mapOf("min_sats_each" to e.dustThresholdSats))
                }

            val backend = ctx.onchainBackend(explorer)
            val funds = funds(me, backend) ?: return explorerFailed()
            val feeRate = feeRateFlag ?: funds.feeRateSatPerVByte
            val ready =
                when (val check = OnchainZapPlanner.check(me, shares.map { it.recipientPubKey to it.sats }, feeRate, funds.utxos)) {
                    is OnchainZapCheck.Ready -> check
                    is OnchainZapCheck.InsufficientFunds -> return insufficient(check.maxSats)
                    is OnchainZapCheck.Invalid -> return Output.error("bad_args", check.reason ?: "this payment can't be built")
                    OnchainZapCheck.Incomplete, OnchainZapCheck.WaitingForBalance, OnchainZapCheck.WaitingForFees -> return explorerFailed()
                }
            val plan =
                mapOf(
                    "amount_sats" to sats,
                    "fee_sats" to ready.feeSats,
                    "total_sats" to ready.totalSats,
                    "fee_rate" to feeRate,
                    "recipient" to shares.first().recipientPubKey,
                    "recipients" to shares.map { mapOf("pubkey" to it.recipientPubKey, "amount_sats" to it.sats, "weight" to it.weight) },
                    "unpayable" to skipped.map { mapOf("ln_address" to it) },
                    "zapped_event_id" to zapped?.id,
                )
            if (dryRun) {
                Output.emit(mapOf("dry_run" to true) + plan)
                return 0
            }
            checkMaxFee(ready.feeSats, maxFee)
            val result = sendZap(ctx, backend, shares, feeRate, comment, zapped, maxFee ?: ready.feeSats, timeoutMs)
            return report(result) {
                plan +
                    mapOf(
                        "txid" to it.txid,
                        "receipt_event_id" to it.receiptEventId,
                        "extra_receipt_event_ids" to it.extraReceiptEventIds,
                        "fee_sats" to it.feeSats,
                        "total_sats" to sats + it.feeSats,
                        "change_sats" to it.changeSats,
                    )
            }
        }
    }

    private suspend fun sendZap(
        ctx: Context,
        backend: OnchainBackend,
        shares: List<OnchainZapShare>,
        feeRate: Double,
        comment: String,
        zapped: Event?,
        maxFee: Long,
        timeoutMs: Long,
    ): OnchainZapSendResult {
        val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
        notes.addUsers(shares.map { it.recipientPubKey }, fetchMissing = true)
        val planner = NoteSupport.planner(ctx, notes)
        val hinted = zapped?.let { EventHintBundle(it) }
        return OnchainZapSender.sendSplit(backend, ctx.signer, ctx.signer.pubKey, shares, feeRate, comment, hinted, maxFee) { template ->
            // The receipt goes where the app's broadcaster sends it.
            val signed = ctx.signer.sign(template)
            notes.addMine(signed)
            ctx.publish(signed, planner.computeRelayListToBroadcast(signed))
            signed
        }
    }

    /** The output and exit code of a payment; [sent] gives the fields of one that went out. */
    internal fun report(
        result: OnchainZapSendResult,
        sent: (OnchainZapSendResult.Success) -> Map<String, Any?>,
    ): Int =
        when (result) {
            is OnchainZapSendResult.Success -> {
                Output.emit(sent(result))
                0
            }

            is OnchainZapSendResult.Failure -> {
                val extra = mapOf("stage" to result.stage.name, "reason" to result.error.name, "broadcast_txid" to result.broadcastTxid, "possible_txid" to result.possibleTxid)
                when {
                    result.possibleTxid != null -> PayOutcome.unconfirmed("${result.message}; transaction ${result.possibleTxid} may be in the network. Look it up before you pay again", extra)

                    // A broadcast transaction is money that moved: never let a caller retry it blind.
                    result.broadcastTxid != null -> Output.error("paid_unrecorded", result.message, extra)

                    else -> Output.error("payment_failed", result.message, extra)
                }
            }
        }
}
