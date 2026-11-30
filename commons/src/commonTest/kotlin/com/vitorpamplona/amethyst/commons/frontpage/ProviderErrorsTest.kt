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
package com.vitorpamplona.amethyst.commons.frontpage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Provider errors whose status says less than their body: a spend limit, an empty account. */
class ProviderErrorsTest {
    /** As the reader's Anthropic key answered the 7:00 print on 2026-11-30 (start of the body as logged). */
    private val spendLimit =
        """{"error":{"code":"invalid_request_error","message":"You have reached your specified API usage limits. You will regain access on 2026-12-01 at 00:00 UTC.","type":"invalid_request_error"}}"""

    @Test
    fun aSpendLimitSaysWhenItResets() {
        val e = writerExceptionFor(400, spendLimit)
        assertEquals(WriterFailure.SPEND_LIMIT, e.failure)
        // 2026-12-01T00:00:00Z
        assertEquals(1_796_083_200L, e.resumesAt)
        assertEquals(400, e.status)
    }

    @Test
    fun aSpendLimitInAnthropicsOwnShape() {
        val body = """{"type":"error","error":{"type":"invalid_request_error","message":"You have reached your specified API usage limits. You will regain access on 2027-01-01 at 00:00 UTC."}}"""
        val e = writerExceptionFor(400, body)
        assertEquals(WriterFailure.SPEND_LIMIT, e.failure)
        assertEquals(1_798_761_600L, e.resumesAt)
    }

    @Test
    fun aSpendLimitWithoutADateStillSaysSo() {
        val e = writerExceptionFor(400, """{"error":{"message":"You have reached your specified API usage limits."}}""")
        assertEquals(WriterFailure.SPEND_LIMIT, e.failure)
        assertNull(e.resumesAt)
    }

    @Test
    fun aSpendLimitEndsThePrintWithoutASecondCall() {
        // The plan's failure would only meet the page call again: no fallback to a single pass.
        assertFalse(planFailureFallsBack(WriterFailure.SPEND_LIMIT))
    }

    @Test
    fun anEmptyAccountIsOutOfCreditNotRateLimited() {
        assertEquals(WriterFailure.NO_CREDIT, writerExceptionFor(429, """{"error":{"message":"You exceeded your current quota, please check your plan and billing details.","type":"insufficient_quota","code":"insufficient_quota"}}""").failure)
        assertEquals(WriterFailure.NO_CREDIT, writerExceptionFor(400, """{"type":"error","error":{"type":"invalid_request_error","message":"Your credit balance is too low to access the Anthropic API. Please go to Plans & Billing to upgrade or purchase credits."}}""").failure)
    }

    @Test
    fun otherErrorsKeepTheirStatusAndWords() {
        val e = writerExceptionFor(400, """{"error":{"message":"max_tokens: 64000 > 32000"}}""")
        assertEquals(WriterFailure.HTTP, e.failure)
        assertNull(e.resumesAt)
        assertEquals("""{"error":{"message":"max_tokens: 64000 > 32000"}}""", e.providerSaid)
        assertEquals(WriterFailure.RATE_LIMITED, writerExceptionFor(429, """{"error":{"code":"rate_limit_exceeded"}}""").failure)
    }

    @Test
    fun aResetDateThatIsNoDateIsIgnored() {
        assertNull(spendLimitResumesAt("You will regain access on 2026-13-01 at 00:00 UTC."))
        assertEquals(951_782_400L, spendLimitResumesAt("regain access on 2000-02-29 at 00:00 UTC"))
    }
}
