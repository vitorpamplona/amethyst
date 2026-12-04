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
package com.vitorpamplona.amethyst.commons.service.lnurl

import com.vitorpamplona.amethyst.commons.notices.InvoiceNotice
import com.vitorpamplona.amethyst.commons.notices.LnurlFailureDetail
import com.vitorpamplona.amethyst.commons.service.lnurl.LightningInvoiceResolver
import com.vitorpamplona.amethyst.commons.service.lnurl.LnurlHttpResponse
import com.vitorpamplona.amethyst.commons.service.lnurl.LnurlHttpTransport
import com.vitorpamplona.amethyst.commons.service.lnurl.roundHalfUpToSats
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/**
 * [LightningInvoiceResolver] over a scripted transport. The replies use the loose typing real
 * LNURL servers send (a boolean as text, a number for a flag), which the resolver was written to
 * read through Jackson's lenient readers.
 */
class LightningInvoiceResolverTest {
    // A 1 mBTC (100,000 sat) BOLT-11.
    private val invoice100kSats = "lnbc1m1pjt9u0qsp553q90pj5mafzv20w45eqavned9tgwhl4q99n9s5ppcw24nzw3zeqpp5002kd3ktym67du86kj665fgaev7ka8ys7j5yz5fg686lr5e2gfkshp5dkk27nnuax05az3pk2r6ytxtvwn5j4xzsq9ajprhc7crjkmgvr3qxqyjw5qcqpjrzjqtzxvfsuxe4l92pf97tt4rcgpy2xalkmlwexh899wqxf83l8nwv4xzh0gvqq89qqqqqqqqlgqqqqq0gqvs9qxpqysgqx5mz04wd7kqu5zhhel9enr036hjrp4gga0nz084p2asjl36a0zmrk6mhqa249zsgqref2rlvhffm73u7rxgr47gden6rugup4ksvpzsqvds4pz"

    private class ScriptedTransport(
        private val replies: Map<String, String>,
    ) : LnurlHttpTransport {
        val requested = mutableListOf<String>()

        override suspend fun get(url: String): LnurlHttpResponse {
            requested += url
            val key = replies.keys.first { url.startsWith(it) }
            return LnurlHttpResponse(200, "OK", replies.getValue(key))
        }
    }

    private fun resolverFor(
        lnurlp: String,
        invoiceReply: String = """{"pr":"$invoice100kSats","routes":[]}""",
    ): Pair<LightningInvoiceResolver, ScriptedTransport> {
        val transport =
            ScriptedTransport(
                mapOf(
                    "https://example.com/.well-known/lnurlp/alice" to lnurlp,
                    "https://example.com/callback" to invoiceReply,
                ),
            )
        return LightningInvoiceResolver(transport) to transport
    }

    @Test
    fun resolvesAnInvoiceAndEncodesTheComment() =
        runBlocking {
            val (resolver, transport) = resolverFor("""{"callback":"https://example.com/callback","allowsNostr":true,"nostrPubkey":"ab"}""")
            var progress = 0f

            val pr = resolver.lnAddressInvoice("alice@example.com", 100_000_000L, "gm & ☕", onProgress = { progress = it })

            assertEquals(invoice100kSats, pr)
            assertEquals(0.7f, progress)
            assertEquals("https://example.com/callback?amount=100000000&comment=gm+%26+%E2%98%95", transport.requested[1])
        }

    @Test
    fun readsLooselyTypedFlagsLikeJackson() =
        runBlocking {
            val zapRequest = ZapRequestEvent("00".repeat(32), "11".repeat(32), 1L, emptyArray(), "", "22".repeat(64))
            // The text "true" and a non-zero number count as true, as Jackson's asBoolean() read them.
            listOf("\"true\"" to true, "true" to true, "1" to true, "0" to false, "false" to false, "\"yes\"" to false).forEach { (flag, allows) ->
                val (resolver, transport) = resolverFor("""{"callback":"https://example.com/callback","allowsNostr":$flag}""")
                var sent: ZapRequestEvent? = null

                resolver.lnAddressInvoice("alice@example.com", 100_000_000L, "", zapRequest, onProgress = {}, onZapRequestSent = { sent = it })

                assertEquals(allows, sent != null, "allowsNostr=$flag")
                assertEquals(allows, transport.requested[1].contains("&nostr="), "allowsNostr=$flag")
            }
        }

