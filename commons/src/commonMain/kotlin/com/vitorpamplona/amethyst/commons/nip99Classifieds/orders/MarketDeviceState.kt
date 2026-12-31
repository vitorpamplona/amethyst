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
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketRelayChoice
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderAddress
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Where to send an order and how to reach the buyer, as the checkout form holds it. */
@Immutable
@Serializable
data class DeliveryDetails(
    val name: String = "",
    val line1: String = "",
    val line2: String = "",
    val city: String = "",
    val region: String = "",
    val postal: String = "",
    /** ISO 3166-1 alpha-2. */
    val country: String = "",
    val note: String = "",
    val email: String = "",
    val phone: String = "",
) {
    /** Null with no part of an address filled in. */
    fun toOrderAddress(): OrderAddress? =
        OrderAddress(name.filled(), line1.filled(), line2.filled(), city.filled(), region.filled(), postal.filled(), country.filled()?.uppercase(), note.filled())
            .takeIf { it != OrderAddress() }

    /** Enough of an address for a courier. A region or a postal code isn't: some countries have none. */
    fun canBeDelivered(): Boolean = name.isNotBlank() && line1.isNotBlank() && city.isNotBlank() && country.isNotBlank()

    /** Without the address: it must not end up in a log. */
    override fun toString(): String = "DeliveryDetails(hidden)"

    private fun String.filled(): String? = trim().ifEmpty { null }
}

/** How far a payment of an order got. */
@Serializable
enum class OrderPaymentState {
    /** Handed to a wallet, and no answer recorded: the app may have closed in between. */
    PAYING,

    /** The wallet could not say whether it paid. */
    UNCLEAR,

    /** Opened in another wallet: only the buyer knows. */
    ELSEWHERE,

    /** The money moved, and the seller was not told yet. */
    PAID,

    /** The seller has the receipt. */
    RECEIPT_SENT,
}

/**
 * One payment for an order, written down before the money moves. While it is unsettled nothing else
 * pays that order.
 */
@Immutable
@Serializable
data class OrderPaymentRecord(
    /** [OrderKey.toValue]. */
    val order: String,
    /** The payment request it answers; null for a direct payment. */
    val requestId: String? = null,
    /** The wire code: "lightning", "ecash"… */
    val medium: String,
    /** The invoice, the address or the mint. */
    val reference: String,
    val amountInSats: Long,
    val state: OrderPaymentState,
    /** The preimage, the transaction id or the ecash itself. */
    val proof: String? = null,
    val startedAt: Long,
    /** A receipt with [proof] was about to be sent: the seller may have it. */
    val receiptTried: Boolean = false,
    /** The one wallet that was asked and may have paid: [OrderPayments.checkAgain] asks no other. Null when none was yet. */
    val payer: String? = null,
    /** The invoice was opened in another wallet before one here was asked: that one may have paid it too. */
    val openedElsewhere: Boolean = false,
    /** The ecash is on its way back into the wallet: the seller must not get it any more. */
    val returning: Boolean = false,
) {
    val key: OrderKey? get() = OrderKey.parse(order)

    val isSettled: Boolean get() = state == OrderPaymentState.RECEIPT_SENT

    fun toProof() = PaymentProofTag(medium, reference, proof)

    val isLightning: Boolean get() = PaymentMedium.of(medium) == PaymentMedium.LIGHTNING

    val isEcash: Boolean get() = PaymentMedium.of(medium) == PaymentMedium.ECASH

    /** Ecash that left the wallet and that no receipt carried: the wallet can have it back. */
    val canGoBack: Boolean get() = state == OrderPaymentState.PAID && isEcash && proof != null && !receiptTried

    /** Without the proof, which may be spendable money. */
    override fun toString(): String = "OrderPaymentRecord($medium, $amountInSats sats, $state)"
}

/** An order I placed that no relay said it has: [rumor] is the message, sent again as it is. */
@Immutable
@Serializable
data class UnconfirmedOrder(
    val id: String,
    val rumor: String,
) {
    /** Without the message: it holds an address. */
    override fun toString(): String = "UnconfirmedOrder($id)"
}

