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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.orders

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.NwcFailure
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.service.lnurl.LightningInvoiceResolver
import com.vitorpamplona.amethyst.commons.service.lnurl.LnurlHttpTransport
import com.vitorpamplona.amethyst.commons.service.nwc.NwcResult
import com.vitorpamplona.amethyst.commons.service.nwc.NwcWalletService
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Response
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentProblem
import com.vitorpamplona.quartz.nip99Classifieds.orders.checkInvoice
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CompletableDeferred

/** Where the invoice in a merchant's payment request comes from. */
@Immutable
sealed interface InvoiceSource {
    data class Wallet(
        val id: String,
        val name: String,
    ) : InvoiceSource

    data class LightningAddress(
        val address: String,
    ) : InvoiceSource

    /** Made by the merchant in another wallet. */
    data class Written(
        val invoice: String,
    ) : InvoiceSource {
        val bolt11: String get() = invoice.withoutLightningScheme()

        /** Why it can't be sent for [sats], or nothing. */
        fun problems(
            sats: Long,
            now: Long = TimeUtils.now(),
        ): Set<PaymentProblem> = checkInvoice(bolt11, sats, now)
    }
}

/** Makes the invoices a merchant asks to be paid with. */
interface InvoiceMaker {
    /** What can make one, the best first. Empty when the merchant has to bring their own. */
    fun sources(): List<InvoiceSource>

    /**
     * @throws UserNoticeException or [LightningInvoiceResolver.LightningAddressError] when it gives none.
     */
    suspend fun invoice(
        source: InvoiceSource,
        sats: Long,
        expirySeconds: Long,
    ): String
}

/** The account's connected wallet, and its Lightning address. Neither is told what the invoice is for. */
class AccountInvoiceMaker(
    private val account: Account,
    lnurl: LnurlHttpTransport,
) : InvoiceMaker {
    private val addresses = LightningInvoiceResolver(lnurl)

    override fun sources(): List<InvoiceSource> =
        buildList {
            account.settings.editableNwcWallet()?.let { add(InvoiceSource.Wallet(it.id, it.name)) }
            account
                .userProfile()
                .lnAddress()
                ?.trim()
                ?.ifEmpty { null }
                ?.let { add(InvoiceSource.LightningAddress(it)) }
        }

    override suspend fun invoice(
        source: InvoiceSource,
        sats: Long,
        expirySeconds: Long,
    ): String =
        when (source) {
            is InvoiceSource.Written -> {
                source.bolt11
            }

            is InvoiceSource.LightningAddress -> {
                addresses.lnAddressInvoice(source.address, sats * 1000, "", onProgress = {})
            }

            is InvoiceSource.Wallet -> {
                val wallet =
                    account.settings.nwcWallets.value
                        .firstOrNull { it.id == source.id } ?: throw UserNoticeException(MarketNotice.NoInvoiceFromWallet(null))
                walletInvoice(sats, expirySeconds) { request, onTimeout, onResponse -> account.zaps.sendNwcRequestToWallet(wallet.uri, request, onTimeout, onResponse) }
            }
        }
}

/** Asks a wallet for an invoice through [send] and waits for its answer. */
internal suspend fun walletInvoice(
    sats: Long,
    expirySeconds: Long,
    send: suspend (request: Request, onTimeout: () -> Unit, onResponse: (Response?) -> Unit) -> Unit,
): String {
    val answer = CompletableDeferred<NwcResult<String?>>()
    // No description: the wallet's service is a third party, and the request names the order.
    send(
        NwcWalletService.invoiceRequest(sats, null, expirySeconds),
        { answer.complete(NwcResult.TimedOut) },
        { answer.complete(NwcWalletService.parseInvoice(it)) },
    )
    val failure =
        when (val result = answer.await()) {
            is NwcResult.Ok -> result.value?.ifBlank { null }?.let { return it }
            is NwcResult.WalletError -> NwcFailure.Refused(result.message)
            is NwcResult.TimedOut -> NwcFailure.TimedOut
            else -> NwcFailure.Unreadable
        }
    throw UserNoticeException(MarketNotice.NoInvoiceFromWallet(failure))
}
