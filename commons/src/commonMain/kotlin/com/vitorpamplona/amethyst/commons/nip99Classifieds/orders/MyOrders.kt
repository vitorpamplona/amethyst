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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderRole
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

/**
 * Whether the order waits for its owner to do something. An order that is on its way is the
 * merchant's to close, but there is nothing to do for it until it arrives, so it does not nag.
 */
fun MarketOrder.needsMe(now: Long = TimeUtils.now()): Boolean = nextStep(now).let { it.turn != null && it.turn == myRole && it != OrderStep.DELIVER }

/** One side's orders by what they ask for, each group with the most recently active first. */
@Immutable
data class OrderGroups(
    val needsMe: List<MarketOrder> = emptyList(),
    val inProgress: List<MarketOrder> = emptyList(),
    val closed: List<MarketOrder> = emptyList(),
) {
    val isEmpty: Boolean get() = needsMe.isEmpty() && inProgress.isEmpty() && closed.isEmpty()

    companion object {
        fun of(
            orders: Collection<MarketOrder>,
            now: Long,
        ): OrderGroups {
            val sorted = orders.sortedWith(compareByDescending<MarketOrder> { it.lastActivityAt }.thenBy { it.key.orderId })
            val (closed, open) = sorted.partition { it.isClosed }
            val (mine, others) = open.partition { it.needsMe(now) }
            return OrderGroups(mine, others, closed)
        }
    }
}

@Immutable
data class MyOrders(
    val buying: OrderGroups = OrderGroups(),
    val selling: OrderGroups = OrderGroups(),
) {
    /** The badge: how many orders wait for the user. */
    val needsMe: Int get() = buying.needsMe.size + selling.needsMe.size

    companion object {
        fun of(
            orders: Collection<MarketOrder>,
            now: Long,
            hidden: Set<HexKey> = emptySet(),
        ): MyOrders {
            val shown = orders.filter { it.counterpart !in hidden }
            return MyOrders(
                buying = OrderGroups.of(shown.filter { it.myRole == OrderRole.BUYER }, now),
                selling = OrderGroups.of(shown.filter { it.myRole == OrderRole.MERCHANT }, now),
            )
        }
    }
}

/**
 * The user's orders without those of [hidden] people. [ticks] moves the clock: a payment request
 * that ends turns "pay" into "ask for another" with no message arriving.
 */
fun OrderBook.myOrders(
    hidden: Flow<Set<HexKey>>,
    ticks: Flow<Long> = everyMinute(),
): Flow<MyOrders> = combine(orders, hidden, ticks) { all, unwanted, now -> MyOrders.of(all.values, now, unwanted) }.distinctUntilChanged()

fun everyMinute(now: () -> Long = TimeUtils::now): Flow<Long> =
    flow {
        while (true) {
            emit(now())
            delay(60_000)
        }
    }
