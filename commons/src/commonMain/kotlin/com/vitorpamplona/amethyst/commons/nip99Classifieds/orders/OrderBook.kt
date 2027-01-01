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
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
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

    /** Strangers' conversations that count against one limit: at most [ofOnePerson] of each, [ofAll] together. */
    private class Crowd(
        val ofOnePerson: Int,
        val ofAll: Int,
    ) {
        val all = LinkedHashSet<Conversation>()
        val byPerson = HashMap<HexKey, LinkedHashSet<Conversation>>()

        fun add(conversation: Conversation) {
            all.add(conversation)
            byPerson.getOrPut(conversation.counterpart) { LinkedHashSet() }.add(conversation)
        }

        fun remove(conversation: Conversation): Boolean {
            if (!all.remove(conversation)) return false
            val theirs = byPerson[conversation.counterpart] ?: return true
            theirs.remove(conversation)
            if (theirs.isEmpty()) byPerson.remove(conversation.counterpart)
            return true
        }
    }

    private val lock = KmpLock()
    private val conversations = HashMap<Conversation, Messages>()

    /** The orders strangers sent me. */
    private val placed = Crowd(MAX_ORDERS_OF_A_STRANGER, MAX_ORDERS_OF_STRANGERS)

    /**
     * What strangers say about orders that aren't here. They may be mine, still to be loaded: a seller's
     * answers must wait for them, so they have more room than orders do.
     */
    private val unplaced = Crowd(MAX_UNPLACED_OF_A_STRANGER, MAX_ORDERS_OF_STRANGERS)

    private val chosen = HashMap<OrderKey, HexKey>()
    private val proofUses = HashMap<String, MutableSet<HexKey>>()

    private val mutableUnconfirmed = MutableStateFlow<PersistentMap<HexKey, OrderCreationEvent>>(persistentMapOf())

    /** The orders I placed that no relay said it has, by id. */
    val unconfirmed: StateFlow<Map<HexKey, OrderCreationEvent>> = mutableUnconfirmed.asStateFlow()

    private val mutableOrders = MutableStateFlow<PersistentMap<OrderKey, MarketOrder>>(persistentMapOf())

    val orders: StateFlow<Map<OrderKey, MarketOrder>> = mutableOrders.asStateFlow()

    operator fun get(key: OrderKey): MarketOrder? = mutableOrders.value[key]

    fun orderFlow(key: OrderKey): Flow<MarketOrder?> = mutableOrders.map { it[key] }.distinctUntilChanged()

    /** All orders, the most recently active first. */
    fun newestFirst(): Flow<List<MarketOrder>> = mutableOrders.map { it.values.sortedWith(newestOrderFirst(now())) }

    /** The orders with [counterpart], the most recently active first. */
    fun withCounterpart(counterpart: HexKey): Flow<List<MarketOrder>> = mutableOrders.map { all -> all.values.filter { it.counterpart == counterpart }.sortedWith(newestOrderFirst(now())) }.distinctUntilChanged()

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

    /** Says whether a relay has [order], which I placed. */
    fun setConfirmed(
        order: OrderCreationEvent,
        isConfirmed: Boolean,
    ) = lock.withLock {
        val before = mutableUnconfirmed.value
        if (order.pubKey != me || (order.id !in before) == isConfirmed) return@withLock
        mutableUnconfirmed.value = if (isConfirmed) before.removing(order.id) else before.putting(order.id, order)
        conversationOf(order)?.let { mutableOrders.value = reread(it, mutableOrders.value) }
    }

    /** Adds [messages] in one update. Returns how many were new and stayed. */
    fun addAll(messages: Collection<OrderMessageEvent>): Int =
        lock.withLock {
            val added = LinkedHashMap<Conversation, Int>()
            val newPeople = HashSet<HexKey>()
            val limit = now()
            messages.forEach { message ->
                val conversation = conversationOf(message) ?: return@forEach
                val held =
                    conversations.getOrPut(conversation) {
                        if (!isKnown(conversation.counterpart)) {
                            unplaced.add(conversation)
                            newPeople.add(conversation.counterpart)
                        }
                        Messages()
                    }
                if (message.id in held.byId) return@forEach
                // Only theirs count against the limit: a flood must not hide what I said.
                if (message.pubKey != me && held.byId.size >= MAX_STRANGER_MESSAGES && held.byId.size >= maxMessages(conversation, held)) return@forEach
                held.byId[message.id] = message
                if (message.pubKey == me) {
                    held.hasMine = true
                    unlist(conversation)
                } else if (message is OrderCreationEvent && unplaced.remove(conversation)) {
                    placed.add(conversation)
                    newPeople.add(conversation.counterpart)
                }
                // A date in the future says nothing, or it would look new for ever, and again after each restart.
                if (message.createdAt <= limit + CLOCK_DRIFT) held.lastActivity = maxOf(held.lastActivity, minOf(message.createdAt, limit))
                added[conversation] = (added[conversation] ?: 0) + 1
            }
            if (added.isNotEmpty()) {
                var next = mutableOrders.value
                if (newPeople.isNotEmpty()) crowdedOut(newPeople).forEach { next = drop(it, next) }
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
     * Orders of strangers I never answered that are too many, the longest quiet first, after some of
     * [people] came in. A stranger has only a few, so one can't push out the others. Only the strangers'
     * orders are looked at, never the whole book: this runs for each new one.
     */
    private fun crowdedOut(people: Set<HexKey>): List<Conversation> {
        val out = ArrayList<Conversation>()

        fun leave(conversation: Conversation) {
            val held = conversations[conversation]
            unlist(conversation)
            // Somebody followed or answered since stays for good.
            if (held != null && !isKept(conversation, held)) out.add(conversation)
        }
        listOf(placed, unplaced).forEach { crowd ->
            people.forEach { person ->
                val theirs = crowd.byPerson[person] ?: return@forEach
                if (theirs.size > crowd.ofOnePerson) quietest(theirs, theirs.size - crowd.ofOnePerson).forEach(::leave)
            }
            if (crowd.all.size > crowd.ofAll) quietest(crowd.all, crowd.all.size - crowd.ofAll).forEach(::leave)
        }
        return out
    }

    private fun quietest(
        among: Collection<Conversation>,
        count: Int,
    ): List<Conversation> {
        fun activity(conversation: Conversation) = conversations[conversation]?.lastActivity ?: 0L
        return if (count == 1) listOf(among.minBy(::activity)) else among.sortedBy(::activity).take(count)
    }

    private fun unlist(conversation: Conversation) {
        if (!placed.remove(conversation)) unplaced.remove(conversation)
    }

    private fun drop(
        conversation: Conversation,
        orders: PersistentMap<OrderKey, MarketOrder>,
    ): PersistentMap<OrderKey, MarketOrder> {
        unlist(conversation)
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
            if (message.pubKey != me) return@withLock
            val conversation = conversationOf(message) ?: return@withLock
            if (conversations[conversation]?.byId?.remove(message.id) == null) return@withLock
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
            val order = OrderReducer.reduce(key, messages, me, chosen[key], mutableUnconfirmed.value.keys)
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

    companion object {
        /** More messages than a real order has: a flood on one order would otherwise be re-read whole each time. */
        private const val MAX_MESSAGES = 500

        /** Of an order I never answered, from somebody I don't know. */
        private const val MAX_STRANGER_MESSAGES = 50
        private const val MAX_ORDERS_OF_A_STRANGER = 10
        private const val MAX_UNPLACED_OF_A_STRANGER = 50
        private const val MAX_ORDERS_OF_STRANGERS = 300
    }
}
