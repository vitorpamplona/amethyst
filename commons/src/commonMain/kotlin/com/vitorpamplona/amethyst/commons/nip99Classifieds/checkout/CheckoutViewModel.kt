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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.DeliveryDetails
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketDeviceStore
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderActions
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderBook
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderDraft
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPaymentOutcome
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPayments
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.UserNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.service.lnurl.LnurlHttpTransport
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.newOrderId
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlin.reflect.KClass

/** What still keeps the order from being sent, in the order a form asks for it. */
enum class CheckoutMissing {
    /** The seller sells somewhere else, or not at all: [CheckoutState.seller] says which. */
    CANNOT_BE_BOUGHT_HERE,
    VARIATION,

    /** A line's own problem: see [CheckoutLine.problems]. */
    LINE,

    /** Country, name, street and city. */
    ADDRESS,

    /** There are ways to send it and none is picked. */
    SHIPPING_OPTION,

    /** The seller sends it, but not there or not that much. */
    DOES_NOT_SHIP_THERE,

    /** The total in sats is unknown: a bitcoin price is missing. */
    RATE,
}

enum class CheckoutStep {
    FILLING,
    SENDING,

    /** Sent to the relays; [CheckoutState.order] is it. */
    PLACED,

    /** Paying the seller directly, after the order was sent. */
    PAYING,

    /** The direct payment ended: [CheckoutState.payment] says how. */
    PAID_OR_NOT,
}

@Immutable
data class CheckoutState(
    /** The listing the buyer opened: a `variable` family, one of its variations or a simple product. */
    val listing: ClassifiedsEvent,
    val variations: List<ClassifiedsEvent> = emptyList(),
    /** What will be ordered. Null until a variation is picked. */
    val selected: ClassifiedsEvent? = null,
    val quantity: Long = 1,
    /** Null while it is being looked up. */
    val seller: SellerCheckoutOptions? = null,
    /** The variations or the shipping options are being looked up. */
    val isLoadingListing: Boolean = true,
    /** What the seller names is still being asked for: see [isShippingPending]. */
    val isLookingForShipping: Boolean = true,
    val delivery: DeliveryDetails = DeliveryDetails(),
    /** Keep [delivery] on this device for the next order. Off unless the buyer turns it on. */
    val rememberDelivery: Boolean = false,
    val note: String = "",
    val quote: CheckoutQuote,
    /** What the rate source said, by currency. A currency that is still being asked for is absent. */
    val rates: Map<String, ExchangeRateLookup> = emptyMap(),
    val missing: Set<CheckoutMissing> = emptySet(),
    val step: CheckoutStep = CheckoutStep.FILLING,
    /** The order, once it is on its way or tried to be. */
    val order: OrderKey? = null,
    /** What went wrong in the last try, until the next one. */
    val notice: UserNotice? = null,
    /** What a direct payment came to. */
    val payment: OrderPaymentOutcome? = null,
) {
    val shipping: ShippingQuote get() = quote.shipping

    /** Whether to show the address fields. An address is only needed for something that is sent. */
    val showsAddress: Boolean get() = shipping.need != DeliveryNeed.NONE && quote.shippingChoice?.isPickup != true

    /** An order that may have gone out can only go again as it is. */
    val canChange: Boolean get() = step == CheckoutStep.FILLING && order == null

    /** The seller published what sending it costs, and it is still being looked for: no order goes without it yet. */
    val isShippingPending: Boolean get() = isLoadingListing || (isLookingForShipping && quote.isShippingNotLoaded)

    val canSubmit: Boolean get() = missing.isEmpty() && seller != null && !isShippingPending && step == CheckoutStep.FILLING

    /** The payment that can be made along with the order: only when the whole total is known. */
    val directPayment: DirectPayment? get() = seller?.directPayment?.takeIf { !quote.isBeforeShipping && (quote.totalInSats ?: 0L) > 0L }
}

/**
 * One checkout, with one seller. [state] is the whole form; each change works out the quote again
 * from what the seller published. [submit] sends the order once, however often it is called.
 */
