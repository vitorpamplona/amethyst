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
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderAddress
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    /** The wallet the buyer picked, to ask the same one again. Null when the payment order chose. */
    val payer: String? = null,
) {
    val key: OrderKey? get() = OrderKey.parse(order)

    val isSettled: Boolean get() = state == OrderPaymentState.RECEIPT_SENT

    fun toProof() = PaymentProofTag(medium, reference, proof)

    val isLightning: Boolean get() = PaymentMedium.of(medium) == PaymentMedium.LIGHTNING

    /** Ecash that left the wallet and that no receipt carried: the wallet can have it back. */
    val canGoBack: Boolean get() = state == OrderPaymentState.PAID && PaymentMedium.of(medium) == PaymentMedium.ECASH && proof != null && !receiptTried

    /** Without the proof, which may be spendable money. */
    override fun toString(): String = "OrderPaymentRecord($medium, $amountInSats sats, $state)"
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
 * down before it is made. One per account, so [paying] is the one lock on its order payments.
 */
class MarketDeviceStore(
    private val state: MutableStateFlow<MarketDeviceState> = MutableStateFlow(MarketDeviceState()),
    private val persist: suspend () -> Unit = {},
) {
    private val writing = Mutex()
    val paying = Mutex()

    val flow: StateFlow<MarketDeviceState> = state.asStateFlow()

    suspend fun update(change: (MarketDeviceState) -> MarketDeviceState) =
        writing.withLock {
            val before = state.value
            val after = change(before)
            if (after == before) return@withLock
            state.value = after
            try {
                persist()
            } catch (e: Throwable) {
                state.value = before
                throw e
            }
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

    suspend fun saveDelivery(details: DeliveryDetails?) = update { it.copy(delivery = details) }

    fun paymentOf(key: OrderKey): OrderPaymentRecord? = state.value.payments.lastOrNull { it.order == key.toValue() }

    /** Puts [record] in the place of the order's last unsettled one, or after the settled ones. */
    suspend fun save(record: OrderPaymentRecord) =
        update { now ->
            val others = now.payments.filterNot { it.order == record.order && !it.isSettled && it.reference == record.reference }
            // Old settled ones make room; an unsettled one never does.
            val drop = others.filter { it.isSettled }.dropLast(MAX_SETTLED).toSet()
            now.copy(payments = others.filterNot { it in drop } + record)
        }

    suspend fun forgetUnsettled(key: OrderKey) = update { now -> now.copy(payments = now.payments.filterNot { it.order == key.toValue() && !it.isSettled }) }

    companion object {
        private const val MAX_SETTLED = 200
        private const val MAX_VERSIONS = 2_000
    }
}
