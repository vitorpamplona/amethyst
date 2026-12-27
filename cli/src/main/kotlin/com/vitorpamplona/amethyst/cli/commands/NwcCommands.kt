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
import com.vitorpamplona.amethyst.cli.CliNwcTransport
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.invoiceResolver
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcConnectionCheck
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcWalletEntryNorm
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.TransactionRowLabels
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.toConnectionString
import com.vitorpamplona.amethyst.commons.notices.InvoiceNotice
import com.vitorpamplona.amethyst.commons.notices.describe
import com.vitorpamplona.amethyst.commons.service.lnurl.LightningInvoiceResolver
import com.vitorpamplona.amethyst.commons.service.nwc.NwcHistoryQuery
import com.vitorpamplona.amethyst.commons.service.nwc.NwcPayment
import com.vitorpamplona.amethyst.commons.service.nwc.NwcResult
import com.vitorpamplona.amethyst.commons.service.nwc.NwcWalletService
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47Client
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcNotificationEvent
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.HoldInvoiceAcceptedNotification
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcTransaction
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcTransactionState
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcTransactionType
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayKeysendMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PaymentReceivedNotification
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PaymentSentNotification
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.TlvRecord
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * `amy nwc …` — NIP-47 Nostr Wallet Connect wallets, through the Wallet screen's own
 * [NwcWalletService]: the same requests, the same encryption and metadata negotiation, the same
 * reading of the answers. Connection secrets are kept like the account key ([AmyNwcStore]).
 */
