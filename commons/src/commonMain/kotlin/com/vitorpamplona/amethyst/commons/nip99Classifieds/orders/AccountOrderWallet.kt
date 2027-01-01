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

import com.vitorpamplona.amethyst.commons.cashu.CashuUnsavedClaims
import com.vitorpamplona.amethyst.commons.cashu.ops.describeMintError
import com.vitorpamplona.amethyst.commons.cashu.ops.normalizeMintUrl
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.NwcReply
import com.vitorpamplona.amethyst.commons.model.payments.PayerFailure
import com.vitorpamplona.amethyst.commons.model.payments.PaymentSource
import com.vitorpamplona.amethyst.commons.notices.InvoicePaymentNotice
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.service.InvoiceOutcome
import com.vitorpamplona.amethyst.commons.service.lnurl.LightningInvoiceResolver
import com.vitorpamplona.amethyst.commons.service.lnurl.LnurlHttpTransport
import com.vitorpamplona.amethyst.commons.service.nwc.NwcTransport
import com.vitorpamplona.amethyst.commons.service.nwc.NwcWalletService
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpException
import com.vitorpamplona.quartz.nip60Cashu.token.CashuTokenB64Parser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/** The account's own payers, in the order the user set, and its ecash. */
class AccountOrderWallet(
    private val account: Account,
    lnurl: LnurlHttpTransport,
) : OrderWallet {
    private val invoices = LightningInvoiceResolver(lnurl)

    override fun canPayInvoices() = account.invoicePayments.canPay()

    /** One wallet at a time, so that [onTry] always names the one that may have paid. */
    override suspend fun payInvoice(
        bolt11: String,
        payer: String?,
        onTry: suspend (payer: String) -> Unit,
    ): InvoiceOutcome {
        var last: PayerFailure? = null
        // One picked and turned off since: no other wallet takes its place.
        for (source in account.invoicePayments.payers().filter { payer == null || it.id == payer }) {
            onTry(source.id)
            val outcome = account.invoicePayments.pay(bolt11, only = source)
            if (outcome !is InvoiceOutcome.Refused) return outcome
            last = outcome.failure ?: last
        }
        return InvoiceOutcome.Refused(last)
    }

    override suspend fun checkInvoice(
        bolt11: String,
        payer: String,
        mayPay: () -> Boolean,
    ): InvoiceOutcome? {
        val source = account.invoicePayments.payers().firstOrNull { it.id == payer } ?: return null
        val again = suspend { if (mayPay()) account.invoicePayments.pay(bolt11, only = source) else null }
        return when (source) {
            is PaymentSource.Nwc -> NwcWalletService(nwc).outcomeOf(source.wallet.uri, bolt11, again)

            // The same service refuses an invoice it paid or is paying.
            is PaymentSource.ClinkDebit -> again().takeIf { it !is InvoiceOutcome.Refused }

            // A melt can go to another mint, which is another payer.
            is PaymentSource.Cashu -> null
        }
    }

    private val nwc =
        object : NwcTransport {
            override suspend fun send(
                wallet: Nip47WalletConnect.Nip47URINorm,
                request: Request,
            ): NwcReply {
                val reply = CompletableDeferred<NwcReply>()
                account.zaps.sendNwcRequestToWallet(wallet, request, onTimeout = { reply.complete(NwcReply.TimedOut) }) { reply.complete(NwcReply.Answered(it)) }
                return reply.await()
            }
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
        account.cashuWalletState.ops.unsaved.takingToken(mint) {
            account.cashuWalletState.sendAsToken(mint, sats, onToken = keep).cashuToken
        }

    override suspend fun returnEcash(token: String) {
        val groups = CashuTokenB64Parser.parse(token).orEmpty()
        check(groups.isNotEmpty()) { "The saved ecash can't be read" }
        try {
            groups.forEach {
                try {
                    account.cashuWalletState.ops
                        .redeemToken(cashuToken = token, proofs = it.proofs, mintUrl = it.mint)
                } catch (e: MintHttpException) {
                    // Nobody else ever had it: an earlier try took it back and died before it could say so.
                    if (e.code != TOKEN_ALREADY_SPENT) throw e
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw UserNoticeException(InvoicePaymentNotice.NotPaid(PayerFailure.Unexpected(describeMintError(e))))
        }
    }

    private fun refuse(reason: MarketNotice.EcashRequestUnsupported.Reason): Nothing = throw UserNoticeException(MarketNotice.EcashRequestUnsupported(reason))

    private companion object {
        /** NUT error code: the proofs were used. */
        const val TOKEN_ALREADY_SPENT = 11001
    }
}

/**
 * Runs [send], which takes a token out of the wallet at [mint]. It throws a [UserNoticeException] when nothing
 * left the wallet, and what [send] threw when this try may have taken something. An older try that never got
 * its answer says nothing about this one.
 */
internal suspend fun CashuUnsavedClaims.takingToken(
    mint: String,
    send: suspend () -> String,
): String {
    val before = unansweredTokens(mint)
    return try {
        send()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (unansweredTokens(mint) != before) throw e
        throw UserNoticeException(InvoicePaymentNotice.NotPaid(PayerFailure.Unexpected(describeMintError(e))))
    }
}
