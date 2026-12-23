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

import com.vitorpamplona.amethyst.commons.notices.NwcFailure
import com.vitorpamplona.quartz.experimental.clink.common.GfyErrorCode
import com.vitorpamplona.quartz.experimental.clink.debits.DebitResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcError
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcErrorCode
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcErrorResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceErrorResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayInvoiceSuccessResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Only an answer a payer gives before it tries to pay may send the invoice to another payer. */
class PaymentAttemptsTest {
    private fun payInvoiceError(code: NwcErrorCode?) = PayInvoiceErrorResponse(PayInvoiceErrorResponse.PayInvoiceErrorParams(code, "wallet says no"))

    @Test
    fun aPaidInvoiceIsPaid() {
        // The preimage proves the payment, for the callers that hand it on (a napplet, a media server).
        assertEquals(PaymentAttempt.Paid("00".repeat(32)), PaymentAttempts.nwc(PayInvoiceSuccessResponse(PayInvoiceSuccessResponse.PayInvoiceResultParams("00".repeat(32)))))
    }

    @Test
    fun aWalletsOwnLimitsAreRefusals() {
        listOf(
            NwcErrorCode.INSUFFICIENT_BALANCE,
            NwcErrorCode.QUOTA_EXCEEDED,
            NwcErrorCode.RATE_LIMITED,
            NwcErrorCode.RESTRICTED,
            NwcErrorCode.UNAUTHORIZED,
            NwcErrorCode.NOT_IMPLEMENTED,
            NwcErrorCode.EXPIRED,
        ).forEach { code ->
            val attempt = PaymentAttempts.nwc(payInvoiceError(code))
            assertIs<PaymentAttempt.Refused>(attempt, code.name)
            assertEquals(PayerFailure.Nwc(NwcFailure.Refused("wallet says no")), attempt.failure)
        }
    }

    @Test
    fun theGenericErrorShapeIsReadToo() {
        assertIs<PaymentAttempt.Refused>(PaymentAttempts.nwc(NwcErrorResponse("pay_invoice", NwcError(NwcErrorCode.INSUFFICIENT_BALANCE, "low"))))
    }

    @Test
    fun aFailedPaymentGoesToTheNextWallet() {
        assertIs<PaymentAttempt.Refused>(PaymentAttempts.nwc(payInvoiceError(NwcErrorCode.PAYMENT_FAILED)))
    }

    @Test
    fun theCatchAllCodesMayStillSettle() {
        assertIs<PaymentAttempt.Unclear>(PaymentAttempts.nwc(payInvoiceError(NwcErrorCode.INTERNAL)))
        assertIs<PaymentAttempt.Unclear>(PaymentAttempts.nwc(payInvoiceError(NwcErrorCode.OTHER)))
        assertIs<PaymentAttempt.Unclear>(PaymentAttempts.nwc(payInvoiceError(null)))
    }

    @Test
    fun noAnswerIsUnclear() {
        assertEquals(PaymentAttempt.Unclear(PayerFailure.Nwc(NwcFailure.Unreadable)), PaymentAttempts.nwc(null))
        assertEquals(PaymentAttempt.Unclear(PayerFailure.Nwc(NwcFailure.TimedOut)), PaymentAttempts.nwcTimeout)
        assertIs<PaymentAttempt.Unclear>(PaymentAttempts.clinkDebit(null))
    }

    @Test
    fun clinkRefusalsAreTheCodesSentBeforePaying() {
        assertEquals(PaymentAttempt.Paid(), PaymentAttempts.clinkDebit(DebitResponse(res = "ok")))
        listOf(GfyErrorCode.REQUEST_DENIED, GfyErrorCode.EXPIRED_REQUEST, GfyErrorCode.RATE_LIMITED, GfyErrorCode.INVALID_AMOUNT, GfyErrorCode.INVALID_REQUEST)
            .forEach { assertIs<PaymentAttempt.Refused>(PaymentAttempts.clinkDebit(DebitResponse(res = "GFY", code = it, error = "no")), "code $it") }
        assertIs<PaymentAttempt.Unclear>(PaymentAttempts.clinkDebit(DebitResponse(res = "GFY", code = GfyErrorCode.TEMPORARY_FAILURE, error = "later")))
        assertIs<PaymentAttempt.Unclear>(PaymentAttempts.clinkDebit(DebitResponse(res = "GFY", code = null, error = "?")))
    }
}
