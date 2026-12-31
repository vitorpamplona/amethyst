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

import com.vitorpamplona.amethyst.commons.cashu.ops.normalizeMintUrl
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.service.InvoiceOutcome
import com.vitorpamplona.amethyst.commons.service.lnurl.LightningInvoiceResolver
import com.vitorpamplona.amethyst.commons.service.lnurl.LnurlHttpTransport

/** The account's own payers, in the order the user set, and its ecash. */
class AccountOrderWallet(
    private val account: Account,
    lnurl: LnurlHttpTransport,
) : OrderWallet {
    private val invoices = LightningInvoiceResolver(lnurl)

    override fun canPayInvoices() = account.invoicePayments.canPay()

    override suspend fun payInvoice(
        bolt11: String,
        payer: String?,
    ): InvoiceOutcome {
        if (payer == null) return account.invoicePayments.pay(bolt11)
        // Turned off or removed since it was picked: no other wallet takes its place.
        val source = account.invoicePayments.payers().firstOrNull { it.id == payer } ?: return InvoiceOutcome.Refused(null)
        return account.invoicePayments.pay(bolt11, only = source)
    }

    // No comment: the address's server is a third party, and the receipt names the order to the seller.
    override suspend fun invoiceFor(
        lightningAddress: String,
        sats: Long,
    ): String = invoices.lnAddressInvoice(lightningAddress, sats * 1000, "", onProgress = {})

    override suspend fun takeEcash(
        mints: List<String>,
        sats: Long,
    ): EcashSent {
        val wallet = account.cashuWalletState
        if (!wallet.hasWallet()) refuse(MarketNotice.EcashRequestUnsupported.Reason.NO_WALLET)
        val accepted = mints.mapTo(HashSet()) { normalizeMintUrl(it) }
        // The fullest mint they take: the likeliest to have the sum and its fees.
        val mint =
            wallet.tokenEntries.value
                .groupBy { it.content.mint }
                .filterKeys { accepted.isEmpty() || normalizeMintUrl(it) in accepted }
                .mapValues { (_, entries) -> entries.sumOf { it.content.totalAmount() } }
                .filterValues { it >= sats }
                .maxByOrNull { it.value }
                ?.key ?: refuse(MarketNotice.EcashRequestUnsupported.Reason.NO_FUNDS_AT_THEIR_MINTS)
        return EcashSent(mint, wallet.sendAsToken(mint, sats).cashuToken)
    }

    private fun refuse(reason: MarketNotice.EcashRequestUnsupported.Reason): Nothing = throw UserNoticeException(MarketNotice.EcashRequestUnsupported(reason))
}
