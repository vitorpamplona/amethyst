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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.stress

import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketOrder
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MyOrders
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderBook
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderDraft
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.T0
import com.vitorpamplona.amethyst.commons.nip99Classifieds.stress.StressKit.report
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import java.lang.ref.Reference
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Thousands of orders whose messages come in any order, more than once, wrongly dated and from anybody. */
class OrderStressTest {
    private val me = OrderTestKit.MERCHANT
    private val lightning = OrderTestKit.lightning(OrderTestKit.invoice())
    private val proof = OrderTestKit.proof()

    private fun person(n: Int) = "%064x".format(n + 1L)

    private fun <T : OrderMessageEvent> by(
        author: String,
        template: EventTemplate<T>,
    ): T = RumorAssembler.assembleRumor(author, template)

    private fun created(
        buyer: String,
        orderId: String,
        at: Long,
        quantity: Long = 1,
        sats: Long = 21_000,
    ) = by(buyer, OrderTemplates.order(OrderDraft(me, listOf(OrderItemTag(Address(ClassifiedsEvent.KIND, me, "mug"), quantity)), sats, orderId = orderId), at))

    /** About [perOrder] messages for each of [orders], a tenth of the orders with two creations that disagree. */
    private fun messages(
        random: Random,
        orders: Int,
        perOrder: Int,
        people: Int,
    ): List<OrderMessageEvent> {
        val all = LinkedHashMap<String, OrderMessageEvent>()
        repeat(orders) { n ->
            val key = OrderKey(person(random.nextInt(people)), me, "order-$n")
            val base = T0 + n

            // Few enough dates for ties, some of them long before the order.
            fun at() = base + random.nextLong(-3, 12) - (if (random.nextInt(12) == 0) 100_000 else 0)
            val own = ArrayList<OrderMessageEvent>()
            if (random.nextInt(20) != 0) own.add(created(key.buyer, key.orderId, base))
            if (random.nextInt(10) == 0) own.add(created(key.buyer, key.orderId, at(), quantity = 9, sats = 99_000))
            if (random.nextInt(30) == 0) own.add(by(me, OrderTemplates.order(OrderDraft(key.buyer, listOf(OrderItemTag(Address(ClassifiedsEvent.KIND, key.buyer, "cup"), 1)), 5, orderId = key.orderId), at())))
            while (own.size < perOrder) {
                val author = if (random.nextInt(6) == 0) key.buyer else me
                own.add(
                    when (random.nextInt(6)) {
                        0 -> by(author, OrderTemplates.paymentRequest(key, 21_000L + random.nextInt(3), listOf(lightning), null, "${own.size}", at()))
                        1 -> by(key.buyer, OrderTemplates.receipt(key, 21_000, listOf(if (random.nextBoolean()) proof else PaymentProofTag("lightning", OrderTestKit.invoice(seed = 2), "00".repeat(32))), "${own.size}", at()))
                        2 -> by(author, OrderTemplates.shipping(key, ShippingStatus.entries.random(random), "T${own.size}", null, null, "", at()))
                        3 -> by(author, OrderTemplates.status(key, author, OrderStatus.CANCELLED, "${own.size}", at()))
                        else -> by(me, OrderTemplates.status(key, me, OrderStatus.entries.random(random), "${own.size}", at()))
                    },
                )
            }
            own.forEach { all[it.id] = it }
        }
        return all.values.toList()
    }

    private fun MarketOrder.fingerprint() =
        listOf(
            key.toValue(),
            creation?.id,
            status,
            statusMessage?.id,
            unsupportedStatus,
            cancellation?.by,
            cancellation?.message?.id,
            cancellation?.afterPayment,
            shipping?.id,
            requests.map { it.id },
            serviceRequests.map { it.id },
            receipts.map { it.id },
            timeline.map { it.message.id to it.ignored },
            nextStep(T0 + 50),
            actions(T0 + 50),
        )

    private fun OrderBook.fingerprints() = orders.value.values.associate { it.key to it.fingerprint() }

    private fun OrderBook.take(
        messages: List<OrderMessageEvent>,
        chunk: Int,
    ) = messages.chunked(chunk).forEach { addAll(it) }

    private fun arrivalsAgree(
        seed: Int,
        orders: Int,
        perOrder: Int,
        arrivals: Int,
    ) {
        val random = Random(seed)
        val messages = messages(random, orders, perOrder, people = orders / 10 + 1)
        val first = OrderBook(me)
        first.isKnown = { true }
        first.addAll(messages)
        val expected = first.fingerprints()
        repeat(arrivals) { arrival ->
            val again = messages + List(messages.size / 5) { messages.random(random) }
            val chunk = listOf(1, 7, 500, again.size)[arrival % 4]
            val book = OrderBook(me)
            book.isKnown = { true }
            val start = System.nanoTime()
            book.take(again.shuffled(random), chunk)
            val took = (System.nanoTime() - start) / 1e6
            val got = book.fingerprints()
            assertEquals(expected.size, got.size, "seed $seed arrival $arrival")
            expected.forEach { (key, print) -> assertEquals(print, got[key], "seed $seed arrival $arrival order ${key.orderId}") }
            assertEquals(lists(first), lists(book), "seed $seed arrival $arrival: the same orders listed another way")
            report("orders seed $seed: ${messages.size} messages of $orders orders in chunks of $chunk, %.0f ms".format(took))
        }
    }

