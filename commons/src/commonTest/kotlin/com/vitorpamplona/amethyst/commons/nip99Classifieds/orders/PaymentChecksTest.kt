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

import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.MERCHANT
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.T0
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.invoice
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.lightning
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.order
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.proof
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.receipt
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.reduce
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.request
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.status
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentProblem
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PaymentChecksTest {
    private val now = T0 + 60

    private fun check(
        request: PaymentRequestEvent,
        order: MarketOrder?,
        at: Long = now,
    ) = PaymentRequestCheck.of(request, order, at)

    @Test
    fun aRequestThatFitsTheOrderIsPayable() {
        val request = request()
        val check = check(request, reduce(order(), request))
        assertTrue(check.isPayable)
        assertFalse(check.needsConfirmation)
        assertEquals(emptySet(), check.options.single().problems)
    }

    @Test
    fun expiredIsNotPayable() {
        val request = request()
        assertEquals(setOf(RequestBlocker.EXPIRED), check(request, reduce(order(), request), T0 + 600).blockers)
        val short = request(expiresAt = T0 + 30)
        assertEquals(setOf(RequestBlocker.EXPIRED), check(short, reduce(order(), short)).blockers)
    }

    @Test
    fun anInvoiceForAnotherAmountIsNotPayable() {
        val request = request(options = listOf(lightning(invoice(22_000))))
        val check = check(request, reduce(order(), request))
        assertEquals(setOf(RequestBlocker.NO_USABLE_OPTION), check.blockers)
        assertEquals(setOf(PaymentProblem.AMOUNT_DIFFERS), check.options.single().problems)
    }

    @Test
    fun whatCannotBeReadIsNotPayable() {
        val options = listOf(lightning("not an invoice"), lightning("lnbc1garbage"), PaymentOptionTag("barter", "a goat"))
        options.forEach { option ->
            val request = request(options = listOf(option))
            val order = reduce(order(), request)
            assertFalse(check(request, order).isPayable, option.request)
            assertEquals(OrderStep.RENEW_REQUEST, order.nextStep(now), option.request)
        }
    }

    @Test
    fun anExpirationThatIsRepeatedOrUnreadableIsNotPayable() {
        val good = request()
        listOf(listOf("soon"), listOf("${now + 100}", "${now + 9_999}")).forEach { ends ->
            val tags = good.tags + ends.map { arrayOf("expiration", it) }
            val request = EventFactory.create<PaymentRequestEvent>(good.id, good.pubKey, good.createdAt, good.kind, tags, "", "")
            assertTrue(RequestBlocker.MALFORMED in check(request, reduce(order(), request)).blockers, "$ends")
        }
    }

    @Test
    fun anAmountTheMerchantDidNotAskForProvesNothing() {
        fun verdict(
            request: PaymentRequestEvent,
            receipt: PaymentReceiptEvent,
        ) = ReceiptCheck.of(receipt, reduce(order(), request, receipt, me = MERCHANT)).best
        assertEquals(ProofVerdict.MATCHES_MY_INVOICE, verdict(request(), receipt()))
        assertEquals(ProofVerdict.DOES_NOT_PROVE_IT, verdict(request(sats = 21_000, options = listOf(lightning(invoice(1_000)))), receipt(sats = 1_000)), "less than asked for")
        assertEquals(ProofVerdict.CHECK_YOURSELF, verdict(request(options = listOf(lightning(invoice(null)))), receipt(proofs = listOf(proof(null)))), "the invoice names no amount")
    }

    @Test
    fun oneBadOptionDoesNotSpoilTheOthers() {
        val request = request(options = listOf(lightning(invoice(22_000)), lightning("shop@example.com")))
        val check = check(request, reduce(order(), request))
        assertTrue(check.isPayable)
        assertEquals(listOf(false, true), check.options.map { it.isPayable })
    }

    @Test
    fun anUnknownOrderOrAnotherSenderIsRefused() {
        val request = request()
        assertEquals(setOf(RequestBlocker.UNKNOWN_ORDER), check(request, null).blockers)
        assertEquals(setOf(RequestBlocker.UNKNOWN_ORDER), check(request, reduce(request)).blockers)
        val own = request(author = OrderTestKit.BUYER)
        assertTrue(RequestBlocker.NOT_FROM_THE_MERCHANT in check(own, reduce(order(), own)).blockers)
        assertEquals(setOf(RequestBlocker.NOT_THE_BUYER), check(request, reduce(order(), request, me = MERCHANT)).blockers)
    }

    @Test
    fun aCancelledOrPaidOrderIsNotPaidAgain() {
        val request = request()
        assertTrue(RequestBlocker.CANCELLED in check(request, reduce(order(), request, status(OrderStatus.CANCELLED, T0 + 15))).blockers)
        assertEquals(setOf(RequestBlocker.ALREADY_PAID), check(request, reduce(order(), request, receipt())).blockers)
        val second = request(at = T0 + 40, options = listOf(lightning(invoice(seed = 5))))
        assertEquals(setOf(RequestWarning.PAID_BEFORE), check(second, reduce(order(), request, receipt(), second)).warnings)
    }

    @Test
    fun anotherTotalNeedsAYes() {
        val request = request(sats = 25_000)
        val check = check(request, reduce(order(), request))
        assertTrue(check.needsConfirmation)
        assertEquals(setOf(RequestWarning.TOTAL_CHANGED), check.warnings)
    }

    @Test
    fun severalLiveRequestsThatDiffer() {
        val first = request()
        val other = request(at = T0 + 12, options = listOf(lightning(invoice(seed = 9))))
        val order = reduce(order(), first, other)
        assertEquals(setOf(RequestWarning.REQUESTS_DIFFER), check(first, order).warnings)
        assertEquals(setOf(RequestWarning.REQUESTS_DIFFER), check(other, order).warnings)
        val same = request(at = T0 + 13)
        assertEquals(emptySet(), check(first, reduce(order(), first, same)).warnings, "a repeat asks for the same money")
    }

    @Test
    fun aPreimageOfMyInvoiceIsTheOnlyProof() {
        val request = request()

        fun best(vararg proofs: PaymentProofTag) = receipt(proofs = proofs.toList()).let { ReceiptCheck.of(it, reduce(order(), request, it, me = MERCHANT)).proofs }
        assertEquals(ProofVerdict.MATCHES_MY_INVOICE, best(proof()).single().verdict)
        assertEquals(ProofVerdict.CHECK_YOURSELF, best(proof(preimage = null)).single().verdict)
        assertEquals(ProofVerdict.DOES_NOT_PROVE_IT, best(proof(preimage = "ab".repeat(32))).single().verdict)
        val theirs = best(proof(seed = 9)).single()
        assertEquals(ProofVerdict.CHECK_YOURSELF, theirs.verdict, "a buyer can make an invoice and know its secret")
        assertEquals(setOf(ProofDoubt.NOT_MY_INVOICE), theirs.doubts)
        val ecash = best(PaymentProofTag(PaymentMedium.ECASH, "https://mint.example", "cashuBabc")).single()
        assertEquals(ProofVerdict.CHECK_YOURSELF, ecash.verdict)
        assertTrue(ProofDoubt.NOT_REDEEMED in ecash.doubts)
    }

    @Test
    fun aSmallerPaymentOfAnotherInvoiceIsNotThisOne() {
        val request = request()
        val receipt = receipt(sats = 1, proofs = listOf(proof(sats = 1, seed = 3)))
        val check = ReceiptCheck.of(receipt, reduce(order(), request, receipt, me = MERCHANT))
        assertEquals(ProofVerdict.DOES_NOT_PROVE_IT, check.best)
        assertEquals(1, check.amountInSats)
    }

    @Test
    fun theSameProofTwiceIsDoubted() {
        val request = request()
        val first = receipt()
        val again = receipt(at = T0 + 25)
        val order = reduce(order(), request, first, again, me = MERCHANT)
        assertTrue(
            ProofDoubt.ALREADY_USED in
                ReceiptCheck
                    .of(again, order)
                    .proofs
                    .single()
                    .doubts,
        )
        val alone = reduce(order(), request, first, me = MERCHANT)
        assertEquals(ProofVerdict.MATCHES_MY_INVOICE, ReceiptCheck.of(first, alone).best)
        assertTrue(
            ProofDoubt.ALREADY_USED in
                ReceiptCheck
                    .of(first, alone) { setOf("another order's receipt") }
                    .proofs
                    .single()
                    .doubts,
        )
    }

    @Test
    fun ecashAndBitcoinRequestsAreReadToo() {
        fun payable(
            medium: PaymentMedium,
            to: String,
        ) = request(options = listOf(PaymentOptionTag(medium, to))).let { check(it, reduce(order(), it)).isPayable }
        assertTrue(payable(PaymentMedium.BITCOIN, ADDRESS))
        assertFalse(payable(PaymentMedium.BITCOIN, "tb1qw508d6qejxtdg4y5r3zarvary0c5xw7kxpjzsx"), "a test network's address")
        assertFalse(payable(PaymentMedium.BITCOIN, "bitcoin:$ADDRESS?amount=1"), "another amount")
        assertTrue(payable(PaymentMedium.ECASH, "creqAabc"), "the wallet reads it when the buyer pays")
        assertTrue(payable(PaymentMedium.FIAT, "pay me at the shop"))
    }

    @Test
    fun aTransactionInTwoReceiptsIsDoubted() {
        fun paidTo(
            address: String,
            at: Long,
        ) = receipt(at = at, proofs = listOf(PaymentProofTag(PaymentMedium.BITCOIN, address, "AB".repeat(32))))
        val request = request(options = listOf(PaymentOptionTag(PaymentMedium.BITCOIN, ADDRESS)))
        val order = reduce(order(), request, paidTo(ADDRESS, T0 + 20), paidTo("another address", T0 + 21), me = MERCHANT)
        order.receipts.forEach { receipt ->
            val check = ReceiptCheck.of(receipt, order).proofs.single()
            assertTrue(ProofDoubt.ALREADY_USED in check.doubts)
            assertEquals(ProofVerdict.CHECK_YOURSELF, check.verdict)
        }
    }

    private companion object {
        const val ADDRESS = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
    }
}
