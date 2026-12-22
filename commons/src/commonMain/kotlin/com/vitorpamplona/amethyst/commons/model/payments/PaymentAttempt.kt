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
package com.vitorpamplona.amethyst.commons.model.payments

import com.vitorpamplona.amethyst.commons.cashu.ops.describe
import com.vitorpamplona.amethyst.commons.notices.CashuMeltNotice
import com.vitorpamplona.amethyst.commons.notices.NutzapNotice
import com.vitorpamplona.amethyst.commons.notices.NwcFailure
import com.vitorpamplona.quartz.experimental.clink.common.GfyErrorCode
import com.vitorpamplona.quartz.experimental.clink.debits.DebitResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.IErrorResponseLike
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcErrorCode
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcErrorResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceErrorResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceSuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Response

/** Why one payer did not pay, in its own terms; each payment path words it for its screen. */
sealed interface PayerFailure {
    data class Nwc(
        val failure: NwcFailure,
    ) : PayerFailure

    data class ClinkDebit(
        val detail: String?,
    ) : PayerFailure

    data class CashuMelt(
        val notice: CashuMeltNotice,
    ) : PayerFailure

    data class Nutzap(
        val notice: NutzapNotice,
    ) : PayerFailure

    /** A payer that failed in a way none of the above names; [detail] is the technical text. */
    data class Unexpected(
        val detail: String,
    ) : PayerFailure
}

/**
 * The payer's own words for why it did not pay, untranslated: for callers that hand text to
 * another program (a napplet, an assistant). Screens word it with `PayerFailure.loadText`.
 */
fun PayerFailure.describe(): String =
    when (this) {
        is PayerFailure.Nwc -> {
            when (val f = failure) {
                is NwcFailure.Refused -> f.message ?: "The wallet refused the payment."
                NwcFailure.Unreadable -> "The wallet's reply could not be read."
                NwcFailure.TimedOut -> "The wallet did not answer in time."
            }
        }

        is PayerFailure.ClinkDebit -> {
            detail ?: "The debit wallet did not answer."
        }

        is PayerFailure.CashuMelt -> {
            notice.describe()
        }

        is PayerFailure.Nutzap -> {
            notice.toString()
        }

        is PayerFailure.Unexpected -> {
            detail
        }
    }

/**
 * What one payer's attempt at one invoice says about the money. Only [Refused] lets another
 * payer try: a second payer after [Unclear] could pay the recipient twice.
 */
sealed interface PaymentAttempt {
    /** Paid; [preimage] proves it when the payer returned one. */
    data class Paid(
        val preimage: String? = null,
    ) : PaymentAttempt

    /** Paid, but something after it failed (a melt that could not be recorded): reported, never retried. */
    data class PaidWithNotice(
        val failure: PayerFailure,
    ) : PaymentAttempt

    /** The payer refused before any money moved: the next payer may try. */
    data class Refused(
        val failure: PayerFailure,
    ) : PaymentAttempt

    /**
     * The payer cannot take this item at all (a recipient who takes no ecash, a share with no
     * invoice to pay): nothing was sent, the next payer tries, and the reason an earlier payer
     * gave still stands.
     */
    data object NotApplicable : PaymentAttempt

    /** The payment may have gone through, or may still: no other payer tries. */
    data class Unclear(
        val failure: PayerFailure,
    ) : PaymentAttempt
}

/**
 * Sorts each payer's answer into [PaymentAttempt]. An allowlist: only answers a payer gives
 * before it tries to pay count as refusals, the rule `Bolt12LightningFallback` follows for a
 * refused offer, plus NIP-47's `PAYMENT_FAILED`: the wallet says the payment failed, and the
 * next payer pays the same invoice, so even if the first attempt's HTLC were still in flight
 * the recipient settles that payment hash once and fails the other back. The catch-all codes
 * and no answer at all are unclear, and end the payment there.
 */
object PaymentAttempts {
    /**
     * NIP-47 codes after which another wallet may pay the same invoice: the wallet's own limits
     * (balance, budget, rate, permissions), what it does not support, an invoice it would not
     * take, or a payment it says failed (no route, no capacity). Through another wallet the
     * same invoice may well go through.
     */
    val NWC_REFUSED_CODES: Set<NwcErrorCode> =
        setOf(
            NwcErrorCode.RATE_LIMITED,
            NwcErrorCode.NOT_IMPLEMENTED,
            NwcErrorCode.INSUFFICIENT_BALANCE,
            NwcErrorCode.QUOTA_EXCEEDED,
            NwcErrorCode.RESTRICTED,
            NwcErrorCode.UNAUTHORIZED,
            NwcErrorCode.UNSUPPORTED_ENCRYPTION,
            NwcErrorCode.BAD_REQUEST,
            NwcErrorCode.EXPIRED,
            NwcErrorCode.NOT_FOUND,
            NwcErrorCode.UNSUPPORTED_NETWORK,
            NwcErrorCode.UNSUPPORTED_PAYMENT_INSTRUCTION,
            NwcErrorCode.PAYMENT_FAILED,
        )

    /** CLINK GFY codes the service sends before it pays: denied, expired, rate limited, out of range, malformed. */
    val CLINK_REFUSED_CODES: Set<Int> =
        setOf(
            GfyErrorCode.REQUEST_DENIED,
            GfyErrorCode.EXPIRED_REQUEST,
            GfyErrorCode.RATE_LIMITED,
            GfyErrorCode.INVALID_AMOUNT,
            GfyErrorCode.INVALID_REQUEST,
        )

    /** A NIP-47 reply to `pay_invoice`; null is a reply that could not be read, which may still have paid. */
    fun nwc(response: Response?): PaymentAttempt {
        if (response == null) return PaymentAttempt.Unclear(PayerFailure.Nwc(NwcFailure.Unreadable))
        if (response !is IErrorResponseLike) return PaymentAttempt.Paid((response as? PayInvoiceSuccessResponse)?.result?.preimage)
        val failure = PayerFailure.Nwc(NwcFailure.Refused(response.errorMessage()))
        return if (response.nwcErrorCode() in NWC_REFUSED_CODES) {
            PaymentAttempt.Refused(failure)
        } else {
            PaymentAttempt.Unclear(failure)
        }
    }

    /** No NIP-47 reply before the client stopped waiting. */
    val nwcTimeout: PaymentAttempt = PaymentAttempt.Unclear(PayerFailure.Nwc(NwcFailure.TimedOut))

    /** A CLINK debit reply; null is no reply, which may still have paid. */
    fun clinkDebit(response: DebitResponse?): PaymentAttempt {
        if (response?.isOk() == true) return PaymentAttempt.Paid(response.preimage)
        val failure = PayerFailure.ClinkDebit(response?.failureDetail())
        return if (response?.code in CLINK_REFUSED_CODES) {
            PaymentAttempt.Refused(failure)
        } else {
            PaymentAttempt.Unclear(failure)
        }
    }
}

/** The NIP-47 error code on a failed reply, whichever error shape the wallet used. */
fun Response.nwcErrorCode(): NwcErrorCode? =
    when (this) {
        is NwcErrorResponse -> error?.code
        is PayInvoiceErrorResponse -> error?.code
        else -> null
    }
