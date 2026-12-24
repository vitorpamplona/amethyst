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
import com.vitorpamplona.amethyst.cli.CliNwcTransport
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.invoiceResolver
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcConnectionCheck
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcWalletEntryNorm
import com.vitorpamplona.amethyst.commons.notices.InvoiceNotice
import com.vitorpamplona.amethyst.commons.notices.describe
import com.vitorpamplona.amethyst.commons.service.lnurl.LightningInvoiceResolver
import com.vitorpamplona.amethyst.commons.service.nwc.NwcResult
import com.vitorpamplona.amethyst.commons.service.nwc.NwcWalletService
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
        |  nwc balance [--wallet W] [--timeout SECS]  get_balance, in sats
        |  nwc history [--wallet W] [--offset N]      list_transactions, a page at a time
        |    [--limit N] [--timeout SECS]
        |  nwc pay BOLT11|LNADDRESS [--sats N]        pay_invoice (a lightning address is resolved
        |    [--wallet W] [--timeout SECS]              to an invoice of --sats first)
        |  nwc invoice SATS [--description S]         make_invoice
        |    [--wallet W] [--timeout SECS]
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
            "nwc <add|list|remove|balance|history|pay|invoice>",
            help = USAGE,
            routes =
                mapOf(
                    "add" to { rest -> add(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "remove" to { rest -> remove(dataDir, rest) },
                    "balance" to { rest -> balance(dataDir, rest) },
                    "history" to { rest -> history(dataDir, rest) },
                    "pay" to { rest -> pay(dataDir, rest) },
                    "invoice" to { rest -> invoice(dataDir, rest) },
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
        Args(rest).rejectUnknown()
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
        val store = AmyNwcStore(dataDir)
        val wallet = store.find(which) ?: return Output.error("not_found", "no stored wallet named $which")
        store.remove(wallet)
        Output.emit(mapOf("removed" to wallet.id, "name" to wallet.name))
        return 0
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
        val timeoutMs = args.timeoutMs(DEFAULT_TIMEOUT_SECS)
        args.rejectUnknown()
        return withWallet(dataDir, which, timeoutMs) { _, wallet, service ->
            emitResult(service.transactions(wallet.uri, offset, limit)) { page ->
                mapOf(
                    "wallet" to wallet.name,
                    "offset" to offset,
                    "count" to page.transactions.size,
                    "total_count" to page.totalCount,
                    "has_more" to page.hasMore,
                    "transactions" to
                        page.transactions.map { tx ->
                            mapOf(
                                "type" to tx.type,
                                "state" to tx.state,
                                "amount_sats" to tx.amount?.let { it / 1000 },
                                "fees_paid_sats" to tx.fees_paid?.let { it / 1000 },
                                "description" to tx.description,
                                "payment_hash" to tx.payment_hash,
                                "invoice" to tx.invoice,
                                "created_at" to tx.created_at,
                                "settled_at" to tx.settled_at,
                                "zap" to (tx.parsedMetadata()?.nostr != null),
                            )
                        },
                )
            }
        }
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
        args.rejectUnknown()
        val isAddress = target.contains('@') || target.lowercase().startsWith("lnurl")
        if (isAddress && sats == null) return Output.error("bad_args", "paying a lightning address needs --sats")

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
            when (val result = service.payInvoice(wallet.uri, bolt11)) {
                is NwcResult.Ok -> {
                    Output.emit(mapOf("wallet" to wallet.name, "invoice" to bolt11, "paid" to true, "preimage" to result.value))
                    0
                }

                // An agent retries a failure: a payment nobody answered for may still settle.
                NwcResult.TimedOut -> {
                    Output.error("payment_unconfirmed", "the wallet did not answer in time; it may still pay, do not pay this invoice again")
                    124
                }

                else -> {
                    failure(result)
                }
            }
        }
    }

    /** The fields a zap merges in for one invoice paid through [wallet]; never throws. */
    internal suspend fun settleFields(
        service: NwcWalletService,
        wallet: NwcWalletEntryNorm,
        bolt11: String,
        metadata: Map<String, Any?>? = null,
    ): Map<String, Any?> =
        when (val result = service.payInvoice(wallet.uri, bolt11, metadata)) {
            is NwcResult.Ok -> mapOf("paid" to true, "preimage" to result.value, "paid_with" to wallet.name)
            NwcResult.TimedOut -> mapOf("paid" to false, "pay_unconfirmed" to true, "pay_error" to "the wallet did not answer in time; it may still pay, do not pay this invoice again")
            else -> mapOf("paid" to false, "pay_error" to describeFailure(result))
        }

    private suspend fun invoice(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val sats = args.positional(0, "sats").toLongOrNull()?.takeIf { it > 0 } ?: return Output.error("bad_args", "sats must be a positive integer")
        val description = args.flag("description")
        val which = args.flag("wallet")
        val timeoutMs = args.timeoutMs(DEFAULT_TIMEOUT_SECS)
        args.rejectUnknown()
        return withWallet(dataDir, which, timeoutMs) { _, wallet, service ->
            when (val result = service.makeInvoice(wallet.uri, sats, description)) {
                is NwcResult.Ok -> {
                    val invoice = result.value ?: return@withWallet Output.error("bad_response", "the wallet returned no invoice")
                    Output.emit(mapOf("wallet" to wallet.name, "amount_sats" to sats, "invoice" to invoice))
                    0
                }

                else -> {
                    failure(result)
                }
            }
        }
    }

    /** Opens the account, resolves [which] and hands its entry and a service to [block]. */
    internal suspend fun withWallet(
        dataDir: DataDir,
        which: String?,
        timeoutMs: Long,
        block: suspend (Context, NwcWalletEntryNorm, NwcWalletService) -> Int,
    ): Int {
        val store = AmyNwcStore(dataDir)
        val stored = store.find(which) ?: return Output.error("no_wallet", if (which == null) "no NWC wallet stored; run `amy nwc add URI`" else "no stored wallet named $which")
        val entry =
            when (val usable = store.usable(stored)) {
                is AmyNwcStore.Usable.Ok -> usable.entry
                is AmyNwcStore.Usable.Broken -> return Output.error("bad_wallet", usable.message)
            }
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
}