    @Test
    fun appendsParametersToACallbackThatAlreadyHasAQuery() =
        runBlocking {
            val (resolver, transport) = resolverFor("""{"callback":"https://example.com/callback?id=7"}""")

            resolver.lnAddressInvoice("alice@example.com", 100_000_000L, "hi", onProgress = {})

            assertEquals("https://example.com/callback?id=7&amount=100000000&comment=hi", transport.requested[1])
        }

    @Test
    fun anAmountBelowMinSendableIsRefusedInSatsBeforeAskingForAnInvoice() =
        runBlocking {
            // LUD-06 bounds are millisats: 5000 is 5 sats, the case behind the "between 5000 and …" report.
            val (resolver, transport) =
                resolverFor("""{"callback":"https://example.com/callback","minSendable":5000,"maxSendable":100000000000}""")

            val error = assertFailsWith<LightningInvoiceResolver.LightningAddressError> { resolver.lnAddressInvoice("alice@example.com", 1000L, "", onProgress = {}) }

            val notice = assertIs<InvoiceNotice.AmountBelowMinimum>(error.notice)
            assertEquals("alice@example.com", notice.lnAddress)
            assertEquals(5L, notice.minSats)
            assertEquals(1, transport.requested.size, "the callback must not be called")
        }

    @Test
    fun aMinSendableThatIsNotAWholeSatRoundsUp() =
        runBlocking {
            val (resolver, _) = resolverFor("""{"callback":"https://example.com/callback","minSendable":"1500"}""")

            val error = assertFailsWith<LightningInvoiceResolver.LightningAddressError> { resolver.lnAddressInvoice("alice@example.com", 1000L, "", onProgress = {}) }

            assertEquals(2L, assertIs<InvoiceNotice.AmountBelowMinimum>(error.notice).minSats)
        }

    @Test
    fun anAmountAboveMaxSendableIsRefusedInSats() =
        runBlocking {
            val (resolver, transport) =
                resolverFor("""{"callback":"https://example.com/callback","minSendable":1000,"maxSendable":50000000}""")

            val error = assertFailsWith<LightningInvoiceResolver.LightningAddressError> { resolver.lnAddressInvoice("alice@example.com", 100_000_000L, "", onProgress = {}) }

            val notice = assertIs<InvoiceNotice.AmountAboveMaximum>(error.notice)
            assertEquals(50_000L, notice.maxSats)
            assertEquals(1, transport.requested.size, "the callback must not be called")
        }

    // The BOLT-11 spec's amountless donation invoice.
    private val amountlessInvoice =
        "lnbc1pvjluezsp5zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zyg3zygspp5qqqsyqcyq5rqwzqfqqqsyqcyq5rqwzqfqqqsyqcyq5rqwzqfqypqdpl2pkx2ctnv5sxxmmwwd5kgetjypeh2ursdae8g6twvus8g6rfwvs8qun0dfjkxaq9qrsgq357wnc5r2ueh7ck6q93dj32dlqnls087fxdwk8qakdyafkq3yap9us6v52vjjsrvywa6rt52cm9r9zqt8r2t7mlcwspyetp5h2tztugp9lfyql"

    @Test
    fun anAmountlessInvoiceIsAMismatchEvenForARequestThatRoundsToNothing() =
        runBlocking {
            val (resolver, _) =
                resolverFor(
                    """{"callback":"https://example.com/callback"}""",
                    invoiceReply = """{"pr":"$amountlessInvoice","routes":[]}""",
                )

            // A zap split whose share rounded to 0 msat asks for 0, and gets an invoice that names
            // no amount: the payer's wallet would decide what it costs.
            val tiny = assertFailsWith<LightningInvoiceResolver.LightningAddressError> { resolver.lnAddressInvoice("alice@example.com", 0L, "", onProgress = {}) }
            assertIs<InvoiceNotice.WrongAmount>(tiny.notice)

            val normal = assertFailsWith<LightningInvoiceResolver.LightningAddressError> { resolver.lnAddressInvoice("alice@example.com", 21_000L, "", onProgress = {}) }
            assertIs<InvoiceNotice.WrongAmount>(normal.notice)
            Unit
        }

    @Test
    fun anAmountInsideTheSendableRangeGoesThrough() =
        runBlocking {
            val (resolver, _) =
                resolverFor("""{"callback":"https://example.com/callback","minSendable":100000000,"maxSendable":100000000}""")

            assertEquals(invoice100kSats, resolver.lnAddressInvoice("alice@example.com", 100_000_000L, "", onProgress = {}))
        }

