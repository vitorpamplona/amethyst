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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.amethyst.commons.cashu.ops.describeMintError
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcSignerState
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcWalletEntryNorm
import com.vitorpamplona.amethyst.commons.model.nipBCOnchainZaps.OnchainBalanceStatus
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.amethyst.commons.wallet.CashuMeltFlowState
import com.vitorpamplona.amethyst.commons.wallet.CashuMintFlowState
import com.vitorpamplona.amethyst.commons.wallet.CashuRedeemFlowState
import com.vitorpamplona.amethyst.commons.wallet.CashuWalletViewModel
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchFirst
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip19Bech32.decodeEventIdAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.GetBalanceMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.GetBalanceSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.IErrorResponseLike
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.ListTransactionsMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.ListTransactionsSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.MakeInvoiceMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.MakeInvoiceSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcTransaction
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Response
import com.vitorpamplona.quartz.nip60Cashu.history.SpendingDirection
import com.vitorpamplona.quartz.nip61Nutzaps.info.NutzapInfoEvent
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.math.abs

/**
 * The user's wallets, as the Wallet screens show them: the Lightning wallets connected over Nostr
 * Wallet Connect (NIP-47), the Cashu wallet (NIP-60) and the on-chain address (NIP-BC). Reading
 * balances and history runs without asking; an invoice to receive asks once; a nutzap spends the
 * user's ecash and asks every time ([alwaysAsks]). Connecting, removing or backing up a wallet
 * stays on the Wallet screens: these tools never see or change a connection's secret.
 */
