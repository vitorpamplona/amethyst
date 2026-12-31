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
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.concurrent.Volatile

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
    private val now: () -> Long = TimeUtils::now,
) {
    /** People whose orders are all kept. Of the others only the newest few are, unless I said something in them. */
    @Volatile
    var isKnown: (HexKey) -> Boolean = { false }

    /** The two people of an order in either order, and its id: a message alone may not say who the buyer is. */
    private data class Conversation(
        val counterpart: HexKey,
        val orderId: String,
    )

    private class Messages {
        val byId = HashMap<HexKey, OrderMessageEvent>()
        var keys: List<OrderKey> = emptyList()
        var hasMine = false
        var lastActivity = 0L
    }

    private val lock = KmpLock()
    private val conversations = HashMap<Conversation, Messages>()
    private val chosen = HashMap<OrderKey, HexKey>()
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

    /**
     * Settles which creation counts in each order: what [OrderActions] wrote down when I, the merchant,
     * answered or chose one. Another under the same id is ignored from then on, whatever date it carries.
     */
    fun settle(versions: Map<OrderKey, HexKey>) =
        lock.withLock {
            val changed = versions.filter { (key, id) -> chosen[key] != id }
            if (changed.isEmpty()) return@withLock
            chosen.putAll(changed)
            var next = mutableOrders.value
            changed.keys.forEach { next = reread(Conversation(it.counterpartOf(me), it.orderId), next) }
            mutableOrders.value = next
        }

    /** Adds [messages] in one update. Returns how many were new and stayed. */
    fun addAll(messages: Collection<OrderMessageEvent>): Int =
        lock.withLock {
            val added = LinkedHashMap<Conversation, Int>()
            var isCrowded = false
            messages.forEach { message ->
                val conversation = conversationOf(message) ?: return@forEach
                val held =
                    conversations.getOrPut(conversation) {
                        isCrowded = true
                        Messages()
                    }
                if (message.id in held.byId) return@forEach
                // Only theirs count against the limit: a flood must not hide what I said.
                if (message.pubKey != me && held.byId.size >= MAX_STRANGER_MESSAGES && held.byId.size >= maxMessages(conversation, held)) return@forEach
                held.byId[message.id] = message
                if (message.pubKey == me) held.hasMine = true
                held.lastActivity = maxOf(held.lastActivity, message.createdAt)
                added[conversation] = (added[conversation] ?: 0) + 1
            }
            if (added.isNotEmpty()) {
                var next = mutableOrders.value
                if (isCrowded) crowdedOut().forEach { next = drop(it, next) }
                added.keys.retainAll(conversations.keys)
                added.keys.forEach { next = reread(it, next) }
                mutableOrders.value = next
            }
            added.values.sum()
        }

    private fun isKept(
        conversation: Conversation,
        held: Messages,
    ) = held.hasMine || isKnown(conversation.counterpart)

    private fun maxMessages(
        conversation: Conversation,
        held: Messages,
    ) = if (isKept(conversation, held)) MAX_MESSAGES else MAX_STRANGER_MESSAGES

    /**
     * Orders of strangers I never answered that are too many, the longest quiet first. A stranger has only
     * a few, so one can't push out the others; a date in the future counts as now.
     */
    private fun crowdedOut(): List<Conversation> {
        val strangers = conversations.entries.filterNot { (conversation, held) -> isKept(conversation, held) }
        if (strangers.size <= MAX_ORDERS_OF_A_STRANGER) return emptyList()
        val limit = now()
        val perPerson = HashMap<HexKey, Int>()
        var total = 0
        return strangers
            .sortedByDescending { (_, held) -> minOf(held.lastActivity, limit) }
            .filterNot { (conversation, _) ->
                val theirs = perPerson[conversation.counterpart] ?: 0
                val stays = theirs < MAX_ORDERS_OF_A_STRANGER && total < MAX_ORDERS_OF_STRANGERS
                if (stays) {
                    perPerson[conversation.counterpart] = theirs + 1
                    total++
                }
                stays
            }.map { it.key }
    }

    private fun drop(
        conversation: Conversation,
        orders: PersistentMap<OrderKey, MarketOrder>,
    ): PersistentMap<OrderKey, MarketOrder> {
        val held = conversations.remove(conversation) ?: return orders
        var next = orders
        held.keys.forEach { key ->
            next[key]?.receipts?.forEach(::forgetProofs)
            next = next.removing(key)
        }
        return next
    }

    /** Drops a message of mine that never went out and never will. */
    fun forget(message: OrderMessageEvent) =
        lock.withLock {
            val (conversation, held) = conversations.entries.firstOrNull { message.id in it.value.byId } ?: return@withLock
            if (message.pubKey != me) return@withLock
            held.byId.remove(message.id)
            if (message is PaymentReceiptEvent) forgetProofs(message)
            mutableOrders.value = reread(conversation, mutableOrders.value)
        }

    private fun forgetProofs(receipt: PaymentReceiptEvent) =
        identitiesOf(receipt).forEach { name ->
            val uses = proofUses[name] ?: return@forEach
            uses.remove(receipt.id)
            if (uses.isEmpty()) proofUses.remove(name)
        }

    private fun identitiesOf(receipt: PaymentReceiptEvent) = receipt.paymentProofs().flatMap(OrderMoneyChecks::identitiesOf)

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
            val order = OrderReducer.reduce(key, messages, me, chosen[key])
            order.receipts.forEach { receipt -> identitiesOf(receipt).forEach { proofUses.getOrPut(it) { HashSet() }.add(receipt.id) } }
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

        /** Of an order I never answered, from somebody I don't know. */
        private const val MAX_STRANGER_MESSAGES = 50
        private const val MAX_ORDERS_OF_A_STRANGER = 10
        private const val MAX_ORDERS_OF_STRANGERS = 300
    }
}