/** What the marketplace keeps on this device, encrypted and never synced. */
@Immutable
@Serializable
data class MarketDeviceState(
    /** Kept only when the buyer asked for it. */
    val delivery: DeliveryDetails? = null,
    val payments: List<OrderPaymentRecord> = emptyList(),
    /** When a saved state that couldn't be read was replaced by this one: payments made before are not in it. */
    val paymentsLostAt: Long? = null,
    /** Whether the buyer has seen that. */
    val toldOfLoss: Boolean = false,
    /** Whether the marketplace also asks the marketplace relays. */
    val relays: MarketRelayChoice = MarketRelayChoice.UNASKED,
    /** For each order somebody placed with me, [OrderKey.toValue], the id of the creation I answered or chose. */
    val versions: Map<String, String> = emptyMap(),
    /** Kept until a relay takes them: nowhere else has them once the app closes. */
    val unconfirmed: List<UnconfirmedOrder> = emptyList(),
) {
    fun encode(): String = JSON.encodeToString(serializer(), this)

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true }

        /**
         * What was saved: a fresh state for null, nothing saved, and one that says its payments are lost
         * for a [text] that can't be read. The caller keeps that text aside.
         */
        fun restore(
            text: String?,
            now: Long = TimeUtils.now(),
        ): MarketDeviceState = if (text == null) MarketDeviceState() else decode(text) ?: MarketDeviceState(paymentsLostAt = now)

        fun decode(text: String): MarketDeviceState? =
            try {
                JSON.decodeFromString(serializer(), text)
            } catch (e: IllegalArgumentException) {
                // Not the exception itself: its message quotes the text.
                Log.w("MarketDeviceState") { "Could not read the saved marketplace state: ${e::class.simpleName}" }
                null
            }
    }
}

/**
 * [MarketDeviceState] with changes that are on disk when they return: a payment has to be written
 * down before it is made. [paying] is the one lock on the account's order payments in this process.
 */
