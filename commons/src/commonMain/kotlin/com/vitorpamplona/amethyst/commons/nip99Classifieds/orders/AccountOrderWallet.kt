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

import com.vitorpamplona.amethyst.commons.cashu.ops.describeMintError
import com.vitorpamplona.amethyst.commons.cashu.ops.normalizeMintUrl
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.payments.PayerFailure
import com.vitorpamplona.amethyst.commons.notices.InvoicePaymentNotice
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.service.InvoiceOutcome
import com.vitorpamplona.amethyst.commons.service.lnurl.LightningInvoiceResolver
import com.vitorpamplona.amethyst.commons.service.lnurl.LnurlHttpTransport
import com.vitorpamplona.quartz.nip60Cashu.token.CashuTokenB64Parser
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.CancellationException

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

    override suspend fun ecashMint(
        mints: List<String>,
        sats: Long,
    ): String {
        val wallet = account.cashuWalletState
        if (!wallet.hasWallet()) refuse(MarketNotice.EcashRequestUnsupported.Reason.NO_WALLET)
        val accepted = mints.mapTo(HashSet()) { normalizeMintUrl(it) }
        // The fullest mint they take: the likeliest to have the sum and its fees.
        return wallet.tokenEntries.value
            .groupBy { it.content.mint }
            .filterKeys { accepted.isEmpty() || normalizeMintUrl(it) in accepted }
            .mapValues { (_, entries) -> entries.sumOf { it.content.totalAmount() } }
            .filterValues { it >= sats }
            .maxByOrNull { it.value }
            ?.key ?: refuse(MarketNotice.EcashRequestUnsupported.Reason.NO_FUNDS_AT_THEIR_MINTS)
    }

    override suspend fun takeEcash(
        mint: String,
        sats: Long,
        keep: suspend (String) -> Unit,
    ): String =
        try {
            account.cashuWalletState.sendAsToken(mint, sats, onToken = keep).cashuToken
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (mayHaveSpent(mint)) throw e
            throw UserNoticeException(InvoicePaymentNotice.NotPaid(PayerFailure.Unexpected(describeMintError(e))))
        }

    /** The wallet notes what is at stake right before a mint is asked, and drops the note once nothing was made. */
    private suspend fun mayHaveSpent(mint: String): Boolean =
        runCatchingCancellable {
            account.cashuWalletState.ops.unsaved
                .all()
                .values
                .any { it.kind == "send_token" && normalizeMintUrl(it.mint) == normalizeMintUrl(mint) }
        }.getOrDefault(true)

    override suspend fun returnEcash(token: String) {
        val groups = CashuTokenB64Parser.parse(token).orEmpty()
        check(groups.isNotEmpty()) { "The saved ecash can't be read" }
        try {
            groups.forEach {
                account.cashuWalletState.ops
                    .redeemToken(cashuToken = token, proofs = it.proofs, mintUrl = it.mint)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw UserNoticeException(InvoicePaymentNotice.NotPaid(PayerFailure.Unexpected(describeMintError(e))))
        }
    }

    private fun refuse(reason: MarketNotice.EcashRequestUnsupported.Reason): Nothing = throw UserNoticeException(MarketNotice.EcashRequestUnsupported(reason))
}
