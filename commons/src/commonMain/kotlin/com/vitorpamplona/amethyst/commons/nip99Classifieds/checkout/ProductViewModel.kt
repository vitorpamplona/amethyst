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
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.reflect.KClass

/** The one main button of a product page. */
sealed interface ProductAction {
    /** The seller is still being looked up. */
    data object Loading : ProductAction

    /** Buy [product], [ProductState.quantity] of it. */
    data class Buy(
        val product: ClassifiedsEvent,
    ) : ProductAction

    /** It can be bought once [missing] options have a value. A null option is chosen by title. */
    data class ChooseVariant(
        val missing: List<String?>,
    ) : ProductAction

    /** What the seller published says: open their app, or ask them. */
    data class OpenApp(
        val app: SellerApp,
    ) : ProductAction

    data class Ask(
        val reason: AskReason,
    ) : ProductAction

    /** The user's own listing. */
    data object Own : ProductAction
}

@Immutable
data class ProductState(
    /** The listing the page was opened with. */
    val listing: ClassifiedsEvent,
    /** The `variable` listing it belongs to, itself included. Null for a simple product. */
    val family: ClassifiedsEvent? = null,
    val variants: ListingVariants? = null,
    val picks: VariantPicks = emptyMap(),
    val quantity: Long = 1,
    val seller: SellerInfo? = null,
    val isLoadingVariants: Boolean = false,
    /** Null until the shipping options are found, and for what is not shipped. */
    val shipping: ShippingSummary? = null,
    val action: ProductAction = ProductAction.Loading,
) {
    /** The variation picked, or the simple product. */
    val selected: ClassifiedsEvent?
        get() =
            when {
                family == null -> listing.takeIf { it.productType()?.isVariable() != true }
                variants == null -> listing.takeIf { it.address() != family.address() }
                else -> variants.find(picks)
            }

    /** Whose price, pictures and facts the page shows. */
    val shown: ClassifiedsEvent get() = selected ?: family ?: listing

    val choices: List<VariantChoice> get() = variants?.choices(picks).orEmpty()

    /** The most that can be ordered; null when the seller keeps no count. */
    val maxQuantity: Long? get() = selected?.stock()?.takeIf { it > 0 }?.coerceAtMost(CheckoutQuote.MAX_QUANTITY)
}

/**
 * A listing's own page: its variations, what the buyer picked and the one thing they can do.
 * [show] takes each new version of the listing while the page is open.
 */
@Stable
class ProductViewModel(
    listing: ClassifiedsEvent,
    private val me: HexKey?,
    private val source: CheckoutSource,
    private val sellsDigitalGoods: Boolean = true,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val _state = MutableStateFlow(ProductState(listing, family = listing.takeIf { it.productType()?.isVariable() == true }, isLoadingVariants = listing.isInAFamily()).acted())
    val state: StateFlow<ProductState> = _state.asStateFlow()

    private var loading: Job? = null
    private var asking: Job? = null

    init {
        load()
    }

    /** A new version of the listing arrived. */
    fun show(listing: ClassifiedsEvent) {
        if (_state.value.listing.id == listing.id) return
        _state.update { it.copy(listing = listing, family = if (listing.productType()?.isVariable() == true) listing else it.family).acted() }
        load()
    }

    fun pick(
        option: String?,
        value: String,
    ) = _state.update { state ->
        val variants = state.variants ?: return@update state
        state.copy(picks = variants.pick(state.picks, option, value)).withinStock().acted()
    }

    fun setQuantity(quantity: Long) = _state.update { it.copy(quantity = quantity.coerceAtLeast(1)).withinStock() }

    /** Looks for the seller's profile again, when it didn't load. */
    fun retrySeller() {
        if (_state.value.seller?.isLoaded != false) return
        _state.update { it.copy(seller = null).acted() }
        loadSeller()
    }

    private fun loadSeller() {
        asking?.cancel()
        asking =
            viewModelScope.launch(dispatcher) {
                val seller = source.seller(_state.value.listing)
                _state.update { it.copy(seller = seller).acted() }
            }
    }

    private fun load() {
        loadSeller()
        loading?.cancel()
        loading =
            viewModelScope.launch(dispatcher) {
                val listing = _state.value.listing
                if (!listing.isInAFamily()) {
                    _state.update { it.copy(family = null, variants = null, isLoadingVariants = false).acted() }
                    loadShipping(listOf(listing))
                    return@launch
                }
                val family = if (listing.productType()?.isVariable() == true) listing else source.parentOf(listing)
                val variants = family?.let { ListingVariants(it, source.variationsOf(it)) }?.takeIf { !it.isEmpty }
                _state.update { state ->
                    val picks =
                        when {
                            variants == null -> emptyMap()
                            state.picks.isNotEmpty() && variants.holds(state.picks) -> state.picks
                            else -> variants.picksOf(listing).ifEmpty { variants.initialPicks() }
                        }
                    state.copy(family = family, variants = variants, picks = picks, isLoadingVariants = false).withinStock().acted()
                }
                loadShipping(variants?.variations ?: listOf(listing))
            }
    }

    private suspend fun loadShipping(products: List<ClassifiedsEvent>) {
        val options = source.shippingFor(products).options.values
        _state.update { it.copy(shipping = ShippingSummary.of(products.first(), options)) }
    }

    private fun ProductState.withinStock(): ProductState = copy(quantity = quantity.coerceIn(1, maxQuantity ?: CheckoutQuote.MAX_QUANTITY))

    private fun ProductState.acted(): ProductState = copy(action = action())

    private fun ProductState.action(): ProductAction {
        if (listing.pubKey == me) return ProductAction.Own
        // A family that ended has ended whatever its variations say.
        if (family != null && SellerCheckoutOptions.hasEnded(family)) return ProductAction.Ask(AskReason.NOT_FOR_SALE)
        val product = selected
        // Nothing the seller could publish brings back a sold product: say so at once.
        if (product != null && SellerCheckoutOptions.hasEnded(product)) return ProductAction.Ask(AskReason.NOT_FOR_SALE)
        val seller = seller ?: return ProductAction.Loading
        return when (val action = SellerCheckoutOptions.of(product ?: family ?: listing, seller, me, sellsDigitalGoods).action) {
            CheckoutAction.Own -> {
                ProductAction.Own
            }

            is CheckoutAction.OpenApp -> {
                ProductAction.OpenApp(action.app)
            }

            is CheckoutAction.Ask -> {
                ProductAction.Ask(action.reason)
            }

            CheckoutAction.Buy -> {
                when {
                    product != null -> ProductAction.Buy(product)
                    isLoadingVariants -> ProductAction.Loading
                    variants?.isAnyForSale != true -> ProductAction.Ask(AskReason.NOT_FOR_SALE)
                    else -> ProductAction.ChooseVariant(variants.missing(picks))
                }
            }
        }
    }

    class Factory(
        private val account: Account,
        private val listing: ClassifiedsEvent,
        private val sellsDigitalGoods: Boolean,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(
            modelClass: KClass<T>,
            extras: CreationExtras,
        ): T = ProductViewModel(listing, account.signer.pubKey, AccountCheckoutSource(account), sellsDigitalGoods) as T
    }

    private companion object {
        fun ClassifiedsEvent.isInAFamily() = productType()?.isVariable() == true || parentProduct() != null
    }
}
