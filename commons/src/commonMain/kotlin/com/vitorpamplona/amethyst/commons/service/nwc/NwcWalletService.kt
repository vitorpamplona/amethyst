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
package com.vitorpamplona.amethyst.commons.service.nwc

import com.vitorpamplona.amethyst.commons.model.NwcReply
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcWalletEntryNorm
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcInfoEvent
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.GetBalanceMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.GetBalanceSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.GetBudgetMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.GetBudgetSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.GetInfoMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.GetInfoSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.IErrorResponseLike
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.ListTransactionsMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.ListTransactionsSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.LookupInvoiceMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.LookupInvoiceSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.MakeInvoiceMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.MakeInvoiceSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcErrorResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcTransaction
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceErrorResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceParams
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayKeysendMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayKeysendSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Response
import com.vitorpamplona.quartz.utils.Hex

/**
 * One NIP-47 round-trip to one wallet: send [request] and wait for its decrypted answer
 * ([NwcReply.Answered], whose response is null when it could not be read) or give up
 * ([NwcReply.TimedOut]). Throws only when nothing could be sent: [NwcNotSentException] when the
 * request provably reached no relay, which [NwcWalletService] reports as [NwcResult.NotSent]
 * (safe to retry, unlike a timeout). The app's is
 * `AccountZapActions.sendNwcRequestToWallet` (with its spoof tracking); amy's is a relay
 * round-trip over `Nip47Client`.
 */
interface NwcTransport {
    suspend fun send(
        wallet: Nip47WalletConnect.Nip47URINorm,
        request: Request,
    ): NwcReply

    /** The wallet's kind-13194 info event, or null when unknown. */
    suspend fun info(wallet: Nip47WalletConnect.Nip47URINorm): NwcInfoEvent? = null
}

/** The request reached no relay (none could be dialed), so the wallet never saw it. */
class NwcNotSentException(
    message: String,
) : Exception(message)

/** What a wallet answered, read: the value, or which way it went wrong. */
sealed interface NwcResult<out T> {
    data class Ok<T>(
        val value: T,
    ) : NwcResult<T>

    /** The wallet refused, with its message and error code when it sent them. */
    data class WalletError(
        val message: String?,
        val code: String?,
    ) : NwcResult<Nothing>

    /** The wallet answered, but the reply could not be decrypted or parsed. */
    data object Unreadable : NwcResult<Nothing>

    /** The wallet answered with a result of another kind ([resultType]). */
    data class Unrecognized(
        val resultType: String,
    ) : NwcResult<Nothing>

    /** No answer in time. For a payment: unknown whether it went through; never retry blindly. */
    data object TimedOut : NwcResult<Nothing>

    /** The request was never sent ([NwcNotSentException]): nothing was paid, a retry is safe. */
    data class NotSent(
        val reason: String,
    ) : NwcResult<Nothing>

    /** The wallet does not offer the method. */
    data object NotSupported : NwcResult<Nothing>

    /**
     * For a payment: true when it may have gone through although nothing says so, because the
     * wallet did not answer or its answer could not be read. Never pay again on one of these.
     */
    val isUnconfirmedPayment: Boolean get() = this is TimedOut || this is Unreadable || this is Unrecognized
}

/** What a wallet reports of a payment it made. */
data class NwcPayment(
    val preimage: String?,
    val feesPaidMillisats: Long?,
)

/** Which transactions a history page asks for; null fields are not sent. */
data class NwcHistoryQuery(
    val type: String? = null,
    val since: Long? = null,
    val until: Long? = null,
    /** Also the invoices nobody paid. */
    val unpaid: Boolean = false,
)

/**
 * The NWC wallet operations behind the Wallet screen and `amy nwc`: balance, info, the
 * transaction history in pages, paying an invoice and making one. The ViewModel keeps its
 * state mapping and timers; how each request is built and each answer read lives here, so
 * amy reads a wallet the way the app does.
 */
