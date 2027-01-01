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
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.T0
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.order
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.receipt
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.reduce
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.request
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.shipping
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.status
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MyOrdersTest {
    private val now = T0 + 30

    @Test
    fun anOrderWaitsForWhoeverHasToMove() {
        assertTrue(reduce(order(), me = MERCHANT).needsMe(now), "the merchant has to ask for the payment")
        assertFalse(reduce(order(), me = BUYER).needsMe(now))
        assertTrue(reduce(order(), request(), me = BUYER).needsMe(now), "the buyer has to pay")
        assertTrue(reduce(order(), request(), receipt(), me = MERCHANT).needsMe(now), "the merchant has to check the payment")
        assertFalse(reduce(order(), request(), receipt(), me = BUYER).needsMe(now))
    }

    @Test
    fun aRequestThatEndedMovesTheTurnToTheMerchant() {
        val orders = listOf(reduce(order(), request(), me = BUYER))
        assertEquals(1, MyOrders.of(orders, T0 + 60).needsMe)
        assertEquals(0, MyOrders.of(orders, T0 + 3_600).needsMe)
    }

    @Test
    fun anOrderOnItsWayDoesNotNagTheMerchant() {
        val shipped = reduce(order(), request(), receipt(), status(OrderStatus.CONFIRMED, T0 + 21), shipping(ShippingStatus.SHIPPED, T0 + 22), me = MERCHANT)
        assertEquals(OrderStep.DELIVER, shipped.nextStep(now))
        val mine = MyOrders.of(listOf(shipped), now)
        assertEquals(0, mine.needsMe)
        assertEquals(listOf(shipped), mine.selling.inProgress)
    }

    @Test
    fun closedOrdersComeLast() {
        val cancelled = reduce(order(), status(OrderStatus.CANCELLED, T0 + 5), me = MERCHANT)
        val mine = MyOrders.of(listOf(cancelled), now)
        assertEquals(listOf(cancelled), mine.selling.closed)
        assertTrue(mine.buying.isEmpty)
    }

    @Test
    fun aDateInTheFutureDoesNotKeepAnOrderFirst() {
        val honest = reduce(order(at = T0 + 20), me = MERCHANT)
        val ahead = reduce(order(at = T0 + 100_000_000), me = MERCHANT)
        // One more message dated ahead doesn't hide when the rest was written.
        val mixed = reduce(order(at = T0 + 10), status(OrderStatus.CANCELLED, T0 + 100_000_000, author = BUYER), me = MERCHANT)
        assertEquals(listOf(honest, mixed, ahead), listOf(ahead, mixed, honest).sortedWith(newestOrderFirst(now)))
        assertEquals(listOf(honest, ahead), MyOrders.of(listOf(ahead, honest), now).selling.needsMe)
    }

    @Test
    fun blockedPeopleDoNotCount() =
        runTest {
            val book = OrderBook(MERCHANT)
            book.addAll(listOf(order()))
            assertEquals(1, book.myOrders(MutableStateFlow(emptySet()), MutableStateFlow(now)).first().needsMe)
            assertEquals(MyOrders(), book.myOrders(MutableStateFlow(setOf(BUYER)), MutableStateFlow(now)).first())
            assertEquals(KEY, book[KEY]?.key)
        }
}
