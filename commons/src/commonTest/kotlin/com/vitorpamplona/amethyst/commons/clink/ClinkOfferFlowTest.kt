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

import com.vitorpamplona.quartz.experimental.clink.offers.OfferErrorCode
import com.vitorpamplona.quartz.experimental.clink.offers.OfferEvent
import com.vitorpamplona.quartz.experimental.clink.offers.OfferResponse
import com.vitorpamplona.quartz.experimental.clink.pointers.NOffer
import com.vitorpamplona.quartz.experimental.clink.pointers.OfferPriceType
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The offer card, the Send Payment screen and `amy offer` pay a CLINK offer through one flow. */
class ClinkOfferFlowTest {
    private val service = NostrSignerInternal(KeyPair())
    private val moved = NostrSignerInternal(KeyPair())
    private val forger = NostrSignerInternal(KeyPair())
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://offers.example.com")!!

    // Mainnet 100,000 sat invoice, from LnInvoiceUtilTest.
    private val invoice =
        "lnbc1m1pjt9u0qsp553q90pj5mafzv20w45eqavned9tgwhl4q99n9s5ppcw24nzw3zeqpp5002kd3ktym67du86kj665fgaev7ka8ys7j5yz5fg686lr5e2gfkshp5dkk27nnuax05az3pk2r6ytxtvwn5j4xzsq9ajprhc7crjkmgvr3qxqyjw5qcqpjrzjqtzxvfsuxe4l92pf97tt4rcgpy2xalkmlwexh899wqxf83l8nwv4xzh0gvqq89qqqqqqqqlgqqqqq0gqvs9qxpqysgqx5mz04wd7kqu5zhhel9enr036hjrp4gga0nz084p2asjl36a0zmrk6mhqa249zsgqref2rlvhffm73u7rxgr47gden6rugup4ksvpzsqvds4pz"

    private fun offerOf(
        signer: NostrSignerInternal,
        price: Long = 100_000,
    ) = NOffer(signer.pubKey, listOf(relay), "p", OfferPriceType.FIXED, price)

    /** A service: [answer] picks who replies to each request and with what; it records who asked. */
    private class FakeService(
        val answer: suspend (OfferEvent) -> OfferEvent?,
    ) : ClinkTransport {
        val askers = mutableListOf<String>()

        override suspend fun roundTrip(
            request: Event,
            relays: Set<NormalizedRelayUrl>,
            responseFilter: Filter,
            timeoutMs: Long,
        ): Event? {
            askers += request.pubKey
            return answer(request as OfferEvent)
        }
    }

    private suspend fun reply(
        from: NostrSignerInternal,
        request: OfferEvent,
        response: OfferResponse,
    ) = OfferEvent.createResponse(response, request, from)

    @Test
    fun eachRequestUsesAThrowawayKeyAndTheInvoiceIsChecked() =
        runTest {
            val transport = FakeService { reply(service, it, OfferResponse(bolt11 = invoice)) }
            val first = ClinkOfferFlow.fetchInvoice(transport, offerOf(service), { it.price })
            ClinkOfferFlow.fetchInvoice(transport, offerOf(service), { it.price })

            val invoiceResult = assertIs<ClinkOfferFlow.Result.Invoice>(first)
            assertIs<OfferInvoiceAmount.Matches>(invoiceResult.check)
            assertNotEquals(transport.askers[0], transport.askers[1], "a fresh key per request")
        }

    @Test
    fun anInvoiceForAnotherAmountIsRejectedBeforePaying() =
        runTest {
            val transport = FakeService { reply(service, it, OfferResponse(bolt11 = invoice)) }
            val result = assertIs<ClinkOfferFlow.Result.Invoice>(ClinkOfferFlow.fetchInvoice(transport, offerOf(service, price = 21), { it.price }))
            assertIs<OfferInvoiceAmount.WrongAmount>(result.check)
        }

    @Test
    fun aMovedOfferIsFollowedOnceToItsReplacement() =
        runTest {
            val replacement = offerOf(moved)
            val transport =
                FakeService { request ->
                    if (request.tags.any { it.getOrNull(1) == service.pubKey }) {
                        reply(service, request, OfferResponse(code = OfferErrorCode.EXPIRED_OR_MOVED, latest = replacement.encode()))
                    } else {
                        reply(moved, request, OfferResponse(bolt11 = invoice))
                    }
                }
            val result = assertIs<ClinkOfferFlow.Result.Invoice>(ClinkOfferFlow.fetchInvoice(transport, offerOf(service), { it.price }))
            assertEquals(moved.pubKey, result.offer.pubKey)
            assertEquals(1, result.moves)

            val noFollow = ClinkOfferFlow.fetchInvoice(transport, offerOf(service), { it.price }, maxMoves = 0)
            assertIs<ClinkOfferFlow.Result.Refused>(noFollow)
        }

    @Test
    fun movedTwiceCarriesTheServicesLastMessage() =
        runTest {
            val replacement = offerOf(moved)
            val again = offerOf(NostrSignerInternal(KeyPair()))
            val transport =
                FakeService { request ->
                    if (request.tags.any { it.getOrNull(1) == service.pubKey }) {
                        reply(service, request, OfferResponse(code = OfferErrorCode.EXPIRED_OR_MOVED, latest = replacement.encode()))
                    } else {
                        reply(moved, request, OfferResponse(code = OfferErrorCode.EXPIRED_OR_MOVED, error = "moved again", latest = again.encode()))
                    }
                }
            val result = assertIs<ClinkOfferFlow.Result.TooManyMoves>(ClinkOfferFlow.fetchInvoice(transport, offerOf(service), { it.price }))
            assertEquals(moved.pubKey, result.offer.pubKey)
            assertEquals("moved again", result.response.error)
        }

    @Test
    fun onlyTheOffersKeyMayAnswer() =
        runTest {
            val transport = FakeService { reply(forger, it, OfferResponse(bolt11 = invoice)) }
            assertIs<ClinkOfferFlow.Result.Unreadable>(ClinkOfferFlow.fetchInvoice(transport, offerOf(service), { it.price }))
        }

    @Test
    fun aBadAmountCarriesTheServicesRange() =
        runTest {
            val transport = FakeService { reply(service, it, OfferResponse(code = OfferErrorCode.INVALID_AMOUNT, error = "too small")) }
            val refused = assertIs<ClinkOfferFlow.Result.Refused>(ClinkOfferFlow.fetchInvoice(transport, offerOf(service), { 1 }))
            assertTrue(refused.invalidAmount)
            assertEquals("too small", refused.response.error)
        }

    @Test
    fun silenceIsNoReply() =
        runTest {
            assertIs<ClinkOfferFlow.Result.NoReply>(ClinkOfferFlow.fetchInvoice(FakeService { null }, offerOf(service), { it.price }))
        }
}
