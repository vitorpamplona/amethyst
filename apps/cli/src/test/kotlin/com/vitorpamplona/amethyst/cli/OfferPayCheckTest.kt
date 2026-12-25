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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.quartz.experimental.clink.offers.OfferEvent
import com.vitorpamplona.quartz.experimental.clink.offers.OfferResponse
import com.vitorpamplona.quartz.experimental.clink.pointers.NDebit
import com.vitorpamplona.quartz.experimental.clink.pointers.NOffer
import com.vitorpamplona.quartz.experimental.clink.pointers.OfferPriceType
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PassThroughPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * `amy offer pay` against a local relay with a scripted offer service: it settles an invoice only
 * if the offer's own key sent it, for the amount asked for (or, for a variable-price offer, up to
 * `--max-amount`). Reaching the debit step, which nobody answers here, is how a test sees that
 * the invoice was accepted for payment.
 */
class OfferPayCheckTest {
    private val service = NostrSignerInternal(KeyPair())
    private val attacker = NostrSignerInternal(KeyPair())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Who answers each offer request, and with which invoice. */
    @Volatile
    private var answer: Pair<NostrSigner, String>? = null

    /** A hostile relay ignores the `authors` of a REQ, so anyone's reply reaches the payer. */
    @Volatile
    private var ignoreAuthors = false

    private lateinit var engine: RelayEngine
    private lateinit var relay: KtorRelay

    private inner class ScriptedOfferService : PassThroughPolicy() {
        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> = PolicyResult.Accepted(if (ignoreAuthors) ReqCmd(cmd.subId, cmd.filters.map { it.copy(authors = null) }) else cmd)

        override fun accept(cmd: EventCmd): PolicyResult<EventCmd> {
            val request = cmd.event as? OfferEvent
            val (signer, bolt11) = answer ?: return PolicyResult.Accepted(cmd)
            if (request != null && request.tags.any { it.size > 1 && it[0] == "p" && it[1] == service.pubKey }) {
                scope.launch { engine.server.ingest(OfferEvent.createResponse(OfferResponse(bolt11 = bolt11), request, signer)) {} }
            }
            return PolicyResult.Accepted(cmd)
        }
    }

    @BeforeTest
    fun setup() {
        engine = RelayEngine(url = "ws://127.0.0.1:7785/".normalizeRelayUrl(), policyBuilder = { ScriptedOfferService() })
        relay = KtorRelay(engine, host = "127.0.0.1", port = 0).start()
    }

    @AfterTest
    fun teardown() {
        scope.cancel()
        relay.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
        engine.close()
    }

    private fun offer(
        type: OfferPriceType,
        price: Long?,
    ) = NOffer(service.pubKey, listOf(relay.url.normalizeRelayUrl()), "offer", type, price).encode()

    private fun pay(
        noffer: String,
        vararg flags: String,
    ): CliResult =
        withSharedAmyHome {
            assertEquals(0, amy("--secret-backend", "plaintext", "--account", "me", "init").exit)
            val ndebit = NDebit(service.pubKey, listOf(relay.url.normalizeRelayUrl()), "debit", null).encode()
            amy("--secret-backend", "plaintext", "--account", "me", "--json", "offer", "pay", noffer, "--with", ndebit, "--timeout", "3", *flags)
        }

    private fun jsonErrorOf(r: CliResult): JsonNode = JsonNode.parse(r.stderr.lines().single { it.startsWith("{") })

    private fun assertReachedTheDebitStep(r: CliResult) {
        assertEquals(124, r.exit, "${r.stdout} ${r.stderr}")
        assertTrue(jsonErrorOf(r)["detail"].asText().contains("debit service"), r.stderr)
    }

    @Test
    fun anInvoiceForTheFixedPriceIsPaid() {
        answer = service to INVOICE_1000_SATS
        assertReachedTheDebitStep(pay(offer(OfferPriceType.FIXED, 1000)))
    }

    @Test
    fun aReplyFromAnotherKeyIsIgnoredEvenWhenTheRelaySendsIt() {
        ignoreAuthors = true
        answer = attacker to INVOICE_1000_SATS

        val r = pay(offer(OfferPriceType.FIXED, 1000))

        assertEquals(124, r.exit, "${r.stdout} ${r.stderr}")
        assertTrue(jsonErrorOf(r)["detail"].asText().contains("offer service"), "the attacker's invoice must not reach the debit step: ${r.stderr}")
    }

    @Test
    fun aFixedOfferInvoiceForAnotherAmountIsNotPaid() {
        answer = service to INVOICE_1000_SATS

        val r = pay(offer(OfferPriceType.FIXED, 21))

        assertEquals(1, r.exit, "${r.stdout} ${r.stderr}")
        val error = jsonErrorOf(r)
        assertEquals("wrong_amount", error["error"].asText(), "$error")
        assertEquals(1000, error["invoice_sats"].asLong())
        assertEquals(21, error["expected_sats"].asLong())
    }

    @Test
    fun aVariablePriceIsPaidOnlyUpToTheApprovedMaximum() {
        answer = service to INVOICE_1000_SATS
        val noffer = offer(OfferPriceType.VARIABLE, null)

        val unapproved = jsonErrorOf(pay(noffer))
        assertEquals("needs_approval", unapproved["error"].asText(), "$unapproved")
        assertEquals(1000, unapproved["invoice_sats"].asLong())

        val tooLow = jsonErrorOf(pay(noffer, "--max-amount", "999"))
        assertEquals("needs_approval", tooLow["error"].asText(), "$tooLow")
        assertEquals(999, tooLow["max_sats"].asLong())

        assertReachedTheDebitStep(pay(noffer, "--max-amount", "1000"))
    }

    @Test
    fun aMaxAmountThatIsNotANumberIsRefused() {
        val r = pay(offer(OfferPriceType.VARIABLE, null), "--max-amount", "lots")
        assertEquals(2, r.exit, "${r.stdout} ${r.stderr}")
        assertEquals("bad_args", jsonErrorOf(r)["error"].asText())
    }

    companion object {
        // A real invoice with its amount rewritten to 10u (1,000 sats) and its bech32 checksum
        // recomputed; the amount check never verifies the signature.
        const val INVOICE_1000_SATS = "lnbc10u1pjt9u0qsp553q90pj5mafzv20w45eqavned9tgwhl4q99n9s5ppcw24nzw3zeqpp5002kd3ktym67du86kj665fgaev7ka8ys7j5yz5fg686lr5e2gfkshp5dkk27nnuax05az3pk2r6ytxtvwn5j4xzsq9ajprhc7crjkmgvr3qxqyjw5qcqpjrzjqtzxvfsuxe4l92pf97tt4rcgpy2xalkmlwexh899wqxf83l8nwv4xzh0gvqq89qqqqqqqqlgqqqqq0gqvs9qxpqysgqx5mz04wd7kqu5zhhel9enr036hjrp4gga0nz084p2asjl36a0zmrk6mhqa249zsgqref2rlvhffm73u7rxgr47gden6rugup4ksvpzsq2w6s45"
    }
}