class MarketDeviceStore(
    private val state: MutableStateFlow<MarketDeviceState> = MutableStateFlow(MarketDeviceState()),
    /** False for an account that is never saved: what is written here is gone when the app closes. */
    val outlivesSession: Boolean = true,
    /** Whose state this is: every store of one account in this process pays one at a time. */
    account: HexKey? = null,
    private val persist: suspend () -> Unit = {},
) {
    private val gate = MarketDeviceGate.of(state, account)

    /** Something in memory that a failed write left out of the disk. Guarded by the gate's `writing`. */
    private var isUnwritten = false
    val paying: Mutex get() = gate.paying

    /** The order a payment, a receipt or a check is under way for, in any store of the account. */
    val running: StateFlow<OrderKey?> = gate.running.asStateFlow()

    val flow: StateFlow<MarketDeviceState> = state.asStateFlow()

    /** Makes [change], on disk when it returns. When it can't be written it is not made, and this throws. */
    suspend fun update(change: (MarketDeviceState) -> MarketDeviceState) = write(isFact = false, change)

    /**
     * Makes a [change] that happened whatever the disk says. When it can't be written it stays in memory,
     * goes out with the next write, and this only logs. Never for money that is lost with the memory.
     */
    suspend fun note(change: (MarketDeviceState) -> MarketDeviceState) =
        try {
            write(isFact = true, change)
        } catch (e: CancellationException) {
            throw e
        } catch (e: UserNoticeException) {
            throw e
        } catch (e: Exception) {
            Log.w("MarketDeviceState", "A change to an order payment is only in memory", e)
        }

    private suspend fun write(
        isFact: Boolean,
        change: (MarketDeviceState) -> MarketDeviceState,
    ) = gate.writing.withLock {
        val before = state.value
        val after = change(before)
        if (after == before && !isUnwritten) return@withLock
        state.value = after
        try {
            persist()
            isUnwritten = false
        } catch (e: Throwable) {
            if (isFact && e is Exception && e !is CancellationException) isUnwritten = true else state.value = before
            throw e
        }
    }

    /**
     * Runs [block], the only one at work on the account's order payments, to its end: a cancelled screen
     * must not leave money unaccounted for. It sees what another store of the account did for [key].
     */
    suspend fun <T> payingFor(
        key: OrderKey,
        block: suspend () -> T,
    ): T =
        gate.paying.withLock {
            withContext(NonCancellable) {
                gate.running.value = key
                try {
                    catchUp(key)
                    block()
                } finally {
                    gate.last[key] = MarketDeviceGate.Seen(state, paymentOf(key))
                    gate.running.value = null
                }
            }
        }

    private suspend fun catchUp(key: OrderKey) {
        val seen = gate.last[key]?.takeIf { it.by !== state } ?: return
        if (seen.record != paymentOf(key)) replaceUnsettled(key, seen.record)
    }

    /** Whether the buyer still has to hear that saved payments were lost. [toldOfLoss] once they did. */
    val lossIsUntold: Boolean get() = state.value.paymentsLostAt != null && !state.value.toldOfLoss

    suspend fun toldOfLoss() = update { it.copy(toldOfLoss = true) }

    fun versions(): Map<OrderKey, String> =
        state.value.versions.entries
            .mapNotNull { (key, id) -> OrderKey.parse(key)?.let { it to id } }
            .toMap()

    suspend fun keepVersion(
        key: OrderKey,
        version: String,
    ) = update { now ->
        val others = (now.versions - key.toValue()).entries.toList().takeLast(MAX_VERSIONS - 1)
        now.copy(versions = others.associate { it.key to it.value } + (key.toValue() to version))
    }

    fun unconfirmed(): List<OrderCreationEvent> = state.value.unconfirmed.mapNotNull { Event.fromJsonOrNull(it.rumor) as? OrderCreationEvent }

    /** Keeps [order] while [isConfirmed] is false, and drops it once a relay has it. */
    suspend fun keepUnconfirmed(
        order: OrderCreationEvent,
        isConfirmed: Boolean,
    ) = note { now ->
        val others = now.unconfirmed.filterNot { it.id == order.id }
        now.copy(unconfirmed = if (isConfirmed) others else others.takeLast(MAX_UNCONFIRMED - 1) + UnconfirmedOrder(order.id, order.toJson()))
    }

    suspend fun saveDelivery(details: DeliveryDetails?) = update { it.copy(delivery = details) }

    fun paymentOf(key: OrderKey): OrderPaymentRecord? = state.value.payments.lastOrNull { it.order == key.toValue() }

    /** Puts [record] in the place of the order's last unsettled one, or after the settled ones. */
    suspend fun save(record: OrderPaymentRecord) = update { it.with(record) }

    /** [save] for what already happened: see [note]. */
    suspend fun noteOf(record: OrderPaymentRecord) = note { it.with(record) }

    private fun MarketDeviceState.with(record: OrderPaymentRecord): MarketDeviceState {
        val others = payments.filterNot { it.order == record.order && !it.isSettled && it.reference == record.reference }
        // Old settled ones make room; an unsettled one never does.
        val drop = others.filter { it.isSettled }.dropLast(MAX_SETTLED).toSet()
        return copy(payments = others.filterNot { it in drop } + record)
    }

    /** The payment [record] is of, as it is here now. */
    private fun MarketDeviceState.same(record: OrderPaymentRecord) = payments.lastOrNull { it.order == record.order && it.reference == record.reference && it.proof == record.proof }

    private fun MarketDeviceState.replace(
        old: OrderPaymentRecord,
        new: OrderPaymentRecord,
    ) = copy(payments = payments.map { if (it === old) new else it })

    /**
     * A receipt with [paid]'s proof goes out now: from here on the seller may have it, and ecash can't be
     * taken back. So for ecash this has to be on disk, or the receipt waits; nothing is lost by that.
     * @throws UserNoticeException when it was, or is being, taken back.
     */
    suspend fun startReceipt(paid: OrderPaymentRecord) {
        val change = { now: MarketDeviceState ->
            val held = now.same(paid)
            if (held?.returning == true || paid.proof in gate.returned) throw UserNoticeException(MarketNotice.EcashGoingBack)
            if (held == null || held.receiptTried) now else now.replace(held, held.copy(receiptTried = true))
        }
        if (paid.isEcash) update(change) else note(change)
    }

    /**
     * The ecash of [paid] goes back into the wallet from now on, and to nobody else.
     * @throws UserNoticeException when the seller may have it.
     */
    suspend fun startReturn(paid: OrderPaymentRecord) =
        update { now ->
            val held = now.same(paid)
            if (held?.canGoBack != true) throw UserNoticeException(MarketNotice.NotPossibleNow)
            if (held.returning) now else now.replace(held, held.copy(returning = true))
        }

    /** It is back: a receipt that was written with it must never go out. */
    suspend fun endReturn(paid: OrderPaymentRecord) =
        note { now ->
            paid.proof?.let { gate.returned += it }
            now.copy(payments = now.payments.filterNot { it === now.same(paid) })
        }

    suspend fun forgetUnsettled(key: OrderKey) = update { it.withoutUnsettled(key) }

    /** [forgetUnsettled] when nothing was paid for sure: see [note]. */
    suspend fun noteUnpaid(key: OrderKey) = note { it.withoutUnsettled(key) }

    /** [record], which already happened, instead of what was open for the order: see [note]. */
    suspend fun replaceUnsettled(
        key: OrderKey,
        record: OrderPaymentRecord?,
    ) = note { now -> now.withoutUnsettled(key).let { if (record == null || record in it.payments) it else it.with(record) } }

    private fun MarketDeviceState.withoutUnsettled(key: OrderKey) = copy(payments = payments.filterNot { it.order == key.toValue() && !it.isSettled })

    companion object {
        private const val MAX_SETTLED = 200
        private const val MAX_VERSIONS = 2_000
        private const val MAX_UNCONFIRMED = 50
    }
}