    @Test
    fun anAmountExactlyAtMinSendableGoesThrough() =
        runBlocking {
            val (resolver, _) = resolverFor("""{"callback":"https://example.com/callback","minSendable":100000000}""")

            assertEquals(invoice100kSats, resolver.lnAddressInvoice("alice@example.com", 100_000_000L, "", onProgress = {}))
        }

    @Test
    fun aHugeMinSendableDoesNotOverflowWhenRoundedToSats() =
        runBlocking {
            val (resolver, _) = resolverFor("""{"callback":"https://example.com/callback","minSendable":${Long.MAX_VALUE}}""")

            val error = assertFailsWith<LightningInvoiceResolver.LightningAddressError> { resolver.lnAddressInvoice("alice@example.com", 1000L, "", onProgress = {}) }

            assertEquals(Long.MAX_VALUE / 1000 + 1, assertIs<InvoiceNotice.AmountBelowMinimum>(error.notice).minSats)
        }

    @Test
    fun anInvertedSendableRangeIsIgnoredAsMalformed() =
        runBlocking {
            // min > max would otherwise say "at least 200,000 sats", then "up to 1 sat" once obeyed.
            val (resolver, _) =
                resolverFor("""{"callback":"https://example.com/callback","minSendable":200000000,"maxSendable":1000}""")

            assertEquals(invoice100kSats, resolver.lnAddressInvoice("alice@example.com", 100_000_000L, "", onProgress = {}))
        }

    @Test
    fun aFractionalBoundIsIgnoredAsMalformed() =
        runBlocking {
            val (resolver, _) = resolverFor("""{"callback":"https://example.com/callback","minSendable":200000000.0}""")

            assertEquals(invoice100kSats, resolver.lnAddressInvoice("alice@example.com", 100_000_000L, "", onProgress = {}))
        }

    @Test
    fun unreadableSendableBoundsAreIgnored() =
        runBlocking {
            val (resolver, _) =
                resolverFor("""{"callback":"https://example.com/callback","minSendable":"lots","maxSendable":0}""")

            assertEquals(invoice100kSats, resolver.lnAddressInvoice("alice@example.com", 100_000_000L, "", onProgress = {}))
        }

    @Test
    fun roundsHalfASatUp() {
        assertEquals(0L, roundHalfUpToSats(499))
        assertEquals(1L, roundHalfUpToSats(500))
        assertEquals(100_000L, roundHalfUpToSats(100_000_000))
        assertEquals(-1L, roundHalfUpToSats(-500))
    }

    private class FailingTransport(
        private val status: Int,
        private val reason: String,
        private val body: String,
    ) : LnurlHttpTransport {
        override suspend fun get(url: String) = LnurlHttpResponse(status, reason, body)
    }

    @Test
    fun aMissingCallbackIsReportedAsSuch() =
        runBlocking {
            val (resolver, _) = resolverFor("""{"allowsNostr":true}""")

            val error = assertFailsWith<LightningInvoiceResolver.LightningAddressError> { resolver.lnAddressInvoice("alice@example.com", 1000L, "", onProgress = {}) }

            val notice = assertIs<InvoiceNotice.CallbackNotFound>(error.notice)
            assertEquals("alice@example.com", notice.lnAddress)
        }

    @Test
    fun aRefusingServerIsReportedAsUnavailableWithItsMessage() =
        runBlocking {
            val resolver = LightningInvoiceResolver(FailingTransport(503, "Service Unavailable", """{"status":"error","message":"down for maintenance"}"""))

            val error = assertFailsWith<LightningInvoiceResolver.LightningAddressError> { resolver.lnAddressInvoice("alice@example.com", 1000L, "", onProgress = {}) }

            // Not re-wrapped as "could not resolve": the server answered, and said why.
            val notice = assertIs<InvoiceNotice.ServiceUnavailable>(error.notice)
            assertEquals("https://example.com/.well-known/lnurlp/alice", notice.url)
            assertEquals("down for maintenance", assertIs<LnurlFailureDetail.ServerMessage>(notice.detail).text)
        }

    @Test
    fun aBareErrorStatusKeepsTheStatus() =
        runBlocking {
            val resolver = LightningInvoiceResolver(FailingTransport(404, "Not Found", ""))

            val error = assertFailsWith<LightningInvoiceResolver.LightningAddressError> { resolver.lnAddressInvoice("alice@example.com", 1000L, "", onProgress = {}) }

            val detail = assertIs<LnurlFailureDetail.HttpStatus>(assertIs<InvoiceNotice.ServiceUnavailable>(error.notice).detail)
            assertEquals(404, detail.code)
            assertEquals("Not Found", detail.reason)
        }
}