object NwcCommands {
    val USAGE: String =
        """
        |Nostr Wallet Connect (NIP-47):
        |  nwc add URI [--name N]                     store a nostr+walletconnect:// connection (its
        |                                              secret goes where the account key is kept)
        |  nwc list                                   stored wallets (no secrets)
        |  nwc remove WALLET                          forget a wallet and its secret
        |  nwc export WALLET                          print its connection string (a spending secret)
        |  nwc info [--wallet W] [--timeout SECS]     get_info, and what the wallet publishes it can do
        |  nwc balance [--wallet W] [--timeout SECS]  get_balance, in sats
        |  nwc budget [--wallet W] [--timeout SECS]   get_budget: what the connection may still spend
        |  nwc history [--wallet W] [--offset N]      list_transactions, a page at a time
        |    [--limit N] [--type incoming|outgoing]
        |    [--since TS] [--until TS] [--unpaid]      --unpaid also lists invoices nobody paid
        |    [--zaps-only] [--timeout SECS]            --zaps-only filters the page it got
        |  nwc lookup INVOICE|PAYMENT_HASH [--await]  lookup_invoice: was it paid? --await polls until
        |    [--wallet W] [--timeout SECS]             it settles or fails; exit 124 when it did not
        |  nwc pay BOLT11|LNADDRESS [--sats N]        pay_invoice (a lightning address is resolved
        |    [--wallet W] [--dry-run]                  to an invoice of --sats first; an invoice that
        |    [--timeout SECS]                          names no amount needs --sats). No answer is
        |                                              `payment_unconfirmed` (exit 124): look it up,
        |                                              don't pay it again
        |  nwc keysend NODE_PUBKEY SATS               pay_keysend: pay a node with no invoice
        |    [--tlv TYPE=HEX,…] [--wallet W]
        |    [--dry-run] [--timeout SECS]
        |  nwc invoice SATS [--description S]         make_invoice
        |    [--expiry SECS] [--wallet W]
        |    [--timeout SECS]
        |  nwc listen [--wallet W] [--timeout SECS]   print payment notifications as they come, one
        |    [--since TS]                              JSON object per line
        |  nwc backup status|publish|restore|delete   the encrypted kind:30078 wallet backup the app,
        |                                              Wisp, Sidecar and zap.cooking share
        |
        |  WALLET / W is a wallet's name or id; the first stored wallet when omitted.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "nwc",
            tail,
            "nwc <add|list|remove|export|info|balance|budget|history|lookup|pay|keysend|invoice|listen|backup>",
            help = USAGE,
            routes =
                mapOf(
                    "add" to { rest -> add(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "remove" to { rest -> remove(dataDir, rest) },
                    "export" to { rest -> export(dataDir, rest) },
                    "info" to { rest -> info(dataDir, rest) },
                    "balance" to { rest -> balance(dataDir, rest) },
                    "budget" to { rest -> budget(dataDir, rest) },
                    "history" to { rest -> history(dataDir, rest) },
                    "lookup" to { rest -> lookup(dataDir, rest) },
                    "pay" to { rest -> pay(dataDir, rest) },
                    "keysend" to { rest -> keysend(dataDir, rest) },
                    "invoice" to { rest -> invoice(dataDir, rest) },
                    "listen" to { rest -> listen(dataDir, rest) },
                    "backup" to { rest -> NwcBackupCommands.dispatch(dataDir, rest) },
                ),
        )

    @OptIn(ExperimentalUuidApi::class)
    private fun add(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val raw = args.positional(0, "uri").trim()
        val name = args.flag("name")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        // The add-wallet screen's check: pubkey, relay and secret, and a usable key pair.
        val uri =
            when (val checked = NwcConnectionCheck.check(raw)) {
                is NwcConnectionCheck.Result.Valid -> checked.uri
                is NwcConnectionCheck.Result.Invalid -> return Output.error("bad_args", checked.message)
            }
        val store = AmyNwcStore(dataDir)
        val wallet =
            store.add(Uuid.random().toString(), name?.ifBlank { null } ?: "Lightning Wallet", uri)
                ?: return Output.error("exists", "this wallet connection is already stored")
        Output.emit(describe(wallet))
        return 0
    }

    private fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        val wallets = AmyNwcStore(dataDir).list()
        Output.emit(mapOf("count" to wallets.size, "wallets" to wallets.map(::describe)))
        return 0
    }

    private fun remove(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val which = args.positional(0, "wallet")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val store = AmyNwcStore(dataDir)
        val wallet = store.find(which) ?: return Output.error("not_found", "no stored wallet named $which")
        store.remove(wallet)
        Output.emit(mapOf("removed" to wallet.id, "name" to wallet.name))
        return 0
    }

    private fun export(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val which = args.positional(0, "wallet")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val entry = entry(dataDir, which)
        Output.emit(mapOf("id" to entry.id, "name" to entry.name, "uri" to entry.uri.toConnectionString()))
        return 0
    }

    private suspend fun info(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val which = args.flag("wallet")
        val timeoutMs = args.timeoutMs(DEFAULT_TIMEOUT_SECS)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return withWallet(dataDir, which, timeoutMs) { _, wallet, service ->
            val published = service.capabilities(wallet.uri)
            emitResult(service.info(wallet.uri)) { info ->
                mapOf(
                    "wallet" to wallet.name,
                    "alias" to NwcWalletService.sanitizeAlias(info?.alias),
                    "network" to info?.network,
                    "node_pubkey" to info?.pubkey,
                    "block_height" to info?.block_height,
                    "lud16" to (info?.lud16 ?: wallet.uri.lud16),
                    // What this connection may do, and what the wallet's kind:13194 says of any connection.
                    "methods" to info?.methods.orEmpty(),
                    "notifications" to info?.notifications.orEmpty(),
                    "published_methods" to published?.capabilities().orEmpty(),
                    "published_notifications" to published?.notificationTypes().orEmpty(),
                    "encryption" to published?.encryptionSchemes().orEmpty(),
                    "extensions" to (info?.extensions ?: published?.extensions()).orEmpty(),
                )
            }
        }
    }

    private suspend fun budget(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val which = args.flag("wallet")
        val timeoutMs = args.timeoutMs(DEFAULT_TIMEOUT_SECS)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return withWallet(dataDir, which, timeoutMs) { _, wallet, service ->
            emitResult(service.budget(wallet.uri)) { budget ->
                val total = budget?.total_budget
                val used = budget?.used_budget
                mapOf(
                    "wallet" to wallet.name,
                    // A wallet answers an empty result when the connection has no limit.
                    "limited" to (total != null),
                    "total_sats" to total?.let { it / 1000 },
                    "used_sats" to used?.let { it / 1000 },
                    "left_sats" to total?.let { (it - (used ?: 0L)).coerceAtLeast(0) / 1000 },
                    "renews_at" to budget?.renews_at,
                    "renewal_period" to budget?.renewal_period,
                )
            }
        }
    }

    private fun describe(wallet: AmyNwcStore.Wallet) =
        mapOf(
            "id" to wallet.id,
            "name" to wallet.name,
            "wallet_pubkey" to wallet.pubKeyHex,
            "relay" to wallet.relay,
            "lud16" to wallet.lud16,
        )

    private suspend fun balance(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val which = args.flag("wallet")
        val timeoutMs = args.timeoutMs(DEFAULT_TIMEOUT_SECS)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return withWallet(dataDir, which, timeoutMs) { _, wallet, service ->
            emitResult(service.balanceSats(wallet.uri)) { mapOf("wallet" to wallet.name, "balance_sats" to it) }
        }
    }

    private suspend fun history(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val which = args.flag("wallet")
        val offset = args.intFlag("offset", 0)
        val limit = args.intFlag("limit", NwcWalletService.PAGE_SIZE)
        if (offset < 0 || limit <= 0) return Output.error("bad_args", "--offset must be >= 0 and --limit > 0")
        val type = args.flag("type")?.lowercase()
        require(type == null || type == NwcTransactionType.INCOMING || type == NwcTransactionType.OUTGOING) { "--type is incoming or outgoing" }
        val since = args.flag("since")?.let { requireNotNull(it.toLongOrNull()) { "--since expects unix seconds, got '$it'" } }
        val until = args.flag("until")?.let { requireNotNull(it.toLongOrNull()) { "--until expects unix seconds, got '$it'" } }
        val query = NwcHistoryQuery(type, since, until, args.bool("unpaid"))
        val zapsOnly = args.bool("zaps-only")
        val timeoutMs = args.timeoutMs(DEFAULT_TIMEOUT_SECS)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return withWallet(dataDir, which, timeoutMs) { _, wallet, service ->
            emitResult(service.transactions(wallet.uri, offset, limit, query)) { page ->
                val transactions = page.transactions.filter { !zapsOnly || it.parsedMetadata()?.nostr != null }
                mapOf(
                    "wallet" to wallet.name,
                    "offset" to offset,
                    "count" to transactions.size,
                    "total_count" to page.totalCount,
                    "has_more" to page.hasMore,
                    "transactions" to transactions.map(::describe),
                )
            }
        }
    }

    /** One transaction, with the counterparty the Wallet screen's row names ([TransactionRowLabels]). */
    private fun describe(tx: NwcTransaction): Map<String, Any?> {
        val metadata = tx.parsedMetadata()
        val user = TransactionRowLabels.resolve(tx, "").title as? TransactionRowLabels.Title.User
        val incoming = tx.type == NwcTransactionType.INCOMING
        return mapOf(
            "type" to tx.type,
            "state" to tx.state,
            "amount_sats" to tx.amount?.let { it / 1000 },
            "fees_paid_sats" to tx.fees_paid?.let { it / 1000 },
            "fees_paid_msat" to tx.fees_paid,
            "description" to tx.description,
            "payment_hash" to tx.payment_hash,
            "preimage" to tx.preimage,
            "invoice" to tx.invoice,
            "created_at" to tx.created_at,
            "expires_at" to tx.expires_at,
            "settled_at" to tx.settled_at,
            "zap" to (metadata?.nostr != null),
            "counterparty" to user?.pubkeyHex,
            "counterparty_name" to if (incoming) metadata?.senderDisplayName() else metadata?.recipientIdentifier(),
            "comment" to metadata?.displayComment(),
            "zapped_note_id" to metadata?.zappedNoteId(),
        )
    }

    private suspend fun lookup(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val target = args.positional(0, "invoice or payment hash").trim()
        val which = args.flag("wallet")
        val await = args.bool("await")
        val timeoutMs = args.timeoutMs(if (await) AWAIT_TIMEOUT_SECS else DEFAULT_TIMEOUT_SECS)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        require(Hex.isHexKey(target) || InvoiceInfo.of(target) != null) { "not a BOLT11 invoice nor a 64-hex payment hash" }
        val requestMs = minOf(timeoutMs, DEFAULT_TIMEOUT_SECS * 1000)
        return withWallet(dataDir, which, requestMs) { _, wallet, service ->
            val until = TimeSource.Monotonic.markNow() + timeoutMs.milliseconds
            var result = service.lookup(wallet.uri, target)
            while (await && isOpen(result) && !until.hasPassedNow()) {
                delay(POLL_MS)
                result = service.lookup(wallet.uri, target)
            }
            if (result !is NwcResult.Ok) return@withWallet failure(result)
            val tx = result.value ?: return@withWallet Output.error("bad_response", "the wallet returned no transaction")
            if (await && isOpen(result)) return@withWallet Output.error("timeout", "not settled within ${timeoutMs / 1000}s; it may still settle", mapOf("state" to tx.state))
            Output.emit(mapOf("wallet" to wallet.name, "settled" to isSettled(tx), "failed" to NwcTransactionState.isFailed(tx.state)) + describe(tx))
            0
        }
    }

    /** Wallets older than the `state` field say only when it settled. */
    private fun isSettled(tx: NwcTransaction) = tx.settled_at != null || NwcTransactionState.isSettled(tx.state)

    /** Whether asking again may bring news: no answer this time, or an invoice still open. */
    private fun isOpen(result: NwcResult<NwcTransaction?>): Boolean =
        when (result) {
            NwcResult.TimedOut -> true
            is NwcResult.Ok -> result.value?.let { !isSettled(it) && !NwcTransactionState.isFailed(it.state) } == true
            else -> false
        }

    private suspend fun pay(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val target = args.positional(0, "bolt11 or lightning address").trim()
        val sats = args.flag("sats")?.let { it.toLongOrNull()?.takeIf { s -> s > 0 } ?: return Output.error("bad_args", "--sats must be a positive integer") }
        val which = args.flag("wallet")
        val timeoutMs = args.timeoutMs(DEFAULT_TIMEOUT_SECS)
        val dryRun = args.bool("dry-run")
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(1)
        val isAddress = target.contains('@') || target.lowercase().startsWith("lnurl")
        if (isAddress && sats == null) return Output.error("bad_args", "paying a lightning address needs --sats")
        val given = if (isAddress) null else InvoiceInfo.of(target) ?: return Output.error("bad_args", "not a readable BOLT11 invoice or lightning address")
        if (given != null) {
            if (given.millisats == null && sats == null) return Output.error("bad_args", "this invoice names no amount; pass --sats")
            if (given.millisats != null && sats != null && given.millisats != sats * 1000) return Output.error("bad_args", "this invoice is for ${given.millisats / 1000} sats, not --sats $sats")
            if (given.expiresAt <= TimeUtils.now()) return Output.error("expired", "this invoice expired; ask for a new one", mapOf("expires_at" to given.expiresAt))
        }

        return withWallet(dataDir, which, timeoutMs) { ctx, wallet, service ->
            // The Wallet screen's "send to a lightning address": an invoice of exactly --sats first.
            val bolt11 =
                if (isAddress) {
                    try {
                        ctx.invoiceResolver().lnAddressInvoice(lnAddress = target, milliSats = sats!! * 1000L, message = "", onProgress = {})
                    } catch (e: LightningInvoiceResolver.LightningAddressError) {
                        return@withWallet Output.error("invoice_failed", (e.notice as? InvoiceNotice)?.describe() ?: e.notice.toString())
                    }
                } else {
                    target
                }
            val invoice = given ?: InvoiceInfo.of(bolt11)
            val fields = mapOf("wallet" to wallet.name, "invoice" to bolt11, "amount_sats" to (invoice?.sats ?: sats))
            if (dryRun) {
                Output.emit(mapOf("dry_run" to true) + fields + mapOf("description" to invoice?.description, "expires_at" to invoice?.expiresAt))
                return@withWallet 0
            }
            emitPayment(service.pay(wallet.uri, bolt11, amountMillisats = sats?.takeIf { invoice?.millisats == null }?.let { it * 1000 }), fields, "do not pay this invoice again; `amy nwc lookup` tells what became of it")
        }
    }

    /** What an NWC payment comes to: printed when it was paid, else an error that says whether it may still be. */
    private fun emitPayment(
        result: NwcResult<NwcPayment>,
        fields: Map<String, Any?>,
        advice: String,
    ): Int =
        when {
            result is NwcResult.Ok -> {
                Output.emit(fields + mapOf("paid" to true, "preimage" to result.value.preimage) + PayOutcome.fees(result.value.feesPaidMillisats))
                0
            }

            // An agent retries a failure: a payment nobody answered for may still settle.
            result.isUnconfirmedPayment -> {
                PayOutcome.unconfirmed("${describeFailure(result)}; it may still pay, $advice", fields)
            }

            else -> {
                failure(result)
            }
        }

    private suspend fun keysend(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val node = args.positional(0, "node pubkey").lowercase()
        require(node.length == 66 && Hex.isHex(node)) { "a node's public key is 66 hex characters" }
        val satsArg = args.positional(1, "sats")
        val sats = requireNotNull(satsArg.toLongOrNull()?.takeIf { it > 0 }) { "sats must be a positive integer (got '$satsArg')" }
        val records =
            args.flag("tlv")?.split(',')?.map { pair ->
                val type = pair.substringBefore('=').trim().toLongOrNull()
                val value = pair.substringAfter('=', "").trim()
                require(type != null && type >= 0 && value.isNotEmpty() && Hex.isHex(value)) { "--tlv expects TYPE=HEX[,TYPE=HEX…]" }
                TlvRecord(type, value)
            }
        val which = args.flag("wallet")
        val timeoutMs = args.timeoutMs(DEFAULT_TIMEOUT_SECS)
        val dryRun = args.bool("dry-run")
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(2)
        return withWallet(dataDir, which, timeoutMs) { _, wallet, service ->
            val fields = mapOf("wallet" to wallet.name, "node" to node, "amount_sats" to sats)
            if (dryRun) {
                Output.emit(mapOf("dry_run" to true) + fields)
                return@withWallet 0
            }
            emitPayment(service.keysend(wallet.uri, PayKeysendMethod.create(amount = sats * 1000, pubkey = node, tlvRecords = records)), fields, "check `amy nwc history` before you pay it again")
        }
    }

    /** The fields a zap merges in for one invoice paid through [wallet]; never throws. */
    internal suspend fun settleFields(
        service: NwcWalletService,
        wallet: NwcWalletEntryNorm,
        bolt11: String,
        metadata: Map<String, Any?>? = null,
    ): Map<String, Any?> = payFields(service.pay(wallet.uri, bolt11, metadata = metadata), wallet.name)

    /** A payment's [PayOutcome] fields. */
    internal fun payFields(
        result: NwcResult<NwcPayment>,
        label: String,
    ): Map<String, Any?> =
        when {
            result is NwcResult.Ok -> PayOutcome.paid(label, result.value.preimage, result.value.feesPaidMillisats)
            result.isUnconfirmedPayment -> PayOutcome.unknown("${describeFailure(result)}; it may still pay, do not pay it again")
            else -> PayOutcome.failed(describeFailure(result))
        }

    private suspend fun invoice(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val sats = args.positional(0, "sats").toLongOrNull()?.takeIf { it > 0 } ?: return Output.error("bad_args", "sats must be a positive integer")
        val description = args.flag("description")
        val expiry = args.flag("expiry")?.let { requireNotNull(it.toLongOrNull()?.takeIf { secs -> secs > 0 }) { "--expiry is a positive number of seconds" } }
        val which = args.flag("wallet")
        val timeoutMs = args.timeoutMs(DEFAULT_TIMEOUT_SECS)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return withWallet(dataDir, which, timeoutMs) { _, wallet, service ->
            when (val result = service.makeInvoiceDetails(wallet.uri, sats, description, expiry)) {
                is NwcResult.Ok -> {
                    val made = result.value
                    val invoice = made?.invoice ?: return@withWallet Output.error("bad_response", "the wallet returned no invoice")
                    Output.emit(
                        mapOf(
                            "wallet" to wallet.name,
                            "amount_sats" to sats,
                            "invoice" to invoice,
                            // What `nwc lookup` takes.
                            "payment_hash" to made.payment_hash,
                            "expires_at" to (made.expires_at ?: InvoiceInfo.of(invoice)?.expiresAt),
                        ),
                    )
                    0
                }

                else -> {
                    failure(result)
                }
            }
        }
    }

    /** Prints the wallet's notifications as they arrive, until `--timeout` or Ctrl-C. */
    private suspend fun listen(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val which = args.flag("wallet")
        val timeoutMs = args.timeoutMsOrNull()
        val since = args.flag("since")?.let { requireNotNull(it.toLongOrNull()) { "--since expects unix seconds, got '$it'" } } ?: TimeUtils.now()
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return withWallet(dataDir, which, DEFAULT_TIMEOUT_SECS * 1000) { ctx, wallet, _ ->
            val relay = wallet.uri.relayUri
            if (ctx.dialable(setOf(relay)).isEmpty()) return@withWallet Output.error("relay_unreachable", CliNwcTransport.notDialable(wallet.uri))
            val client = Nip47Client(wallet.uri.pubKeyHex, relay, NostrSignerInternal(KeyPair(checkNotNull(wallet.uri.secret).hexToByteArray())))
            val seen = HashSet<String>()
            val subId = newSubId()
            val listener =
                object : SubscriptionListener {
                    override suspend fun onEvent(
                        event: Event,
                        isLive: Boolean,
                        relay: NormalizedRelayUrl,
                        forFilters: List<Filter>?,
                    ) {
                        if (event !is NwcNotificationEvent || event.pubKey != wallet.uri.pubKeyHex || !event.verify()) return
                        notificationFields(client, event)?.let { fields ->
                            // A wallet sends each one twice, for clients of either encryption.
                            if (seen.add("${fields["notification"]}:${fields["payment_hash"] ?: event.id}")) Output.emit(mapOf("wallet" to wallet.name) + fields)
                        }
                    }
                }
            ctx.client.subscribe(subId, mapOf(relay to listOf(client.notificationsFilter(since))), listener)
            try {
                if (timeoutMs != null) withTimeoutOrNull(timeoutMs) { awaitCancellation() } else awaitCancellation()
            } finally {
                ctx.client.unsubscribe(subId)
            }
            0
        }
    }

    private suspend fun notificationFields(
        client: Nip47Client,
        event: NwcNotificationEvent,
    ): Map<String, Any?>? {
        val notification =
            try {
                client.parseNotification(event)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w("NwcCommands", "could not read notification ${event.id}", e)
                return null
            }
        val fields =
            when (notification) {
                is PaymentReceivedNotification -> notification.notification?.let(::describe)
                is PaymentSentNotification -> notification.notification?.let(::describe)
                is HoldInvoiceAcceptedNotification -> notification.notification?.let { mapOf("invoice" to it.invoice, "payment_hash" to it.payment_hash, "amount_sats" to it.amount?.let { msat -> msat / 1000 }) }
                else -> null
            }
        return mapOf("notification" to notification.notification_type) + fields.orEmpty()
    }

    /** The stored wallet [which] (the first when null) with its secret, or the failure that says why not. */
    internal fun entry(
        dataDir: DataDir,
        which: String?,
    ): NwcWalletEntryNorm {
        val store = AmyNwcStore(dataDir)
        val stored = store.find(which) ?: throw CliFailure("no_wallet", if (which == null) "no NWC wallet stored; run `amy nwc add URI`" else "no stored wallet named $which")
        return when (val usable = store.usable(stored)) {
            is AmyNwcStore.Usable.Ok -> usable.entry
            is AmyNwcStore.Usable.Broken -> throw CliFailure("bad_wallet", usable.message)
        }
    }

    /** Opens the account, resolves [which] and hands its entry and a service to [block]. */
    internal suspend fun withWallet(
        dataDir: DataDir,
        which: String?,
        timeoutMs: Long,
        block: suspend (Context, NwcWalletEntryNorm, NwcWalletService) -> Int,
    ): Int {
        val entry = entry(dataDir, which)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            return block(ctx, entry, NwcWalletService(CliNwcTransport(ctx, timeoutMs)))
        }
    }

    private fun describeFailure(result: NwcResult<*>): String =
        when (result) {
            is NwcResult.WalletError -> result.message ?: result.code ?: "the wallet refused"
            NwcResult.Unreadable -> "the wallet's reply could not be decrypted or parsed"
            is NwcResult.Unrecognized -> "the wallet answered with an unexpected ${result.resultType} reply"
            NwcResult.TimedOut -> "the wallet did not answer in time"
            NwcResult.NotSupported -> "the wallet does not support this method"
            is NwcResult.NotSent -> "not sent: ${result.reason}; nothing was paid"
            is NwcResult.Ok -> "ok"
        }

    private fun failure(result: NwcResult<*>): Int =
        when (result) {
            is NwcResult.WalletError -> {
                Output.error("wallet_error", describeFailure(result), mapOf("code" to result.code))
            }

            NwcResult.TimedOut -> {
                Output.error("timeout", describeFailure(result))
                124
            }

            NwcResult.NotSupported -> {
                Output.error("not_supported", describeFailure(result))
            }

            // Never reached a relay: unlike a timeout, nothing can still pay.
            is NwcResult.NotSent -> {
                Output.error("relay_unreachable", describeFailure(result))
            }

            else -> {
                Output.error("bad_response", describeFailure(result))
            }
        }

    private inline fun <T> emitResult(
        result: NwcResult<T>,
        fields: (T) -> Map<String, Any?>,
    ): Int =
        if (result is NwcResult.Ok) {
            Output.emit(fields(result.value))
            0
        } else {
            failure(result)
        }

    private const val DEFAULT_TIMEOUT_SECS = 30L

    /** How long `lookup --await` waits for someone to pay. */
    private const val AWAIT_TIMEOUT_SECS = 300L
    private const val POLL_MS = 2_000L
}