class WalletToolServer(
    private val accountViewModel: BaseAccountViewModel,
) : HostToolServer {
    override val name = NAME
    override val tools = TOOLS

    private val account get() = accountViewModel.account

    override fun alwaysAsks(tool: String): Boolean = tool in ALWAYS_ASK

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        if (tool in ALWAYS_ASK && !account.isWriteable()) return HostToolResult(READ_ONLY, isError = true)
        return when (tool) {
            BALANCE -> HostToolResult(balances())
            TRANSACTIONS -> transactions(arguments)
            MAKE_INVOICE -> makeInvoice(arguments)
            SEND_NUTZAP -> sendNutzap(arguments)
            CASHU_PAY -> cashuPay(arguments)
            CASHU_RECEIVE_LN -> cashuReceiveLightning(arguments)
            CASHU_RECEIVE_TOKEN -> cashuReceiveToken(arguments)
            else -> HostToolResult("No tool named $tool", isError = true)
        }
    }

    override fun describe(
        tool: String,
        arguments: JsonObject,
    ): String? =
        when (tool) {
            MAKE_INVOICE -> {
                val wallet = account.settings.defaultNwcWallet()
                "Ask ${wallet?.name ?: "your Lightning wallet"} for an invoice of ${arguments.long("sats") ?: "?"} sats" +
                    (arguments.string("description")?.takeIf { it.isNotBlank() }?.let { " (“$it”)" } ?: "") +
                    ", to receive a payment. Nothing is paid."
            }
            SEND_NUTZAP -> {
                val sats = arguments.long("sats") ?: "?"
                val note = arguments.string("note")?.let(::noteIdOf)?.let { account.cache.getNoteIfExists(it) }
                val pubkey = note?.author?.pubkeyHex ?: arguments.string("user")?.let(::userOf)
                val who = pubkey?.let { account.cache.getOrCreateUser(it).toBestDisplayName() } ?: "the note's author"
                val mint = pubkey?.let { account.cashuWalletState.peekNutzapTarget(it)?.mintUrl }
                "Nutzap $sats sats of your Cashu ecash to $who" +
                    (note?.event?.content?.let { " for “${oneLine(it).take(SNIPPET)}”" } ?: "") +
                    (mint?.let { ", from your balance at $it" } ?: "") +
                    ". It is public: anyone can see who sent it." +
                    (arguments.string("comment")?.takeIf { it.isNotBlank() }?.let { "\nComment: $it" } ?: "")
            }
            CASHU_PAY -> {
                val invoice = bolt11Of(arguments.string("invoice"))
                val sats = invoice?.let(::invoiceSats)
                val mint = pickSpendMint(account.cashuWalletState.mintBalances.value, sats ?: 0L, arguments.string("mint"))
                "Pay a Lightning invoice" + (sats?.let { " of ${formatSats(it)} sats" } ?: " (amount unknown)") +
                    " with your Cashu ecash" + (mint?.let { " at $it" } ?: "") + ", plus the mint's Lightning fee (at most its fee reserve)."
            }
            CASHU_RECEIVE_LN -> {
                val mint = pickMint(account.cashuWalletState.mints.value, arguments.string("mint"))
                "Ask ${mint ?: "your Cashu mint"} for an invoice of ${arguments.long("sats") ?: "?"} sats: once it is paid, the mint issues that much ecash " +
                    "to your Cashu wallet. Nothing is paid by you."
            }
            CASHU_RECEIVE_TOKEN -> {
                val token = arguments.string("token")?.trim().orEmpty()
                "Redeem a Cashu token (${token.take(TOKEN_PREVIEW)}…) into your Cashu wallet: the mint swaps it for new ecash only you hold, so whoever had the token can't spend it any more."
            }
            else -> null
        }

    // ---- balances ----------------------------------------------------------------------------

    private suspend fun balances(): String =
        coroutineScope {
            val wallets = account.settings.nwcWallets.value
            val default = account.settings.defaultNwcWallet()
            val nwc = wallets.map { wallet -> async { wallet to nwcBalance(wallet) } }
            val onchain = async { onchainBalance() }
            buildString {
                if (wallets.isEmpty()) {
                    appendLine("Lightning (Nostr Wallet Connect): no wallet connected. The user connects one on the Wallet screen.")
                } else {
                    appendLine("Lightning (Nostr Wallet Connect):")
                    nwc.awaitAll().forEach { (wallet, balance) ->
                        appendLine("- ${wallet.name}${if (wallet.id == default?.id) " (default)" else ""}: $balance")
                    }
                }
                appendLine(cashuBalance())
                onchain.await()?.let { appendLine(it) }
                account.settings.clinkDebitWallets.value
                    .takeIf { it.isNotEmpty() }
                    ?.let { appendLine("CLINK debit connections: ${it.joinToString { d -> d.name }} (they spend from another wallet and show no balance).") }
            }.trim()
        }

    private suspend fun nwcBalance(wallet: NwcWalletEntryNorm): String =
        when (val reply = nwcRequest(wallet, GetBalanceMethod.create())) {
            is NwcReply.Failed -> reply.message
            is NwcReply.Answer ->
                (reply.response as? GetBalanceSuccessResponse)?.let { "${formatSats((it.result?.balance ?: 0L) / 1000L)} sats" }
                    ?: "the wallet answered with something unreadable"
        }

    private fun cashuBalance(): String {
        val cashu = account.cashuWalletState
        if (cashu.walletEvent.value == null) {
            return if (cashu.discovering.value) {
                "Cashu (NIP-60): still looking for the user's wallet on their relays."
            } else {
                "Cashu (NIP-60): no Cashu wallet. The user can create one from the Wallet screen."
            }
        }
        val perMint = cashu.mintBalances.value.filterValues { it > 0 }
        val configured = cashu.mints.value
        return buildString {
            append("Cashu (NIP-60): ${formatSats(cashu.balanceSats.value)} sats")
            if (perMint.isNotEmpty()) {
                append(", at ")
                append(
                    perMint.entries.sortedByDescending { it.value }.joinToString { (mint, sats) ->
                        "$mint ${formatSats(sats)}" + if (mint !in configured) " (a mint not in the wallet's list)" else ""
                    },
                )
            }
            append(". As the app last synced it; opening the Cashu wallet screen checks every mint again.")
        }
    }

    /** The on-chain card's numbers, when the user shows the on-chain wallet. */
    private suspend fun onchainBalance(): String? {
        if (!accountViewModel.settings.uiSettingsFlow.showOnchainWallet.value) return null
        val onchain = account.onchainWalletState
        val address = onchain.address ?: return "On-chain: no address could be derived for this account."
        onchain.refresh()
        withTimeoutOrNull(ONCHAIN_WAIT_MS) { onchain.status.first { it != OnchainBalanceStatus.LOADING } }
        val funds = onchain.funds.value
        return when {
            funds != null ->
                "On-chain ($address): ${formatSats(funds.confirmedSats)} sats confirmed" +
                    if (funds.unconfirmedSats != 0L) ", ${formatSats(funds.unconfirmedSats)} unconfirmed" else ""
            onchain.status.value == OnchainBalanceStatus.UNAVAILABLE -> "On-chain ($address): no block explorer is set up to read it."
            onchain.status.value == OnchainBalanceStatus.ERROR -> "On-chain ($address): the block explorer couldn't be reached."
            else -> "On-chain ($address): still loading."
        }
    }

    // ---- transactions ------------------------------------------------------------------------

    private suspend fun transactions(arguments: JsonObject): HostToolResult {
        val limit = (arguments.long("limit") ?: DEFAULT_LIMIT.toLong()).toInt().coerceIn(1, MAX_LIMIT)
        val sources = sourcesOf(arguments.string("source")) ?: return HostToolResult("source is one of lightning, cashu, onchain or all.", isError = true)
        val parts =
            sources.mapNotNull { which ->
                when (which) {
                    LIGHTNING -> nwcTransactions(limit)
                    CASHU -> cashuTransactions(limit)
                    ONCHAIN -> onchainTransactions(limit)
                    else -> null
                }
            }
        return HostToolResult(parts.joinToString("\n\n"))
    }

    private suspend fun nwcTransactions(limit: Int): String {
        val wallet = account.settings.defaultNwcWallet() ?: return "Lightning: no wallet connected."
        // list_transactions is NWC's extension 05: a wallet that says it lacks it isn't asked (as the Wallet screen does).
        val info = withTimeoutOrNull(NwcSignerState.NIP44_NEGOTIATION_WAIT_MS) { account.nwcInfoCache.currentOrFetch(wallet.uri) }
        if (info?.mayUseExtensionMethod(NwcMethod.LIST_TRANSACTIONS) == false) return "Lightning (${wallet.name}): this wallet doesn't share its history."
        return when (val reply = nwcRequest(wallet, ListTransactionsMethod.create(limit = limit, offset = 0, unpaid = false))) {
            is NwcReply.Failed -> "Lightning (${wallet.name}): ${reply.message}"
            is NwcReply.Answer -> {
                val response = reply.response as? ListTransactionsSuccessResponse ?: return "Lightning (${wallet.name}): the wallet answered with something unreadable."
                val txs =
                    response.result
                        ?.transactions
                        .orEmpty()
                        .take(limit)
                if (txs.isEmpty()) "Lightning (${wallet.name}): no transactions." else "Lightning (${wallet.name}), newest first:\n" + txs.joinToString("\n") { nwcLine(it) }
            }
        }
    }

    private fun nwcLine(tx: NwcTransaction): String {
        val incoming = tx.type == "incoming"
        val metadata = tx.parsedMetadata()
        val zap = metadata?.nostr
        val counterpart = (if (incoming) zap?.pubkeyHex else zap?.recipientPubkeyHex)?.let { nameOf(it) }
        val comment = metadata?.comment ?: tx.displayDescription()
        return "- " + (tx.created_at?.let { agoOf(it) } ?: "?") + " · " +
            (if (incoming) "+" else "-") + formatSats((tx.amount ?: 0L) / 1000L) + " sats" +
            (tx.fees_paid?.takeIf { it > 0 }?.let { " (fee ${it / 1000L})" } ?: "") +
            (if (zap != null) " · zap" else "") +
            (counterpart?.let { if (incoming) " from $it" else " to $it" } ?: "") +
            (comment?.let { " · “${oneLine(it).take(SNIPPET)}”" } ?: "") +
            (tx.state?.takeIf { it != "settled" }?.let { " · $it" } ?: "")
    }

    private suspend fun cashuTransactions(limit: Int): String {
        val cashu = account.cashuWalletState
        if (cashu.walletEvent.value == null) return "Cashu: no Cashu wallet."
        val history =
            cashu.history.value
                .sortedByDescending { it.createdAt }
                .take(limit)
        if (history.isEmpty()) return "Cashu: no history loaded. The Cashu wallet screen loads older entries as it scrolls."
        val lines =
            history.map { entry ->
                // The amount and direction are encrypted to the user, as on the Cashu wallet screen.
                val direction = runCatching { entry.direction(account.signer) }.getOrNull()
                val amount = runCatching { entry.amount(account.signer) }.getOrNull()
                val sender =
                    entry.redeemedReferences().firstNotNullOfOrNull { ref ->
                        (account.cache.getNoteIfExists(ref.eventId)?.event as? NutzapEvent)?.pubKey
                    }
                val sign =
                    when (direction) {
                        SpendingDirection.IN -> "+"
                        SpendingDirection.OUT -> "-"
                        null -> ""
                    }
                "- " + agoOf(entry.createdAt) + " · " + sign + (amount?.let { formatSats(it) } ?: "?") + " sats" +
                    (sender?.let { " · nutzap from ${nameOf(it)}" } ?: "")
            }
        return "Cashu, newest first:\n" + lines.joinToString("\n")
    }

    private suspend fun onchainTransactions(limit: Int): String? {
        if (!accountViewModel.settings.uiSettingsFlow.showOnchainWallet.value) return null
        val address = account.onchainWalletState.address ?: return "On-chain: no address for this account."
        val backend = account.cache.onchainBackend ?: return "On-chain: no block explorer is set up."
        val txs =
            try {
                backend.getTxsForAddress(address, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not read the on-chain transactions", e)
                return "On-chain: the block explorer couldn't be reached."
            }
        if (txs.isEmpty()) return "On-chain ($address): no transactions."
        return "On-chain ($address), newest first:\n" +
            txs.take(limit).joinToString("\n") { tx ->
                "- " + (tx.blockTime?.let { agoOf(it) } ?: "unconfirmed") + " · " +
                    (if (tx.netValueSats >= 0) "+" else "-") + formatSats(abs(tx.netValueSats)) + " sats · " +
                    (if (tx.confirmations > 0) "${tx.confirmations} confirmations" else "in the mempool") + " · txid ${tx.txid}"
            }
    }

    // ---- receive and send --------------------------------------------------------------------

    private suspend fun makeInvoice(arguments: JsonObject): HostToolResult {
        val sats = arguments.long("sats")?.takeIf { it > 0 } ?: return HostToolResult("Give a whole number of sats above zero.", isError = true)
        val wallet = account.settings.defaultNwcWallet() ?: return HostToolResult(NO_NWC, isError = true)
        val description = arguments.string("description")?.takeIf { it.isNotBlank() }
        return when (val reply = nwcRequest(wallet, MakeInvoiceMethod.create(amount = sats * 1000L, description = description))) {
            is NwcReply.Failed -> HostToolResult("${wallet.name} made no invoice: ${reply.message}", isError = true)
            is NwcReply.Answer ->
                (reply.response as? MakeInvoiceSuccessResponse)?.result?.invoice?.let { HostToolResult("Invoice for ${formatSats(sats)} sats from ${wallet.name}:\n$it") }
                    ?: HostToolResult("${wallet.name} answered without an invoice.", isError = true)
        }
    }

    private suspend fun sendNutzap(arguments: JsonObject): HostToolResult {
        val sats = arguments.long("sats")?.takeIf { it > 0 } ?: return HostToolResult("Give a whole number of sats above zero.", isError = true)
        val cashu = account.cashuWalletState
        if (cashu.walletEvent.value == null) return HostToolResult("The user has no Cashu wallet, so there is no ecash to nutzap. zap_note pays over Lightning instead.", isError = true)
        val note: Note? =
            arguments.string("note")?.let { text ->
                val id = noteIdOf(text) ?: return HostToolResult("Could not read the note id $text. Give its note1…, nevent1… or hex id.", isError = true)
                account.cache.getNoteIfExists(id)?.takeIf { it.event != null } ?: return HostToolResult("That note hasn't loaded. Read it first (get_note).", isError = true)
            }
        // Nutzaps are public and cite the note: never one on a private note or a room's message.
        if (note != null && account.refusesPrivateNote(note, "nutzap")) return HostToolResult(PRIVATE_REFUSAL, isError = true)
        val recipient =
            note?.author?.pubkeyHex
                ?: arguments.string("user")?.let(::userOf)
                ?: return HostToolResult("Give the note to nutzap, or the person's npub.", isError = true)
        if (recipient == account.signer.pubKey) return HostToolResult("That is the user's own key: a nutzap to themselves moves nothing.", isError = true)
        loadNutzapInfo(recipient)
        if (cashu.peekNutzapTarget(recipient) == null) {
            return HostToolResult(
                "${nameOf(recipient)} takes no nutzaps on any mint the user holds ecash at (or hasn't said where they take them). Nothing was sent. zap_note pays over Lightning instead.",
                isError = true,
            )
        }
        val zapped = note?.toEventHint<Event>()
        if (note != null && zapped == null) return HostToolResult("That note hasn't loaded. Read it first (get_note).", isError = true)
        // The call both of BaseAccountViewModel's nutzap paths (the zap picker, the profile's Send) make.
        return try {
            cashu.sendNutzap(amountSats = sats, recipientPubKey = recipient, zappedEvent = zapped, message = arguments.string("comment").orEmpty())
            HostToolResult("Nutzapped ${formatSats(sats)} sats to ${nameOf(recipient)}.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Nutzap failed", e)
            HostToolResult("The nutzap failed, nothing was sent: ${describeMintError(e)}", isError = true)
        }
    }

    // ---- Cashu: melt, mint, redeem -----------------------------------------------------------

    /** The Cashu wallet screens' ViewModel, for one flow: the same quote, pay and redeem steps the screens run. */
    private fun cashuFlow(): CashuWalletViewModel = CashuWalletViewModel().also { it.init(accountViewModel) }

    private fun noCashuWallet(): HostToolResult? =
        if (account.cashuWalletState.walletEvent.value == null) {
            HostToolResult("The user has no Cashu wallet. They can create one from the Wallet screen (open_screen Wallet).", isError = true)
        } else {
            null
        }

    /** Pays [invoice] from Cashu ecash (a melt), as the Cashu wallet's Send › Lightning does: quote, then pay. */
    private suspend fun cashuPay(arguments: JsonObject): HostToolResult {
        noCashuWallet()?.let { return it }
        val invoice = bolt11Of(arguments.string("invoice")) ?: return HostToolResult("Give the Lightning invoice (lnbc…).", isError = true)
        val sats = invoiceSats(invoice) ?: return HostToolResult("That invoice names no amount: the mint can only pay invoices with one.", isError = true)
        val balances = account.cashuWalletState.mintBalances.value
        val mint =
            pickSpendMint(balances, sats, arguments.string("mint"))
                ?: return HostToolResult(
                    if (arguments.string("mint").isNullOrBlank()) {
                        "No mint holds ${formatSats(sats)} sats of the user's ecash. Balances: ${balancesLine(balances)}."
                    } else {
                        "The user holds no ecash at ${arguments.string("mint")}. Balances: ${balancesLine(balances)}."
                    },
                    isError = true,
                )
        val flow = cashuFlow()
        flow.startMelt(mint, invoice)
        val quoted =
            withTimeoutOrNull(MINT_TIMEOUT_MS) { flow.meltState.first { it is CashuMeltFlowState.Quoted || it is CashuMeltFlowState.Error } }
                ?: return HostToolResult("$mint didn't quote the payment in time. Nothing was paid.", isError = true)
        if (quoted is CashuMeltFlowState.Error) return HostToolResult("Not paid: ${quoted.message}", isError = true)
        val quote = (quoted as CashuMeltFlowState.Quoted).quote
        flow.confirmMelt()
        val done =
            withTimeoutOrNull(MELT_TIMEOUT_MS) { flow.meltState.first { it is CashuMeltFlowState.Completed || it is CashuMeltFlowState.Error } }
                ?: return HostToolResult(
                    "$mint is still paying the invoice. It may or may not go through: check wallet_balance and wallet_transactions (cashu) before trying again.",
                    isError = true,
                )
        return when (done) {
            is CashuMeltFlowState.Completed ->
                HostToolResult(
                    "Paid ${formatSats(done.paidAmount)} sats from your ecash at $mint, fee ${formatSats(done.fees)} sats (reserve was ${formatSats(quote.feeReserve)})." +
                        (done.preimage?.let { " Preimage: $it" } ?: ""),
                )
            is CashuMeltFlowState.Error -> HostToolResult("Not paid: ${done.message}", isError = true)
            else -> HostToolResult("The payment ended in an unknown state: check wallet_balance.", isError = true)
        }
    }

    /**
     * Receives Lightning sats as Cashu ecash (a mint), as the Cashu wallet's Receive › Lightning does:
     * asks the mint for an invoice, returns it, and keeps checking for the payment so the ecash is
     * issued once it arrives. A quote not paid by then stays pending, and the Cashu wallet screen's
     * pending-quote banner finishes it later.
     */
    private suspend fun cashuReceiveLightning(arguments: JsonObject): HostToolResult {
        noCashuWallet()?.let { return it }
        val sats = arguments.long("sats")?.takeIf { it > 0 } ?: return HostToolResult("Give a whole number of sats above zero.", isError = true)
        val mints = account.cashuWalletState.mints.value
        val mint =
            pickMint(mints, arguments.string("mint"))
                ?: return HostToolResult(
                    if (mints.isEmpty()) "The Cashu wallet has no mint. The user adds one on the Cashu wallet screen." else "Pick a mint of the wallet: ${mints.joinToString(", ")}.",
                    isError = true,
                )
        val flow = cashuFlow()
        flow.startMintFromLightning(mint, sats)
        val quoted =
            withTimeoutOrNull(MINT_TIMEOUT_MS) { flow.mintState.first { it is CashuMintFlowState.AwaitingPayment || it is CashuMintFlowState.Error } }
                ?: return HostToolResult("$mint didn't answer in time. Nothing was requested.", isError = true)
        if (quoted is CashuMintFlowState.Error) return HostToolResult("$mint made no invoice: ${quoted.message}", isError = true)
        val invoice = (quoted as CashuMintFlowState.AwaitingPayment).flow.invoice
        // The receive dialog polls every 3 s while it is open; this keeps polling after the tool returns.
        account.scope.launch {
            repeat(MINT_POLLS) {
                delay(MINT_POLL_MS)
                when (flow.mintState.value) {
                    is CashuMintFlowState.AwaitingPayment -> flow.checkAndCompleteMint()
                    CashuMintFlowState.Completing -> Unit
                    else -> return@launch
                }
            }
        }
        return HostToolResult(
            "Invoice from $mint for ${formatSats(sats)} sats:\n$invoice\n" +
                "Once it is paid the app issues the ecash into the Cashu wallet (it checks for ${MINT_POLLS * MINT_POLL_MS / 60_000} min; after that the " +
                "Cashu wallet screen's pending banner finishes it). wallet_balance shows it when it lands.",
        )
    }

    /** Redeems a `cashuA`/`cashuB` token into the wallet, as the Cashu wallet's Receive › Token does. */
    private suspend fun cashuReceiveToken(arguments: JsonObject): HostToolResult {
        noCashuWallet()?.let { return it }
        val token =
            arguments
                .string("token")
                ?.trim()
                ?.removePrefix("cashu:")
                ?.takeIf { it.isNotEmpty() } ?: return HostToolResult("Give the Cashu token (cashuA… or cashuB…).", isError = true)
        val flow = cashuFlow()
        flow.redeemToken(token)
        val done =
            withTimeoutOrNull(MELT_TIMEOUT_MS) { flow.redeemState.first { it is CashuRedeemFlowState.Completed || it is CashuRedeemFlowState.Error } }
                ?: return HostToolResult("The mint hasn't finished swapping the token. Check wallet_balance before trying again.", isError = true)
        return when (done) {
            is CashuRedeemFlowState.Completed -> HostToolResult("Redeemed ${formatSats(done.amount)} sats into the Cashu wallet.")
            is CashuRedeemFlowState.Error -> HostToolResult("Not redeemed: ${done.message}", isError = true)
            else -> HostToolResult("The redeem ended in an unknown state: check wallet_balance.", isError = true)
        }
    }

    /** The recipient's kind 10019 (where they take nutzaps), from the relays when it hasn't loaded. */
    private suspend fun loadNutzapInfo(pubkey: HexKey) {
        if (account.cache.getOrCreateUser(pubkey).nutzapInfo() != null) return
        val relays = (account.homeRelays.flow.value + account.defaultGlobalRelays.flow.value).take(MAX_FETCH_RELAYS)
        if (relays.isEmpty()) return
        try {
            account.client
                .fetchFirst(FETCH_ID, relays.associateWith { listOf(Filter(kinds = listOf(NutzapInfoEvent.KIND), authors = listOf(pubkey), limit = 1)) }, FETCH_TIMEOUT_MS)
                ?.let { account.cache.justConsume(it, null, wasVerified = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not load the nutzap info of $pubkey", e)
        }
    }

    // ---- NWC plumbing ------------------------------------------------------------------------

    /** What a NIP-47 request came back with. */
    private sealed interface NwcReply {
        class Answer(
            val response: Response,
        ) : NwcReply

        class Failed(
            val message: String,
        ) : NwcReply
    }

    /**
     * One NIP-47 request to [wallet], awaited: the Wallet screen's [AccountZapActions.sendNwcRequestToWallet]
     * call, with the wallet's error, an unreadable answer or no answer in time as [NwcReply.Failed].
     */
    private suspend fun nwcRequest(
        wallet: NwcWalletEntryNorm,
        request: Request,
    ): NwcReply {
        val outcome = CompletableDeferred<NwcReply>()
        val requestId =
            try {
                account.zaps.sendNwcRequestToWallet(
                    wallet.uri,
                    request,
                    onTimeout = { outcome.complete(NwcReply.Failed(NO_ANSWER)) },
                ) { response ->
                    outcome.complete(
                        when (response) {
                            null -> NwcReply.Failed("its answer couldn't be decrypted")
                            is IErrorResponseLike -> NwcReply.Failed(response.errorMessage() ?: "it refused, without a reason")
                            else -> NwcReply.Answer(response)
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "NWC request to ${wallet.name} failed", e)
                return NwcReply.Failed("the request couldn't be sent")
            }
        return withTimeoutOrNull(NWC_TIMEOUT_MS) { outcome.await() } ?: NwcReply.Failed(NO_ANSWER).also { account.zaps.cleanupNwcRequest(requestId) }
    }

    private fun nameOf(pubkey: HexKey): String = account.cache.getUserIfExists(pubkey)?.toBestDisplayName() ?: NPub.create(pubkey)

    companion object {
        const val NAME = "amethyst-wallet"
        const val BALANCE = "wallet_balance"
        const val TRANSACTIONS = "wallet_transactions"
        const val MAKE_INVOICE = "make_invoice"
        const val SEND_NUTZAP = "send_nutzap"
        const val CASHU_PAY = "cashu_pay_invoice"
        const val CASHU_RECEIVE_LN = "cashu_receive_lightning"
        const val CASHU_RECEIVE_TOKEN = "cashu_receive_token"
        private const val TAG = "WalletToolServer"

        const val LIGHTNING = "lightning"
        const val CASHU = "cashu"
        const val ONCHAIN = "onchain"

        /** Spends the user's ecash (a nutzap, a melt), asks a mint for an invoice, or swaps a token into the wallet. */
        val ALWAYS_ASK = setOf(SEND_NUTZAP, CASHU_PAY, CASHU_RECEIVE_LN, CASHU_RECEIVE_TOKEN)

        private const val MINT_TIMEOUT_MS = 30_000L
        private const val MELT_TIMEOUT_MS = 90_000L
        private const val MINT_POLL_MS = 5_000L
        private const val MINT_POLLS = 120
        private const val TOKEN_PREVIEW = 12

        /** The invoice as the mint takes it: trimmed, without a `lightning:` scheme, lower case; null when it isn't a bolt11. */
        fun bolt11Of(text: String?): String? =
            text
                ?.trim()
                ?.removePrefix("lightning:")
                ?.removePrefix("LIGHTNING:")
                ?.lowercase()
                ?.takeIf { it.startsWith("lnbc") || it.startsWith("lntb") || it.startsWith("lntbs") || it.startsWith("lnbcrt") }

        /** The invoice's amount in sats; null when it has none or can't be read. */
        fun invoiceSats(bolt11: String): Long? = runCatching { LnInvoiceUtil.getAmountInSats(bolt11).toLong() }.getOrNull()?.takeIf { it > 0 }

        private fun sameMint(
            a: String,
            b: String,
        ) = a.trim().trimEnd('/').equals(b.trim().trimEnd('/'), ignoreCase = true)

        /** The mint to pay from: the one [wanted] names, if it holds ecash; else the one holding the most, if that covers [neededSats]. */
        fun pickSpendMint(
            balances: Map<String, Long>,
            neededSats: Long,
            wanted: String?,
        ): String? {
            if (!wanted.isNullOrBlank()) return balances.entries.firstOrNull { sameMint(it.key, wanted) && it.value > 0 }?.key
            return balances.entries
                .filter { it.value >= neededSats && it.value > 0 }
                .maxByOrNull { it.value }
                ?.key
        }

        /** The wallet mint [wanted] names; with none named, the wallet's only mint. */
        fun pickMint(
            mints: List<String>,
            wanted: String?,
        ): String? {
            if (!wanted.isNullOrBlank()) return mints.firstOrNull { sameMint(it, wanted) }
            return mints.singleOrNull()
        }

        private fun balancesLine(balances: Map<String, Long>) =
            balances
                .filterValues { it > 0 }
                .entries
                .sortedByDescending { it.value }
                .joinToString(", ") { "${it.key} ${formatSats(it.value)}" }
                .ifEmpty { "none" }

        /** make_invoice is in neither list: it asks once, with "don't ask again" allowed. */
        val READ_ONLY_TOOLS = listOf(BALANCE, TRANSACTIONS)

        private const val DEFAULT_LIMIT = 10
        private const val MAX_LIMIT = 30
        private const val SNIPPET = 80
        private const val MAX_FETCH_RELAYS = 20
        private const val FETCH_ID = "assistant-nutzap-info"
        private const val FETCH_TIMEOUT_MS = 8_000L
        private const val NWC_TIMEOUT_MS = 30_000L
        private const val ONCHAIN_WAIT_MS = 10_000L
        private const val HOUR = 3_600L
        private const val DAY = 86_400L

        private const val READ_ONLY = "This account can't sign: it was opened with a public key only. Nothing was sent."
        private const val NO_NWC = "No Lightning wallet is connected over Nostr Wallet Connect. The user connects one on the Wallet screen (open_screen Wallet)."
        private const val NO_ANSWER = "the wallet didn't answer in time"
        private const val PRIVATE_REFUSAL = "Not sent: a nutzap is public and would cite a private note (a gift-wrapped note or an encrypted room's message)."

        /** Which wallets [source] names; null when it names none. */
        fun sourcesOf(source: String?): List<String>? =
            when (source?.trim()?.lowercase()) {
                null, "", "all" -> listOf(LIGHTNING, CASHU, ONCHAIN)
                LIGHTNING, "nwc", "ln" -> listOf(LIGHTNING)
                CASHU, "ecash", "nip60" -> listOf(CASHU)
                ONCHAIN, "on-chain", "bitcoin", "btc" -> listOf(ONCHAIN)
                else -> null
            }

        /** 1234567 → "1,234,567". */
        fun formatSats(sats: Long): String {
            val digits =
                abs(sats)
                    .toString()
                    .reversed()
                    .chunked(3)
                    .joinToString(",")
                    .reversed()
            return if (sats < 0) "-$digits" else digits
        }

        fun noteIdOf(text: String): String? = decodeEventIdAsHexOrNull(text.trim().removePrefix("nostr:"))

        fun userOf(text: String): String? = decodePublicKeyAsHexOrNull(text.trim().removePrefix("nostr:"))

        private fun agoOf(createdAt: Long): String {
            val seconds = (TimeUtils.now() - createdAt).coerceAtLeast(0)
            return when {
                seconds < HOUR -> "${seconds / 60} min ago"
                seconds < DAY -> "${seconds / HOUR} h ago"
                else -> "${seconds / DAY} d ago"
            }
        }

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        val TOOLS =
            listOf(
                HostTool(
                    BALANCE,
                    "Reads the user's balances, as the Wallet screen shows them: each Lightning wallet connected over Nostr Wallet Connect, the Cashu (NIP-60) wallet per mint, and the on-chain address.",
                    schema("""{"type":"object","properties":{}}"""),
                ),
                HostTool(
                    TRANSACTIONS,
                    "Reads recent payments in and out, newest first: the default Lightning wallet's history (if it shares one), the Cashu wallet's history and on-chain transactions, with who zapped whom when known.",
                    schema(
                        """{"type":"object","properties":{"source":{"type":"string","enum":["all","lightning","cashu","onchain"],"description":"Which wallet; all by default"},"limit":{"type":"integer","minimum":1,"maximum":30,"description":"At most this many per wallet (10 by default)"}}}""",
                    ),
                ),
                HostTool(
                    MAKE_INVOICE,
                    "Asks the user's default Lightning wallet (Nostr Wallet Connect) for a bolt11 invoice to receive sats, and returns it. Nothing is paid.",
                    schema("""{"type":"object","properties":{"sats":{"type":"integer","minimum":1},"description":{"type":"string","description":"What the payer sees"}},"required":["sats"]}"""),
                ),
                HostTool(
                    SEND_NUTZAP,
                    "Sends a nutzap (NIP-61): pays a person, or a note's author, in Cashu ecash from the user's NIP-60 wallet, on a mint the recipient accepts. Public. The user approves each one. Use zap_note for Lightning.",
                    schema(
                        """{"type":"object","properties":{"note":{"type":"string","description":"The note to nutzap: note1…, nevent1… or hex"},"user":{"type":"string","description":"Or the person: npub1…, nprofile1… or hex"},"sats":{"type":"integer","minimum":1},"comment":{"type":"string"}},"required":["sats"]}""",
                    ),
                ),
                HostTool(
                    CASHU_PAY,
                    "Pays a Lightning invoice with the user's Cashu ecash (a melt), as the Cashu wallet's Send to Lightning does: from the mint holding the most, or the one given. " +
                        "The mint adds a small Lightning fee. The user approves each payment. Use pay_invoice for the NWC wallet.",
                    schema("""{"type":"object","properties":{"invoice":{"type":"string","description":"The bolt11 invoice, lnbc…"},"mint":{"type":"string","description":"The mint to pay from (its URL)"}},"required":["invoice"]}"""),
                ),
                HostTool(
                    CASHU_RECEIVE_LN,
                    "Receives sats into the Cashu wallet: asks a mint of the wallet for a Lightning invoice and returns it; once someone pays it, the ecash is issued. " +
                        "Give the mint when the wallet has several. The user approves it.",
                    schema("""{"type":"object","properties":{"sats":{"type":"integer","minimum":1},"mint":{"type":"string","description":"The mint's URL"}},"required":["sats"]}"""),
                ),
                HostTool(
                    CASHU_RECEIVE_TOKEN,
                    "Redeems a Cashu token (cashuA… or cashuB…) someone gave the user into their Cashu wallet; the token's mint must be one of the wallet's. The user approves it.",
                    schema("""{"type":"object","properties":{"token":{"type":"string"}},"required":["token"]}"""),
                ),
            )

        val SPEC =
            AssistantToolSpec(
                name = NAME,
                tools = TOOLS,
                readOnly = READ_ONLY_TOOLS,
                alwaysAsk = ALWAYS_ASK,
                brief =
                    "You can read the user's wallets (amethyst-wallet): wallet_balance and wallet_transactions for Lightning (NWC), Cashu and on-chain, " +
                        "make_invoice to receive, send_nutzap to pay in ecash, and for Cashu cashu_pay_invoice, cashu_receive_lightning and " +
                        "cashu_receive_token, which the user approves each time. Never ask for or handle a wallet's " +
                        "connection string: to connect, remove or back up a wallet, open the Wallet screen.",
            )
    }
}

private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.long(key: String) = (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong()

private fun oneLine(text: String): String = text.replace(Regex("\\s+"), " ").trim()