@Stable
class CheckoutViewModel(
    listing: ClassifiedsEvent,
    private val me: HexKey?,
    private val source: CheckoutSource,
    private val exchangeRates: ExchangeRates,
    private val book: OrderBook,
    private val actions: OrderActions,
    private val payments: OrderPayments,
    private val store: MarketDeviceStore,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    quantity: Long = 1,
    private val sellsDigitalGoods: Boolean = true,
    private val now: () -> Long = TimeUtils::now,
) : ViewModel() {
    /** The draft of the last try. The same form keeps its order id, so trying again can't order twice. */
    private var tried: OrderDraft? = null

    @Volatile
    private var catalog = ShippingCatalog()

    /** The buyer's pick; the quote falls back to the only choice there is. */
    private val wantedShipping = MutableStateFlow<Address?>(null)
    private val asking = MutableStateFlow<Set<String>>(emptySet())
    private var looking: Job? = null

    private val _state: MutableStateFlow<CheckoutState>
    val state: StateFlow<CheckoutState>

    init {
        val saved = store.flow.value.delivery
        val selected = listing.takeIf { it.productType()?.isVariable() != true }
        val first =
            CheckoutState(
                listing = listing,
                selected = selected,
                quantity = quantity.coerceIn(1, CheckoutQuote.MAX_QUANTITY),
                delivery = saved ?: DeliveryDetails(),
                rememberDelivery = saved != null,
                quote = CheckoutQuote.of(listing.pubKey, emptyList(), ShippingQuote.NONE, null, emptyMap()),
            )
        _state = MutableStateFlow(first.quoted())
        state = _state.asStateFlow()
        loadSeller()
        loadListing()
    }

    /** Null puts the choice back: nothing is ordered until one is picked. */
    fun selectVariation(product: ClassifiedsEvent?) = edit { it.copy(selected = product) }

    fun setQuantity(quantity: Long) = edit { it.copy(quantity = quantity.coerceIn(1, CheckoutQuote.MAX_QUANTITY)) }

    fun setDelivery(details: DeliveryDetails) = edit { it.copy(delivery = details) }

    fun setRememberDelivery(remember: Boolean) = edit { it.copy(rememberDelivery = remember) }

    fun setNote(note: String) = edit { it.copy(note = note) }

    fun selectShipping(option: Address) {
        wantedShipping.value = option.normalized()
        edit { it }
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    /** Asks again for whatever didn't load: the seller, the options or a rate. */
    fun reload() {
        if (_state.value.seller
                ?.seller
                ?.isLoaded != true
        ) {
            loadSeller()
        }
        loadListing()
        edit { it.copy(rates = it.rates.filterValues { rate -> rate is ExchangeRateLookup.Found }) }
    }

    /** Asks for the bitcoin price again; the one in use stays until the answer. */
    fun refreshRates() {
        if (_state.value.step != CheckoutStep.FILLING) return
        val known =
            _state.value.rates.keys
                .toList()
        known.forEach { ask(it) }
        askForRates()
    }

    /**
     * Sends the order, or sends it again when the last try failed. With [payNow] it then pays the
     * seller the way they prefer ([CheckoutState.directPayment]).
     */
    fun submit(payNow: Boolean = false) {
        val before = _state.value
        if (!before.canSubmit) return
        // One of two quick taps wins; the other finds the step changed.
        if (!_state.compareAndSet(before, before.copy(step = CheckoutStep.SENDING, notice = null))) return
        viewModelScope.launch(dispatcher) {
            try {
                if (!ratesAreFresh(before)) return@launch
                val key = send(before)
                rememberOrForget(before)
                _state.update { it.copy(step = CheckoutStep.PLACED, order = key) }
                val direct = before.directPayment
                if (payNow && direct != null) payDirectly(key, direct)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Checkout", "The order was not sent", e)
                // Shipping that loaded while it was being sent counts from the next try.
                _state.update { it.copy(step = CheckoutStep.FILLING, notice = (e as? UserNoticeException)?.notice ?: MarketNotice.OrderNotSent).quotedWhileAForm() }
            }
        }
    }

    private suspend fun send(form: CheckoutState): OrderKey {
        val before = tried
        val same = if (form.order != null) before else before?.let { form.toDraft(it.orderId) }?.takeIf { it == before }
        // A form changed after a failed try is another order: only the first one under an id counts.
        val draft = same ?: form.toDraft(newOrderId())
        tried = draft
        val key = OrderKey(requireNotNull(me), draft.merchant, draft.orderId)
        // The first try is already in the book when only its delivery failed: the same order goes again.
        val earlier = book[key]?.creation
        val sent = if (earlier != null) actions.resend(earlier) else actions.place(draft)
        // Only queued: the form stays, and trying again sends the same order.
        if (!sent.isAccepted) {
            // It may still go out, so from here the form can't become another order.
            _state.update { it.copy(order = key) }
            throw UserNoticeException(MarketNotice.NotConfirmedByRelay)
        }
        return key
    }

    private fun CheckoutState.toDraft(orderId: String): OrderDraft {
        val product = requireNotNull(selected)
        return OrderDraft(
            merchant = product.pubKey,
            items = listOf(OrderItemTag(product.address(), quantity)),
            amountInSats = requireNotNull(quote.totalInSats),
            shippingOption = quote.shippingChoice?.address,
            // What isn't needed isn't sent, even when the form still holds it.
            address = if (showsAddress) delivery.toOrderAddress() else null,
            email = delivery.email,
            phone = delivery.phone,
            notes = note,
            orderId = orderId,
        )
    }

    private suspend fun rememberOrForget(form: CheckoutState) {
        val keep = form.delivery.takeIf { form.rememberDelivery }
        if (keep == null && store.flow.value.delivery == null) return
        try {
            store.saveDelivery(keep)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The order is sent: a form that wasn't kept is not worth an error.
            Log.w("Checkout", "Could not keep the delivery details", e)
        }
    }

    private suspend fun payDirectly(
        key: OrderKey,
        direct: DirectPayment,
    ) {
        _state.update { it.copy(step = CheckoutStep.PAYING) }
        val outcome =
            try {
                when (direct) {
                    is DirectPayment.ToLightningAddress -> payments.payDirectly(key, direct.address)
                    is DirectPayment.WithEcash -> payments.payDirectlyWithEcash(key, direct.mints)
                }
            } catch (e: UserNoticeException) {
                OrderPaymentOutcome.NotPaid(e.notice)
            }
        _state.update { it.copy(step = CheckoutStep.PAID_OR_NOT, payment = outcome) }
    }

    /** A total made with an old rate is worked out again, and when it moved the buyer sees it before anything is sent. */
    private suspend fun ratesAreFresh(form: CheckoutState): Boolean {
        val old =
            form.quote.rates.values
                .filter { now() - it.time > MAX_RATE_AGE }
        if (old.isEmpty()) return true
        old.forEach { rate ->
            val answer = exchangeRates.rateOf(rate.currency)
            _state.update { it.copy(rates = it.rates + (rate.currency to answer)) }
        }
        _state.update { it.quoted() }
        if (_state.value.quote.totalInSats == form.quote.totalInSats) return true
        _state.update { it.copy(step = CheckoutStep.FILLING, notice = MarketNotice.TotalChanged).quoted() }
        return false
    }

    private fun loadSeller() {
        viewModelScope.launch(dispatcher) {
            val seller = source.seller(_state.value.listing)
            _state.update { it.copy(seller = SellerCheckoutOptions.of(it.listing, seller, me, sellsDigitalGoods)).quoted() }
        }
    }

    /**
     * Looks for the variations and the shipping until all the seller names is here. Right after the
     * app starts the relays may not answer yet, so a first look that finds nothing means nothing.
     * The buyer waits for a cost that is missing, but not past [PATIENCE_MS].
     */
    private fun loadListing() {
        looking?.cancel()
        looking =
            viewModelScope.launch(dispatcher) {
                _state.update { it.copy(isLoadingListing = true, isLookingForShipping = true) }
                val patience =
                    launch {
                        delay(PATIENCE_MS)
                        _state.update { it.copy(isLoadingListing = false, isLookingForShipping = false) }
                    }
                for (wait in LOOK_AGAIN_AFTER_MS) {
                    if (look() || _state.value.order != null) break
                    delay(wait)
                }
                patience.cancel()
                _state.update { it.copy(isLookingForShipping = false) }
            }
    }

    /** True when everything the seller names was found. */
    private suspend fun look(): Boolean {
        val listing = _state.value.listing
        val variations = source.variationsOf(listing)
        val products = variations.ifEmpty { listOf(listing) }
        val found = source.shippingFor(products)
        catalog = found
        _state.update { it.copy(variations = variations, isLoadingListing = false).quotedWhileAForm() }
        askForRates()
        val isAFamily = listing.productType()?.isVariable() == true
        return (!isAFamily || variations.isNotEmpty()) && products.all { it.deliveryNeed() == DeliveryNeed.NONE || found.hasAllOf(it) }
    }

    /** Changes the form while it is one: an order on its way no longer changes. */
    private fun edit(change: (CheckoutState) -> CheckoutState) {
        _state.update { if (it.canChange) change(it).quoted() else it }
        askForRates()
    }

    private fun askForRates() {
        val now = _state.value
        val cart = now.cart()
        val wanted = CheckoutQuote.currenciesToConvert(cart, now.shipping) - now.rates.keys
        wanted.forEach { ask(it) }
    }

    private fun ask(currency: String) {
        if (currency in asking.getAndUpdate { it + currency }) return
        viewModelScope.launch(dispatcher) {
            try {
                val answer = exchangeRates.rateOf(currency)
                // A form being sent keeps the total its buyer agreed to.
                _state.update { state ->
                    val keepsOld = answer !is ExchangeRateLookup.Found && state.rates[currency] is ExchangeRateLookup.Found
                    if (keepsOld || state.step != CheckoutStep.FILLING) state else state.copy(rates = state.rates + (currency to answer)).quoted()
                }
            } finally {
                asking.update { it - currency }
            }
        }
    }

    private fun CheckoutState.cart(): List<CartLine> = listOfNotNull(selected?.let { CartLine(it, quantity) })

    /** An order on its way keeps the total its buyer agreed to. */
    private fun CheckoutState.quotedWhileAForm(): CheckoutState = if (canChange) quoted() else this

    private fun CheckoutState.quoted(): CheckoutState {
        val cart = cart()
        val shipping = ShippingQuote.of(cart, Destination(delivery.country, delivery.region), catalog)
        val choice = shipping.choice(wantedShipping.value) ?: shipping.onlyChoice
        val found = rates.values.filterIsInstance<ExchangeRateLookup.Found>().associate { it.rate.currency to it.rate }
        val next = copy(quote = CheckoutQuote.of(listing.pubKey, cart, shipping, choice, found))
        return next.copy(missing = next.whatIsMissing())
    }

    private fun CheckoutState.whatIsMissing(): Set<CheckoutMissing> =
        buildSet {
            if (me == null || (seller != null && seller.action != CheckoutAction.Buy)) add(CheckoutMissing.CANNOT_BE_BOUGHT_HERE)
            if (selected == null) {
                add(CheckoutMissing.VARIATION)
                return@buildSet
            }
            if (quote.hasLineProblems) add(CheckoutMissing.LINE)
            if (shipping.need == DeliveryNeed.SHIPPED) {
                if (quote.shippingChoice?.isPickup != true && !delivery.canBeDelivered()) add(CheckoutMissing.ADDRESS)
                if (shipping.choices.isNotEmpty() && quote.shippingChoice == null) add(CheckoutMissing.SHIPPING_OPTION)
                // One that hasn't loaded may go there.
                if (shipping.choices.isEmpty() && shipping.refused.isNotEmpty() && !shipping.isIncomplete) add(CheckoutMissing.DOES_NOT_SHIP_THERE)
            }
            if (quote.totalInSats == null && !quote.hasLineProblems) add(CheckoutMissing.RATE)
        }

    class Factory(
        private val account: Account,
        private val listing: ClassifiedsEvent,
        private val exchangeRates: ExchangeRates,
        private val lnurl: LnurlHttpTransport,
        private val quantity: Long = 1,
        private val sellsDigitalGoods: Boolean = true,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(
            modelClass: KClass<T>,
            extras: CreationExtras,
        ): T =
            CheckoutViewModel(
                listing = listing,
                me = account.signer.pubKey,
                source = AccountCheckoutSource(account),
                exchangeRates = exchangeRates,
                book = account.orderBook,
                actions = account.orderActions,
                payments = account.orderPayments(lnurl),
                store = account.marketStore,
                quantity = quantity,
                sellsDigitalGoods = sellsDigitalGoods,
            ) as T
    }

    companion object {
        /** A rate the buyer has looked at for longer than this is asked for again before the order goes. */
        private const val MAX_RATE_AGE = 10 * 60L

        /** How long the buyer waits for a shipping cost that hasn't loaded, before the form says so and lets them go on. */
        internal const val PATIENCE_MS = 20_000L

        /** The pauses between looks. They go on past [PATIENCE_MS]: a cost that loads late still counts. */
        private val LOOK_AGAIN_AFTER_MS = longArrayOf(1_000, 2_000, 4_000, 8_000, 15_000, 30_000, 60_000, 120_000)
    }
}