    private fun lists(book: OrderBook): List<List<OrderKey>> {
        val mine = MyOrders.of(book.orders.value.values, T0 + 50)
        return listOf(mine.selling.needsMe, mine.selling.inProgress, mine.selling.closed).map { group -> group.map { it.key } }
    }

    @Test
    fun theSameMessagesGiveTheSameOrdersHoweverTheyArrive() = arrivalsAgree(seed = 1, orders = 120, perOrder = 10, arrivals = 4)

    @Test
    fun fiveThousandOrdersAgreeToo() {
        if (StressKit.corpusFolder == null) return
        (10..12).forEach { arrivalsAgree(seed = it, orders = 5_000, perOrder = 10, arrivals = 4) }
    }

    @Test
    fun whatFiveThousandOrdersCost() {
        if (StressKit.corpusFolder == null) return
        val messages = messages(Random(20), 5_000, 10, 500).shuffled(Random(21))

        fun filled() =
            OrderBook(me).also {
                it.isKnown = { true }
                it.addAll(messages)
            }

        // The messages are held in both readings, and the first books warm everything up.
        val heaps =
            List(7) {
                val without = StressKit.usedMb()
                val book = filled()
                val with = StressKit.usedMb()
                Reference.reachabilityFence(book)
                Reference.reachabilityFence(messages)
                with - without
            }.drop(2).sorted()
        report("book of 5000 orders on top of its ${messages.size} messages: retained MB ${heaps.joinToString { "%.1f".format(it) }}")
        val book = filled()
        val more = (1..200).map { by(me, OrderTemplates.status(OrderKey(person(it), me, "order-$it"), me, OrderStatus.PENDING, "late", T0 + 60)) }
        val start = System.nanoTime()
        more.forEach { book.add(it) }
        report("one more message in a full book: %.3f ms each".format((System.nanoTime() - start) / 1e6 / more.size))
        report("my orders of 5000: ${StressKit.time { MyOrders.of(book.orders.value.values, T0 + 50) }}")
        assertTrue(book.orders.value.size > 4_900)
    }

    /** Two buyers' shops may number their orders the same way, and write in the same second. */
    @Test
    fun ordersOfOneSecondAreListedTheSameWayHoweverTheyArrive() {
        val orders = (1..6).map { created(person(it), "1", T0) }
        val lists =
            listOf(orders, orders.reversed()).map { arrival ->
                val book = OrderBook(me)
                book.isKnown = { true }
                arrival.forEach { book.add(it) }
                lists(book)
            }
        assertEquals(lists[0], lists[1])
    }

    private fun flood(
        strangers: Int,
        each: Int,
        known: Int,
    ) {
        val random = Random(30)
        val friends = messages(random, known, 8, people = 50)
        val quiet = OrderBook(me).also { it.isKnown = { true } }
        quiet.addAll(friends)
        val expected = quiet.fingerprints()
        val flood = (0 until strangers).flatMap { n -> (0 until each).map { created(person(10_000 + n), "spam-$n-$it", T0 + random.nextLong(0, 10_000_000)) } }
        val isKnown: (String) -> Boolean = { it.toBigInteger(16).toLong() <= 1_000 }
        val arrivals = listOf("strangers first", "known first", "shuffled").zip(listOf(flood + friends, friends + flood, (friends + flood).shuffled(random)))
        arrivals.flatMap { arrival -> listOf(1_000, 1).flatMap { chunk -> List(3) { Triple(arrival.first, chunk, arrival.second) } } }.forEach { (arrival, chunk, all) ->
            val book = OrderBook(me) { T0 + 100 }
            book.isKnown = isKnown
            val start = System.nanoTime()
            all.chunked(chunk).forEach { book.addAll(it) }
            val took = (System.nanoTime() - start) / 1e6
            val (mine, theirs) =
                book.orders.value.values
                    .partition { isKnown(it.counterpart) }
            report("flood of ${flood.size} by $strangers strangers, $arrival, chunks of $chunk: ${theirs.size} kept, ${mine.size} known, %.0f ms".format(took))
            assertTrue(theirs.size <= 300, "$arrival kept ${theirs.size}")
            assertTrue(theirs.groupBy { it.counterpart }.values.all { it.size <= 10 })
            assertEquals(expected, mine.associate { it.key to it.fingerprint() }, arrival)
        }
    }

    @Test
    fun aFloodOfStrangersStaysCappedAndKnownOrdersStay() = flood(strangers = 60, each = 20, known = 40)

    @Test
    fun aGreatFloodStaysCappedToo() {
        if (StressKit.corpusFolder == null) return
        flood(strangers = 4_000, each = 10, known = 1_000)
    }

    /** One order with thousands of messages of the other side: what I said, and a payment, still count. */
    @Test
    fun aFloodInsideOneOrderStaysCapped() {
        val key = OrderKey(person(1), me, "o")
        val book = OrderBook(me)
        book.isKnown = { true }
        val start = System.nanoTime()
        book.add(created(key.buyer, key.orderId, T0))
        repeat(3_000) { book.add(by(key.buyer, OrderTemplates.status(key, key.buyer, OrderStatus.CANCELLED, "$it", T0 + 100 + it))) }
        val took = (System.nanoTime() - start) / 1e6
        book.add(by(me, OrderTemplates.status(key, me, OrderStatus.CONFIRMED, "", T0 + 1)))
        val order = book[key]!!
        report("3000 cancellations of one order: ${order.timeline.size} kept, %.0f ms".format(took))
        assertTrue(order.timeline.size <= 501)
        assertTrue(order.isConfirmed)
    }
}