class NwcWalletService(
    private val transport: NwcTransport,
) {
    /** One page of the history: [transactions] from [offset], and whether more follow. */
    data class TransactionPage(
        val transactions: List<NwcTransaction>,
        val totalCount: Long?,
        val hasMore: Boolean,
    )

    suspend fun balanceSats(wallet: Nip47WalletConnect.Nip47URINorm): NwcResult<Long> = request(wallet, balanceRequest(), ::parseBalance)

    suspend fun alias(wallet: Nip47WalletConnect.Nip47URINorm): NwcResult<String?> = request(wallet, infoRequest(), ::parseAlias)

    suspend fun transactions(
        wallet: Nip47WalletConnect.Nip47URINorm,
        offset: Int = 0,
        limit: Int = PAGE_SIZE,
        query: NwcHistoryQuery = NwcHistoryQuery(),
    ): NwcResult<TransactionPage> {
        if (!mayListTransactions(transport.info(wallet))) return NwcResult.NotSupported
        return request(wallet, transactionsRequest(offset, limit, query)) { parseTransactions(it, offset, limit) }
    }

    /** Pays [bolt11]; the value is the preimage when the wallet returned one. */
    suspend fun payInvoice(
        wallet: Nip47WalletConnect.Nip47URINorm,
        bolt11: String,
        metadata: Map<String, Any?>? = null,
    ): NwcResult<String?> = request(wallet, PayInvoiceMethod.create(bolt11, metadata), ::parsePayment)

    /** [payInvoice] with the fee the wallet reports. [amountMillisats] only for an invoice that names no amount. */
    suspend fun pay(
        wallet: Nip47WalletConnect.Nip47URINorm,
        bolt11: String,
        amountMillisats: Long? = null,
        metadata: Map<String, Any?>? = null,
    ): NwcResult<NwcPayment> = request(wallet, PayInvoiceMethod(PayInvoiceParams(bolt11, amountMillisats, metadata)), ::parsePaymentDetails)

    /** Pays a node directly, with no invoice (NWC-04). */
    suspend fun keysend(
        wallet: Nip47WalletConnect.Nip47URINorm,
        keysend: PayKeysendMethod,
    ): NwcResult<NwcPayment> {
        if (transport.info(wallet)?.mayUseExtensionMethod(NwcMethod.PAY_KEYSEND) == false) return NwcResult.NotSupported
        return request(wallet, keysend, ::parseKeysend)
    }

    /** The wallet's record of an invoice, named by the invoice or its payment hash. The value is null when it sent none. */
    suspend fun lookup(
        wallet: Nip47WalletConnect.Nip47URINorm,
        invoiceOrHash: String,
    ): NwcResult<NwcTransaction?> = request(wallet, lookupRequest(invoiceOrHash), ::parseLookup)

    /** Everything `get_info` says. */
    suspend fun info(wallet: Nip47WalletConnect.Nip47URINorm): NwcResult<GetInfoSuccessResponse.GetInfoResult?> = request(wallet, infoRequest(), ::parseInfo)

    /** What the connection may still spend. */
    suspend fun budget(wallet: Nip47WalletConnect.Nip47URINorm): NwcResult<GetBudgetSuccessResponse.GetBudgetResult?> = request(wallet, GetBudgetMethod.create(), ::parseBudget)

    /** The capabilities the wallet publishes (kind 13194), or null when it published none. */
    suspend fun capabilities(wallet: Nip47WalletConnect.Nip47URINorm): NwcInfoEvent? = transport.info(wallet)

    /** Asks the wallet for an invoice of [amountSats]; the value is null when it sent none. */
    suspend fun makeInvoice(
        wallet: Nip47WalletConnect.Nip47URINorm,
        amountSats: Long,
        description: String? = null,
    ): NwcResult<String?> = request(wallet, invoiceRequest(amountSats, description), ::parseInvoice)

    /** [makeInvoice] with what else the wallet says of it: the payment hash and when it expires. */
    suspend fun makeInvoiceDetails(
        wallet: Nip47WalletConnect.Nip47URINorm,
        amountSats: Long,
        description: String? = null,
        expirySeconds: Long? = null,
    ): NwcResult<NwcTransaction?> = request(wallet, invoiceRequest(amountSats, description, expirySeconds), ::parseInvoiceDetails)

    private suspend inline fun <T> request(
        wallet: Nip47WalletConnect.Nip47URINorm,
        request: Request,
        parse: (Response?) -> NwcResult<T>,
    ): NwcResult<T> {
        val reply =
            try {
                transport.send(wallet, request)
            } catch (e: NwcNotSentException) {
                return NwcResult.NotSent(e.message ?: "the request reached no relay")
            }
        return when (reply) {
            NwcReply.TimedOut -> NwcResult.TimedOut
            is NwcReply.Answered -> parse(reply.response)
        }
    }

    companion object {
        /** History page size the Wallet screen loads. */
        const val PAGE_SIZE = 20

        /**
         * The wallet a per-wallet action uses: the one the user selected, else the NWC wallet
         * the payment order pays from first, else the first configured.
         */
        fun pickWallet(
            wallets: List<NwcWalletEntryNorm>,
            selectedId: String?,
            payingId: String?,
        ): NwcWalletEntryNorm? {
            val id = selectedId ?: payingId ?: wallets.firstOrNull()?.id ?: return null
            return wallets.firstOrNull { it.id == id }
        }

        fun balanceRequest(): Request = GetBalanceMethod.create()

        fun infoRequest(): Request = GetInfoMethod.create()

        fun transactionsRequest(
            offset: Int,
            limit: Int = PAGE_SIZE,
            query: NwcHistoryQuery = NwcHistoryQuery(),
        ): Request =
            ListTransactionsMethod.create(
                from = query.since,
                until = query.until,
                limit = limit,
                offset = offset,
                unpaid = query.unpaid,
                type = query.type,
            )

        fun lookupRequest(invoiceOrHash: String): Request = if (invoiceOrHash.length == 64 && Hex.isHex64(invoiceOrHash)) LookupInvoiceMethod.createByHash(invoiceOrHash.lowercase()) else LookupInvoiceMethod.createByInvoice(invoiceOrHash)

        fun invoiceRequest(
            amountSats: Long,
            description: String?,
            expirySeconds: Long? = null,
        ): Request = MakeInvoiceMethod.create(amount = amountSats * 1000L, description = description, expiry = expirySeconds)

        /**
         * list_transactions lives in the NWC-05 extension. Only a wallet that publishes an
         * `extensions` tag without 05 (and without the method in its content) is skipped;
         * legacy wallets, and wallets whose info is unknown, are still asked.
         */
        fun mayListTransactions(info: NwcInfoEvent?): Boolean = info?.mayUseExtensionMethod(NwcMethod.LIST_TRANSACTIONS) != false

        /** A wallet alias worth showing: blank and "n/a" are not names. */
        fun sanitizeAlias(alias: String?): String? = alias?.trim()?.takeIf { it.isNotEmpty() && !it.equals("n/a", ignoreCase = true) }

        private fun <T> failure(response: Response?): NwcResult<T> =
            when (response) {
                null -> NwcResult.Unreadable
                is NwcErrorResponse -> NwcResult.WalletError(response.error?.message, response.error?.code?.name)
                is PayInvoiceErrorResponse -> NwcResult.WalletError(response.error?.message, response.error?.code?.name)
                is IErrorResponseLike -> NwcResult.WalletError(response.errorMessage(), null)
                else -> NwcResult.Unrecognized(response.resultType)
            }

        /** The balance in whole sats (the wallet reports msats). */
        fun parseBalance(response: Response?): NwcResult<Long> = if (response is GetBalanceSuccessResponse) NwcResult.Ok((response.result?.balance ?: 0L) / 1000L) else failure(response)

        fun parseAlias(response: Response?): NwcResult<String?> = if (response is GetInfoSuccessResponse) NwcResult.Ok(sanitizeAlias(response.result?.alias)) else failure(response)

        /**
         * A history page read at [offset]. More follow while the wallet's `total_count` is
         * above what has been read, or, when it sends none, while pages come back full.
         */
        fun parseTransactions(
            response: Response?,
            offset: Int,
            limit: Int = PAGE_SIZE,
        ): NwcResult<TransactionPage> {
            if (response !is ListTransactionsSuccessResponse) return failure(response)
            val txs = response.result?.transactions ?: emptyList()
            val total = response.result?.total_count
            val hasMore = if (total != null) offset + txs.size < total else txs.size >= limit
            return NwcResult.Ok(TransactionPage(txs, total, hasMore))
        }

        fun parseInfo(response: Response?): NwcResult<GetInfoSuccessResponse.GetInfoResult?> = if (response is GetInfoSuccessResponse) NwcResult.Ok(response.result) else failure(response)

        fun parseBudget(response: Response?): NwcResult<GetBudgetSuccessResponse.GetBudgetResult?> = if (response is GetBudgetSuccessResponse) NwcResult.Ok(response.result) else failure(response)

        fun parseLookup(response: Response?): NwcResult<NwcTransaction?> = if (response is LookupInvoiceSuccessResponse) NwcResult.Ok(response.result) else failure(response)

        fun parsePaymentDetails(response: Response?): NwcResult<NwcPayment> = if (response is PayInvoiceSuccessResponse) NwcResult.Ok(NwcPayment(response.result?.preimage, response.result?.fees_paid)) else failure(response)

        fun parseKeysend(response: Response?): NwcResult<NwcPayment> = if (response is PayKeysendSuccessResponse) NwcResult.Ok(NwcPayment(response.result?.preimage, response.result?.fees_paid)) else failure(response)

        fun parseInvoiceDetails(response: Response?): NwcResult<NwcTransaction?> = if (response is MakeInvoiceSuccessResponse) NwcResult.Ok(response.result) else failure(response)

        fun parsePayment(response: Response?): NwcResult<String?> = if (response is PayInvoiceSuccessResponse) NwcResult.Ok(response.result?.preimage) else failure(response)

        fun parseInvoice(response: Response?): NwcResult<String?> = if (response is MakeInvoiceSuccessResponse) NwcResult.Ok(response.result?.invoice) else failure(response)
    }
}
