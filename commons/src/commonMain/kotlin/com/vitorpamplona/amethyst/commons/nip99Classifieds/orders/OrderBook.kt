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

import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Every order [me] is part of, as buyer or merchant, kept current as their messages are decrypted.
 *
 * It holds the messages themselves, not the cache's notes: an order keeps its state when the
 * message cache trims old conversations. A new message re-reads only the order it is about.
 *
 * The caller vouches for what it adds: a rumor out of a seal signed by its author, or our own.
 */
@Stable
class OrderBook(
    val me: HexKey,
) {
    /** The two people of an order in either order, and its id: a message alone may not say who the buyer is. */
    private data class Conversation(
        val counterpart: HexKey,
        val orderId: String,
    )

    private class Messages {
        val byId = HashMap<HexKey, OrderMessageEvent>()
        var keys: List<OrderKey> = emptyList()
    }

    private val lock = KmpLock()
    private val conversations = HashMap<Conversation, Messages>()
    private val proofUses = HashMap<String, MutableSet<HexKey>>()

    private val mutableOrders = MutableStateFlow<PersistentMap<OrderKey, MarketOrder>>(persistentMapOf())

    val orders: StateFlow<Map<OrderKey, MarketOrder>> = mutableOrders.asStateFlow()

    operator fun get(key: OrderKey): MarketOrder? = mutableOrders.value[key]

    fun orderFlow(key: OrderKey): Flow<MarketOrder?> = mutableOrders.map { it[key] }.distinctUntilChanged()

    /** All orders, the most recently active first. */
    fun newestFirst(): Flow<List<MarketOrder>> = mutableOrders.map { it.values.newestFirst() }

    /** The orders with [counterpart], the most recently active first. */
    fun withCounterpart(counterpart: HexKey): Flow<List<MarketOrder>> = mutableOrders.map { all -> all.values.filter { it.counterpart == counterpart }.newestFirst() }.distinctUntilChanged()

    /** The order [message] belongs to, whichever side wrote it. */
    fun orderOf(message: OrderMessageEvent): MarketOrder? = message.orderKeys().firstNotNullOfOrNull { this[it] }

    /** The key of the order [message] is about, also when the order itself isn't here. Null when it names none of mine. */
    fun keyOf(message: OrderMessageEvent): OrderKey? = (orderOf(message)?.key ?: message.orderKey())?.takeIf { it.roleOf(me) != null }

    /** Adds [message]. False when it was here already, is not between me and one other person, or names no order. */
    fun add(message: OrderMessageEvent): Boolean = addAll(listOf(message)) > 0

    /** Adds [messages] in one update. Returns how many were new. */
    fun addAll(messages: Collection<OrderMessageEvent>): Int =
        lock.withLock {
            val touched = LinkedHashSet<Conversation>()
            var added = 0
            messages.forEach { message ->
                val conversation = conversationOf(message) ?: return@forEach
                val held = conversations.getOrPut(conversation) { Messages() }
                if (message.id in held.byId) return@forEach
                // Only theirs count against the limit: a flood must not hide what I said.
                if (message.pubKey != me && held.byId.size >= MAX_MESSAGES) return@forEach
                held.byId[message.id] = message
                touched.add(conversation)
                added++
            }
            if (touched.isNotEmpty()) {
                var next = mutableOrders.value
                touched.forEach { next = reread(it, next) }
                mutableOrders.value = next
            }
            added
        }

    private fun reread(
        conversation: Conversation,
        orders: PersistentMap<OrderKey, MarketOrder>,
    ): PersistentMap<OrderKey, MarketOrder> {
        val held = conversations[conversation] ?: return orders
        val messages = held.byId.values
        val keys = OrderReducer.keysOf(messages, me)
        var next = orders
        held.keys.forEach { if (it !in keys) next = next.removing(it) }
        held.keys = keys
        keys.forEach { key ->
            val order = OrderReducer.reduce(key, messages, me)
            order.receipts.forEach { receipt -> receipt.paymentProofs().flatMap(OrderMoneyChecks::identitiesOf).forEach { proofUses.getOrPut(it) { HashSet() }.add(receipt.id) } }
            next = next.putting(key, order)
        }
        return next
    }

    private fun conversationOf(message: OrderMessageEvent): Conversation? {
        // Only a rumor is an order message; the parser already refuses a signed one.
        if (message.sig.isNotEmpty()) return null
        val recipient = message.recipient() ?: return null
        val orderId = message.orderId() ?: return null
        val counterpart =
            when (me) {
                message.pubKey -> recipient
                recipient -> message.pubKey
                else -> return null
            }
        // An order with oneself has no two sides to tell apart.
        if (counterpart == me) return null
        return Conversation(counterpart, orderId)
    }

    /** The receipts, of any order, other than [receiptId] that carry the proof named [identity]. */
    fun otherUsesOf(
        identity: String,
        receiptId: HexKey,
    ): Set<HexKey> = lock.withLock { proofUses[identity]?.filterTo(HashSet()) { it != receiptId } ?: emptySet() }

    private fun Collection<MarketOrder>.newestFirst() = sortedWith(compareByDescending<MarketOrder> { it.lastActivityAt }.thenBy { it.key.orderId })

    companion object {
        /** More messages than a real order has: a flood on one order would otherwise be re-read whole each time. */
        private const val MAX_MESSAGES = 500
    }
}
