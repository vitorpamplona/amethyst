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
package com.vitorpamplona.amethyst.commons.service

import com.vitorpamplona.quartz.experimental.clink.offers.OfferEvent
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The CLINK offer service picks the invoice and signs the reply: both are checked before paying. */
class ClinkOfferChecksTest {
    // A 1 mBTC (100,000 sat) BOLT-11.
    private val invoice100kSats =
        "lnbc1m1pjt9u0qsp553q90pj5mafzv20w45eqavned9tgwhl4q99n9s5ppcw24nzw3zeqpp5002kd3ktym67du86kj665fgaev7ka8ys7j5yz5fg686lr5e2gfkshp5dkk27nnuax05az3pk2r6ytxtvwn5j4xzsq9ajprhc7crjkmgvr3qxqyjw5qcqpjrzjqtzxvfsuxe4l92pf97tt4rcgpy2xalkmlwexh899wqxf83l8nwv4xzh0gvqq89qqqqqqqqlgqqqqq0gqvs9qxpqysgqx5mz04wd7kqu5zhhel9enr036hjrp4gga0nz084p2asjl36a0zmrk6mhqa249zsgqref2rlvhffm73u7rxgr47gden6rugup4ksvpzsqvds4pz"

    // The BOLT-11 spec's amountless donation invoice.
    private val amountless =
        "lnbc1pvjluezsp5zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zygspp5qqqsyqcyq5rqwzqfqqqsyqcyq5rqwzqfqqqsyqcyq5rqwzqfqypqdpl2pkx2ctnv5sxxmmwwd5kgetjypeh2ursdae8g6twvus8g6rfwvs8qun0dfjkxaq9qrsgq357wnc5r2ueh7ck6q93dj32dlqnls087fxdwk8qakdyafkq3yap9us6v52vjjsrvywa6rt52cm9r9zqt8r2t7mlcwspyetp5h2tztugp9lfyql"

    private val service = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()))
    private val attacker = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000008".hexToByteArray()))
    private val requestId = "1".repeat(64)

    @Test
    fun anInvoiceForTheRequestedAmountIsPaid() {
        assertTrue(ClinkOfferChecks.invoiceMatchesRequest(invoice100kSats, 100_000))
    }

    @Test
    fun anInvoiceForMoreThanRequestedIsRefused() {
        // The user typed 1,000 sats; the service answered with a 100,000 sat invoice.
        assertFalse(ClinkOfferChecks.invoiceMatchesRequest(invoice100kSats, 1_000))
    }

    @Test
    fun anAmountlessInvoiceIsRefused() {
        assertFalse(ClinkOfferChecks.invoiceMatchesRequest(amountless, 1_000))
        assertFalse(ClinkOfferChecks.invoiceMatchesRequest(amountless, null))
    }

    @Test
    fun anUnreadableInvoiceIsRefused() {
        assertFalse(ClinkOfferChecks.invoiceMatchesRequest("lnbc-not-an-invoice", 1_000))
    }

    @Test
    fun onlyTheOfferServicesSignedReplyIsAccepted() =
        runTest {
            val tags = arrayOf(arrayOf("e", requestId), arrayOf("p", "2".repeat(64)))
            val genuine = service.sign<OfferEvent>(1_000, OfferEvent.KIND, tags, "x")
            val impostor = attacker.sign<OfferEvent>(1_000, OfferEvent.KIND, tags, "x")
            val tampered = OfferEvent(genuine.id, genuine.pubKey, genuine.createdAt, genuine.tags, "y", genuine.sig)

            assertTrue(ClinkOfferChecks.isOfferReply(genuine, requestId, service.pubKey))
            assertFalse(ClinkOfferChecks.isOfferReply(impostor, requestId, service.pubKey), "another key's reply")
            assertFalse(ClinkOfferChecks.isOfferReply(tampered, requestId, service.pubKey), "a reply whose signature doesn't hold")
            assertFalse(ClinkOfferChecks.isOfferReply(genuine, "3".repeat(64), service.pubKey), "a reply to another request")
        }
}
