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

import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.BUYER
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.KEY
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.MERCHANT
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.STRANGER
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.T0
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.order
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.proof
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.receipt
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.reduce
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.request
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.rumor
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.shipping
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.status
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderRole
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OrderReducerTest {
    private val now = T0 + 60

    private fun raw(
        author: String,
        kind: Int,
        at: Long,
        vararg tags: Array<String>,
        id: String = at.toString(16).padStart(64, '0'),
    ) = EventFactory.create<OrderMessageEvent>(id, author, at, kind, arrayOf(*tags), "", "")

    @Test
    fun theWholeFlow() {
        val messages = mutableListOf<OrderMessageEvent>(order())

        fun step() = OrderReducer.reduce(KEY, messages, BUYER).nextStep(now)
        assertEquals(OrderStep.REQUEST_PAYMENT, step())
        messages += request()
        assertEquals(OrderStep.PAY, step())
        messages += receipt()
        assertEquals(OrderStep.VERIFY_PAYMENT, step())
        messages += status(OrderStatus.CONFIRMED, T0 + 30)
        assertEquals(OrderStep.SHIP, step())
        messages += shipping(ShippingStatus.SHIPPED, T0 + 40)
        assertEquals(OrderStep.DELIVER, step())
        messages += shipping(ShippingStatus.DELIVERED, T0 + 50)
        assertEquals(OrderStep.COMPLETE, step())
        messages += status(OrderStatus.COMPLETED, T0 + 55)
        assertEquals(OrderStep.CLOSED, step())
        val done = OrderReducer.reduce(KEY, messages, BUYER)
        assertTrue(done.timeline.all { it.ignored == null })
        assertEquals("TRACK1", done.shipping?.tracking())

        val delivered = rumor(MERCHANT, OrderTemplates.shipping(KEY, ShippingStatus.DELIVERED, null, null, null, "", T0 + 60))
        val bare = OrderReducer.reduce(KEY, messages + delivered, BUYER)
        assertNull(bare.shipping?.tracking())
        assertEquals("TRACK1", bare.shippingDetails?.tracking(), "a plain delivered keeps the tracking")
        assertEquals(21_000, done.proposedSats)
        assertEquals(2, done.items.single().quantity)
    }

    @Test
    fun arrivalOrderAndRepeatsChangeNothing() {
        val messages =
            listOf(
                order(),
                request(),
                receipt(),
                status(OrderStatus.CONFIRMED, T0 + 30),
                status(OrderStatus.PENDING, T0 + 30),
                shipping(ShippingStatus.SHIPPED, T0 + 30),
                order(at = T0 + 5, sats = 1),
            )
        val expected = OrderReducer.reduce(KEY, messages, BUYER)
        val random = Random(7)
        repeat(50) {
            val shuffled = (messages + messages.shuffled(random).take(3)).shuffled(random)
            val got = OrderReducer.reduce(KEY, shuffled, BUYER)
            assertEquals(expected.timeline.map { it.message.id to it.ignored }, got.timeline.map { it.message.id to it.ignored })
            assertEquals(expected.status, got.status)
            assertEquals(expected.proposedSats, got.proposedSats)
        }
        assertEquals(21_000, expected.proposedSats, "only the first creation counts")
        assertEquals(IgnoredReason.REPEATED_ORDER, expected.timeline.single { it.message.createdAt == T0 + 5 }.ignored)
    }

    @Test
    fun aRequestWithoutItsOrderWaitsForIt() {
        val early = reduce(request())
        assertNull(early.creation)
        assertEquals(OrderStep.ORDER_NOT_SEEN, early.nextStep(now))
        assertEquals(emptySet(), early.actions(now))
        assertEquals(21_000, early.requestedSats)
        assertEquals(listOf(KEY), OrderReducer.keysOf(listOf(request()), BUYER), "the merchant asks, so the other side is the buyer")
        assertEquals(OrderStep.PAY, reduce(request(), order()).nextStep(now))
    }

    @Test
    fun aCancellationAloneTellsNothingUntilTheOrderArrives() {
        val cancel = status(OrderStatus.CANCELLED, T0 + 10, author = BUYER)
        assertEquals(listOf(KEY), OrderReducer.keysOf(listOf(cancel, order()), MERCHANT))
        assertEquals(OrderRole.BUYER, reduce(cancel, order()).cancellation?.by)
    }

    /** The same message addressed to [recipient]: a forger writes to the other side, not to themselves. */
    private fun OrderMessageEvent.to(recipient: String) = raw(pubKey, kind, createdAt, *tags.map { if (it[0] == "p") arrayOf("p", recipient) else it }.toTypedArray(), id = id)

    @Test
    fun nobodySpeaksForTheOtherSide() {
        val forged = reduce(order(), request(author = BUYER).to(MERCHANT), status(OrderStatus.CONFIRMED, T0 + 12, author = BUYER), shipping(ShippingStatus.SHIPPED, T0 + 13, author = BUYER).to(MERCHANT))
        assertNull(forged.status)
        assertNull(forged.shipping)
        assertEquals(emptyList(), forged.requests)
        assertEquals(3, forged.timeline.count { it.ignored == IgnoredReason.WRONG_ROLE }, "kept in the timeline")

        val merchantPays = reduce(order(), request(), receipt(author = MERCHANT).to(BUYER))
        assertEquals(1, merchantPays.timeline.count { it.ignored == IgnoredReason.WRONG_ROLE })
        assertFalse(merchantPays.hasPaymentClaim)
        assertEquals(OrderStep.PAY, merchantPays.nextStep(now))
    }

    @Test
    fun aThirdPersonIsNotInTheOrder() {
        val order = reduce(order(), order(author = STRANGER), request(author = STRANGER))
        assertEquals(1, order.timeline.size)
        assertEquals(BUYER, order.creation?.pubKey)
    }

    @Test
    fun aStatusNeverMovesBack() {
        val order = reduce(order(), status(OrderStatus.CONFIRMED, T0 + 30), status(OrderStatus.PENDING, T0 + 40))
        assertEquals(OrderStatus.CONFIRMED, order.status)
        assertEquals(IgnoredReason.BACKWARDS, order.timeline.last().ignored)
    }

    @Test
    fun cancelledBeforePayingIsFinal() {
        val order = reduce(order(), request(), status(OrderStatus.CANCELLED, T0 + 15, author = BUYER), status(OrderStatus.CONFIRMED, T0 + 30), request(at = T0 + 31))
        assertTrue(order.isCancelled)
        assertEquals(OrderRole.BUYER, order.cancellation?.by)
        assertEquals(false, order.cancellation?.afterPayment)
        assertEquals(emptySet(), order.actions(now))
        assertEquals(2, order.timeline.count { it.ignored == IgnoredReason.AFTER_CANCELLATION })
    }

    @Test
    fun cancelledAfterPayingIsOnlyAWish() {
        val order = reduce(order(), request(), receipt(), status(OrderStatus.CANCELLED, T0 + 30, author = BUYER))
        assertFalse(order.isCancelled)
        assertEquals(true, order.cancellation?.afterPayment)
        assertEquals(OrderStep.VERIFY_PAYMENT, order.nextStep(now))
        assertFalse(OrderAction.CANCEL in order.actions(now), "asked already")
    }

    @Test
    fun moneySentAfterACancellationIsNotHidden() {
        val late = reduce(order(), request(), status(OrderStatus.CANCELLED, T0 + 15), receipt(at = T0 + 20), status(OrderStatus.CONFIRMED, T0 + 30))
        assertEquals(1, late.receipts.size)
        assertEquals(OrderStatus.CONFIRMED, late.status, "the merchant took the money after all")
        assertEquals(true, late.cancellation?.afterPayment)
    }

    @Test
    fun aReceiptIsAClaimUnlessItsOwnNumbersDisproveIt() {
        assertTrue(reduce(order(), request(), receipt(proofs = listOf(proof(preimage = null)))).hasPaymentClaim)
        val false1 = reduce(order(), request(), receipt(proofs = listOf(proof(preimage = "00".repeat(32)))))
        assertFalse(false1.hasPaymentClaim)
        assertEquals(OrderStep.PAY, false1.nextStep(now))
        assertEquals(1, false1.receipts.size, "still shown")
    }

    @Test
    fun aRequestDatedInTheFutureDoesNotAskAPaidOrderAgain() {
        val order = reduce(order(), request(at = T0 + 100_000), receipt(at = T0 + 20))
        assertTrue(order.isAwaitingVerification)
        assertFalse(OrderAction.PAY in order.actions(now))
    }

    @Test
    fun aNewRequestAfterAReceiptAsksAgain() {
        val order = reduce(order(), request(), receipt(), request(at = T0 + 30, sats = 25_000))
        assertFalse(order.isAwaitingVerification)
        assertEquals(OrderStep.PAY, order.nextStep(now))
        assertEquals(25_000, order.requestedSats)
        assertEquals(1, order.liveRequests(now).size)
    }

    @Test
    fun everyRequestExpiredNeedsANewOne() {
        val order = reduce(order(), request(expiresAt = T0 + 30))
        assertEquals(OrderStep.RENEW_REQUEST, order.nextStep(now))
        assertFalse(OrderAction.PAY in order.actions(now))
        assertTrue(OrderAction.MARK_AS_PAID in order.actions(now), "they may have paid it in time")
    }

    @Test
    fun hostileValuesAreKeptAndIgnored() {
        val to = arrayOf("p", BUYER)
        val id = arrayOf("order", "o1")
        val order =
            reduce(
                order(),
                raw(MERCHANT, 16, T0 + 1, to, id, arrayOf("type", "2"), arrayOf("amount", "-5"), arrayOf("payment", "lightning", "x")),
                raw(MERCHANT, 16, T0 + 2, to, id, arrayOf("type", "2"), arrayOf("amount", "99999999999999999999999"), arrayOf("payment", "lightning", "x")),
                raw(MERCHANT, 16, T0 + 3, to, id, arrayOf("type", "2"), arrayOf("amount", "5")),
                raw(MERCHANT, 16, T0 + 4, to, id, arrayOf("type", "3"), arrayOf("status", "refunded")),
                raw(MERCHANT, 16, T0 + 5, to, id, arrayOf("type", "3")),
                raw(MERCHANT, 16, T0 + 6, to, id, arrayOf("type", "4"), arrayOf("status", "teleported")),
                raw(MERCHANT, 16, T0 + 7, to, id, arrayOf("type", "77")),
            )
        assertEquals(emptyList(), order.requests)
        assertNull(order.status)
        assertNull(order.shipping)
        assertEquals("refunded", order.unsupportedStatus)
        assertEquals(8, order.timeline.size)
        assertEquals(1, order.timeline.count { it.ignored == null })
        assertEquals(OrderStep.REQUEST_PAYMENT, order.nextStep(now))
    }

    @Test
    fun equalTimestampsHaveOneWinner() {
        val a = status(OrderStatus.CANCELLED, T0 + 10, author = BUYER)
        val b = receipt(at = T0 + 10)
        assertEquals(reduce(order(), a, b).isCancelled, reduce(b, a, order()).isCancelled)
    }

    @Test
    fun eachSideIsOfferedItsOwnMoves() {
        val placed = arrayOf<OrderMessageEvent>(order(), request())
        assertEquals(setOf(OrderAction.PAY, OrderAction.MARK_AS_PAID, OrderAction.CANCEL), reduce(*placed).actions(now))
        assertEquals(setOf(OrderAction.ACKNOWLEDGE, OrderAction.REQUEST_PAYMENT, OrderAction.CONFIRM_PAYMENT, OrderAction.CANCEL), reduce(*placed, me = MERCHANT).actions(now))
        assertEquals(emptySet(), reduce(*placed, me = STRANGER).actions(now))
        assertEquals(setOf(OrderAction.UPDATE_SHIPPING), reduce(*placed, status(OrderStatus.COMPLETED, T0 + 30), me = MERCHANT).actions(now))
    }

    @Test
    fun aBackdatedOrderCannotPassForTheOneThatWasPaid() {
        // Same id, same total, written "before" the real one and sent after the payment.
        val swap = order(at = T0 - 100, items = 9)
        val order = reduce(order(), request(), receipt(), swap, me = MERCHANT)
        assertTrue(OrderAction.CONFIRM_PAYMENT !in order.actions(T0 + 30))
        val confirmed = reduce(order(), request(), receipt(), status(OrderStatus.CONFIRMED, T0 + 30), swap, me = MERCHANT)
        assertTrue(OrderAction.UPDATE_SHIPPING !in confirmed.actions(T0 + 40))
        assertEquals(2, confirmed.versions.size)
        assertEquals(OrderStep.CHOOSE_VERSION, confirmed.nextStep(T0 + 40))
    }

    @Test
    fun aCancellationDoesNotHideAPaymentThatSortsAfterIt() {
        val order = reduce(order(), request(), status(OrderStatus.CANCELLED, T0 + 15), receipt(at = T0 + 20), me = MERCHANT)
        assertEquals(true, order.cancellation?.afterPayment)
        assertEquals(false, order.isCancelled)
        assertEquals(OrderStep.VERIFY_PAYMENT, order.nextStep(T0 + 30))
    }
}
