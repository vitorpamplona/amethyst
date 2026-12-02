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
import kotlinx.coroutines.flow.first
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
        private const val TAG = "WalletToolServer"

        const val LIGHTNING = "lightning"
        const val CASHU = "cashu"
        const val ONCHAIN = "onchain"

        /** Spends the user's ecash, publicly. */
        val ALWAYS_ASK = setOf(SEND_NUTZAP)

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
            )

        val SPEC =
            AssistantToolSpec(
                name = NAME,
                tools = TOOLS,
                readOnly = READ_ONLY_TOOLS,
                alwaysAsk = ALWAYS_ASK,
                brief =
                    "You can read the user's wallets (amethyst-wallet): wallet_balance and wallet_transactions for Lightning (NWC), Cashu and on-chain, " +
                        "make_invoice to receive, and send_nutzap to pay in ecash, which the user approves each time. Never ask for or handle a wallet's " +
                        "connection string: to connect, remove or back up a wallet, open the Wallet screen.",
            )
    }
}

private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.long(key: String) = (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong()

private fun oneLine(text: String): String = text.replace(Regex("\\s+"), " ").trim()
