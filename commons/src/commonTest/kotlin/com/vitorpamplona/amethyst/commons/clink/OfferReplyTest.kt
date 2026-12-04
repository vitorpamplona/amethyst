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
package com.vitorpamplona.amethyst.commons.clink

import com.vitorpamplona.quartz.experimental.clink.offers.OfferEvent
import com.vitorpamplona.quartz.experimental.clink.offers.OfferRequest
import com.vitorpamplona.quartz.experimental.clink.offers.OfferResponse
import com.vitorpamplona.quartz.experimental.clink.pointers.NOffer
import com.vitorpamplona.quartz.experimental.clink.pointers.OfferPriceType
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Only the offer's own service may answer an offer request, and only that request. */
class OfferReplyTest {
    private val service = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000001".hexToByteArray()))
    private val attacker = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000002".hexToByteArray()))
    private val payer = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000003".hexToByteArray()))

    private val offer = NOffer(service.pubKey, emptyList(), "offer", OfferPriceType.FIXED, 1000)

    private suspend fun request() = OfferEvent.createRequest(OfferRequest(offer = offer.pointer, amount_sats = 1000), service.pubKey, payer)

    @Test
    fun theServicesReplyIsAccepted() =
        runTest {
            val request = request()
            val reply = OfferEvent.createResponse(OfferResponse(bolt11 = "lnbc10u1"), request, service)
            assertTrue(reply.isReplyFrom(offer, request.id))
        }

    @Test
    fun aThirdPartysReplyIsNot() =
        runTest {
            val request = request()
            val reply = OfferEvent.createResponse(OfferResponse(bolt11 = "lnbc10u1"), request, attacker)
            // It reads as an answer to the request, and the payer can decrypt it: only its author gives it away.
            assertEquals(request.id, reply.requestId())
            assertEquals(OfferResponse(bolt11 = "lnbc10u1").bolt11, reply.decryptResponse(payer).bolt11)
            assertFalse(reply.isReplyFrom(offer, request.id))
        }

    @Test
    fun theServicesReplyToAnotherRequestIsNot() =
        runTest {
            val first = request()
            val second = request()
            val reply = OfferEvent.createResponse(OfferResponse(bolt11 = "lnbc10u1"), first, service)
            assertFalse(reply.isReplyFrom(offer, second.id))
        }
}
