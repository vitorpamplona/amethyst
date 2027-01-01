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
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.receipt
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.request
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.rumor
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.status
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderRole
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class OrderBookTest {
    @Test
    fun messagesFindTheirOrderInAnyOrder() {
        val book = OrderBook(BUYER)
        assertTrue(book.add(request()))
        assertNull(book[KEY]?.creation)
        assertTrue(book.add(order()))
        assertFalse(book.add(order()), "seen already")
        assertEquals(1, book.orders.value.size)
        assertEquals(1, book[KEY]?.requests?.size)
        assertNotNull(book[KEY]?.creation)
    }

    @Test
    fun aGuessedBuyerIsCorrectedByTheOrder() {
        // A lone cancellation reads as the merchant's. The order then says it was the buyer's.
        val book = OrderBook(MERCHANT)
        book.add(status(OrderStatus.CANCELLED, T0 + 9, author = BUYER))
        book.add(order())
        assertEquals(setOf(KEY), book.orders.value.keys)
        assertTrue(book[KEY]!!.isCancelled)
        assertEquals(OrderRole.BUYER, book[KEY]!!.cancellation?.by)
        assertEquals(KEY, book.orderOf(status(OrderStatus.CANCELLED, T0 + 9, author = BUYER))?.key)
    }

    @Test
    fun theSameOrderTheOtherWayAroundIsRefused() {
        // The merchant answers my order with one of theirs, of the same id, where I am the seller.
        val swapped = rumor(MERCHANT, OrderTemplates.order(OrderDraft(BUYER, listOf(OrderItemTag(Address(ClassifiedsEvent.KIND, BUYER, "cup"), 1)), 1, orderId = KEY.orderId), T0 - 5))
        listOf(listOf(order(), swapped), listOf(swapped, order())).forEach { arrival ->
            val book = OrderBook(BUYER)
            arrival.forEach { book.add(it) }
            assertEquals(setOf(KEY), book.orders.value.keys)
            assertEquals(21_000, book[KEY]?.proposedSats)
            assertEquals(IgnoredReason.WRONG_ROLE, book[KEY]?.timeline?.first { it.message.id == swapped.id }?.ignored)
        }
    }

    @Test
    fun theSameIdWithAnotherMerchantIsAnotherOrder() {
        val book = OrderBook(MERCHANT)
        book.add(order())
        book.add(order(author = STRANGER))
        assertEquals(setOf(KEY, OrderKey(STRANGER, MERCHANT, "o1")), book.orders.value.keys)
    }

    @Test
    fun otherPeoplesMessagesStayOut() {
        assertFalse(OrderBook(STRANGER).add(order()))
        assertTrue(OrderBook(STRANGER).orders.value.isEmpty())
    }

    @Test
    fun aMessageReReadsOnlyItsOwnOrder() {
        val book = OrderBook(BUYER)
        book.add(order(orderId = "other"))
        val untouched = book[OrderKey(BUYER, MERCHANT, "other")]
        book.addAll(listOf(order(), request()))
        assertSame(untouched, book[OrderKey(BUYER, MERCHANT, "other")])
    }

    @Test
    fun aFloodOfTheirsDoesNotHideMine() {
        val book = OrderBook(BUYER)
        book.add(order())
        book.addAll((1..700).map { status(OrderStatus.PENDING, T0 + it) })
        assertEquals(500, book[KEY]!!.timeline.size)
        assertTrue(book.add(receipt(at = T0 + 800)))
        assertTrue(book[KEY]!!.hasPaymentClaim)
    }

    @Test
    fun ordersByCounterpartNewestFirst() =
        runTest {
            val book = OrderBook(BUYER)
            book.addAll(listOf(order(orderId = "old"), order(at = T0 + 100, orderId = "new")))
            assertEquals(listOf("new", "old"), book.withCounterpart(MERCHANT).first().map { it.key.orderId })
            assertEquals(emptyList(), book.withCounterpart(STRANGER).first())
            assertEquals(listOf("new", "old"), book.newestFirst().first().map { it.key.orderId })
        }

    @Test
    fun aProofUsedInAnotherOrderIsFound() {
        val book = OrderBook(MERCHANT)
        val receipt = receipt()
        book.addAll(listOf(order(), receipt))
        val identity = OrderTestKit.proof().identity()
        assertEquals(emptySet(), book.otherUsesOf(identity, receipt.id))
        assertEquals(setOf(receipt.id), book.otherUsesOf(identity, "another"))
    }

    @Test
    fun aStrangerCannotFillTheBook() {
        val book = OrderBook(MERCHANT) { T0 + 5_000 }
        book.addAll((1..2_000).map { order(at = T0 + it, orderId = "flood$it") })
        assertTrue(book.orders.value.size <= 20, "${book.orders.value.size} orders of one stranger")
        assertNotNull(book[OrderKey(BUYER, MERCHANT, "flood2000")], "the newest stay")
    }

    @Test
    fun ordersIPlacedOrAnsweredAndThoseOfPeopleIKnowStay() {
        val mine = OrderBook(BUYER) { T0 + 5_000 }
        mine.addAll((1..40).map { order(at = T0 + it, orderId = "mine$it") })
        assertEquals(40, mine.orders.value.size)

        val book = OrderBook(MERCHANT) { T0 + 5_000 }
        book.isKnown = { it == STRANGER }
        book.addAll((1..40).map { order(at = T0 + it, orderId = "known$it", author = STRANGER) })
        book.add(order())
        book.add(status(OrderStatus.PENDING, T0 + 1))
        book.addAll((1..100).map { order(at = T0 + 10 + it, orderId = "flood$it") })
        assertEquals(40 + 1 + 10, book.orders.value.size)
        assertNotNull(book[KEY])
        assertFalse(book.add(order(at = T0 + 5, orderId = "old")), "dropped right away")
    }

    @Test
    fun ordersOfOneSecondUnderOneIdKeepTheirPlace() =
        runTest {
            val orders = (1..6).map { order(author = "$it".repeat(64)) }
            val lists =
                listOf(orders, orders.reversed()).map { arrival ->
                    val book = OrderBook(MERCHANT) { T0 }
                    arrival.forEach { book.add(it) }
                    book.newestFirst().first().map { it.key } to
                        MyOrders
                            .of(book.orders.value.values, T0)
                            .selling.needsMe
                            .map { it.key }
                }
            assertEquals(6, lists[0].second.size)
            assertEquals(lists[0], lists[1])
        }

    @Test
    fun ordersDatedAheadDoNotHoldTheirPlaceForEver() {
        var now = T0
        val book = OrderBook(MERCHANT) { now }
        (0 until 300).forEach { book.add(order(at = T0 + 100_000_000, orderId = "ahead$it", author = (it / 10 + 100).toString().padStart(64, '0'))) }
        now = T0 + 50
        book.add(order(at = T0 + 40, orderId = "honest", author = STRANGER))
        now = T0 + 60
        book.add(order(at = T0 + 55, orderId = "next", author = "e".repeat(64)))
        assertTrue(OrderKey(STRANGER, MERCHANT, "honest") in book.orders.value)
        assertEquals(300, book.orders.value.size)
    }

    @Test
    fun ordersDatedAheadDoNotPushOutHonestOnesAfterARestart() =
        runTest {
            // Everything is read again at once, the honest order first.
            val book = OrderBook(MERCHANT) { T0 + 5_000 }
            book.add(order(orderId = "honest", author = STRANGER))
            (0 until 300).forEach { book.add(order(at = T0 + 100_000_000, orderId = "ahead$it", author = (it / 10 + 100).toString().padStart(64, '0'))) }
            assertTrue(OrderKey(STRANGER, MERCHANT, "honest") in book.orders.value)
            assertEquals(300, book.orders.value.size)
            assertEquals(
                "honest",
                book
                    .newestFirst()
                    .first()
                    .first()
                    .key.orderId,
            )
        }

    @Test
    fun whatASellerSaidWaitsForTheOrdersIPlaced() {
        // A new device reads the seller's messages before the copies of my own orders.
        val book = OrderBook(BUYER) { T0 + 5_000 }
        val ids = (1..12).map { "bought$it" }
        ids.forEachIndexed { i, id -> book.add(rumor(MERCHANT, OrderTemplates.status(OrderKey(BUYER, MERCHANT, id), MERCHANT, OrderStatus.COMPLETED, "", T0 + 100 + i))) }
        ids.forEach { book.add(order(orderId = it)) }
        assertEquals(List(12) { OrderStatus.COMPLETED }, ids.map { book[OrderKey(BUYER, MERCHANT, it)]?.status })
    }

    @Test
    fun aStrangerCannotFillTheBookWithoutAnOrderEither() {
        val book = OrderBook(MERCHANT) { T0 + 5_000 }

        fun claim(i: Int) = rumor(BUYER, OrderTemplates.receipt(OrderKey(BUYER, MERCHANT, "claim$i"), 21_000, listOf(OrderTestKit.proof()), "", T0 + i))
        (1..200).forEach { book.add(claim(it)) }
        assertEquals(50, book.orders.value.size)
        // Once the orders come they count as orders.
        (151..200).forEach { book.add(order(orderId = "claim$it")) }
        assertEquals(10, book.orders.value.size)
    }

    @Test
    fun manyStrangersTogetherAreLimitedToo() {
        val book = OrderBook(MERCHANT) { T0 + 5_000 }
        book.addAll((1..1_000).map { order(at = T0 + it, author = it.toString(16).padStart(64, '0')) })
        assertEquals(300, book.orders.value.size)
    }

    @Test
    fun theVersionThatWasAnsweredStays() {
        val real = order()
        val swap = order(at = T0 - 100, items = 9)
        listOf(listOf(real, swap), listOf(swap, real)).forEach { arrival ->
            val book = OrderBook(MERCHANT)
            book.settle(mapOf(KEY to real.id))
            arrival.forEach { book.add(it) }
            assertEquals(real.id, book[KEY]?.creation?.id)
            assertEquals(false, book[KEY]?.hasConflict)
            assertEquals(IgnoredReason.REPEATED_ORDER, book[KEY]?.timeline?.first()?.ignored)
        }
        val book = OrderBook(MERCHANT)
        book.settle(mapOf(KEY to real.id))
        book.add(swap)
        assertEquals(OrderStep.CHOOSE_VERSION, book[KEY]?.nextStep(T0), "the one I answered isn't here: this may be another")
    }

    @Test
    fun theSameOrderSentTwiceIsNoConflict() {
        val book = OrderBook(MERCHANT)
        book.addAll(listOf(order(), order(at = T0 + 5)))
        assertEquals(false, book[KEY]?.hasConflict)
    }
}
