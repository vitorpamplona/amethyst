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
import com.vitorpamplona.amethyst.commons.nip99Classifieds.listingStatus
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.tags.PaymentPreference
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.VisibilityTag

/** The app a seller recommends for their listings (NIP-89), and the page of this listing in it. */
@Immutable
data class SellerApp(
    val name: String?,
    val url: String,
) {
    /** Where the link really goes, whatever [name] says. */
    val host: String
        get() =
            url
                .substringAfter("://")
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .substringAfterLast('@')
                .lowercase()
}

/** What a seller published about selling. */
@Immutable
data class SellerInfo(
    val pubkey: HexKey,
    /** Their profile says how they want to be paid. An unknown value reads as manual. */
    val preference: PaymentPreference = PaymentPreference.MANUAL,
    /** They wrote a `payment_preference`, whatever it says: they take orders. */
    val statesPreference: Boolean = false,
    val lightningAddress: String? = null,
    /** Mints whose ecash they accept (kind 10019). */
    val ecashMints: List<String> = emptyList(),
    val app: SellerApp? = null,
    /** They list relays for private messages (kind 10050). Without them an order may never be read. */
    val hasMessageRelays: Boolean = false,
    /** False when their profile didn't arrive in time: the rest is what holds for a seller nothing is known of. */
    val isLoaded: Boolean = true,
)

enum class AskReason {
    /** No price or no currency: there is nothing to add up. */
    NO_PRICE,

    /** Sold, inactive or out of stock. */
    NOT_FOR_SALE,

    /** An ordinary NIP-99 ad: nothing says its seller's app reads orders. */
    DOES_NOT_TAKE_ORDERS,

    /** An ordinary NIP-99 ad of a seller whose profile didn't load: it may say they take orders. */
    SELLER_NOT_LOADED,

    /** A digital product on a platform whose store doesn't let apps sell them. */
    NO_DIGITAL_SALES_HERE,
}

/** The one main button on a listing. */
sealed interface CheckoutAction {
    /** Order it here. */
    data object Buy : CheckoutAction

    /** The seller sells through their own app: open the listing there. */
    data class OpenApp(
        val app: SellerApp,
    ) : CheckoutAction

    /** Message the seller. */
    data class Ask(
        val reason: AskReason,
    ) : CheckoutAction

    /** The user's own listing: nothing to buy. */
    data object Own : CheckoutAction
}

/** A way to pay along with the order, without waiting for the seller's request. */
sealed interface DirectPayment {
    data class ToLightningAddress(
        val address: String,
    ) : DirectPayment

    data class WithEcash(
        val mints: List<String>,
    ) : DirectPayment
}

@Immutable
data class SellerCheckoutOptions(
    val seller: SellerInfo,
    val action: CheckoutAction,
    /** Null for the manual flow, or when they prefer a direct one but published nothing to pay to. */
    val directPayment: DirectPayment?,
) {
    companion object {
        /** [me] is the buyer. For a `variable` product pass the parent: its variations are chosen in the checkout. [sellsDigitalGoods] is the platform's rule. */
        fun of(
            product: ClassifiedsEvent,
            seller: SellerInfo,
            me: HexKey?,
            sellsDigitalGoods: Boolean = true,
        ): SellerCheckoutOptions {
            val direct =
                when (seller.preference) {
                    PaymentPreference.MANUAL -> null
                    PaymentPreference.LUD16 -> seller.lightningAddress?.let { DirectPayment.ToLightningAddress(it) }
                    PaymentPreference.ECASH -> seller.ecashMints.ifEmpty { null }?.let { DirectPayment.WithEcash(it) }
                }
            return SellerCheckoutOptions(seller, action(product, seller, me, sellsDigitalGoods), direct)
        }

        private fun action(
            product: ClassifiedsEvent,
            seller: SellerInfo,
            me: HexKey?,
            sellsDigitalGoods: Boolean,
        ): CheckoutAction {
            if (product.pubKey == me) return CheckoutAction.Own
            val isFamily = product.productType()?.isVariable() == true
            if (hasEnded(product)) return CheckoutAction.Ask(AskReason.NOT_FOR_SALE)
            if (!isFamily && MarketMoney.of(product.price()) == null) return CheckoutAction.Ask(AskReason.NO_PRICE)
            if (!isFamily && !product.isForSale()) return CheckoutAction.Ask(AskReason.NOT_FOR_SALE)
            // Their app would sell it too.
            if (!sellsDigitalGoods && product.deliveryNeed() == DeliveryNeed.NONE) return CheckoutAction.Ask(AskReason.NO_DIGITAL_SALES_HERE)
            if (seller.preference == PaymentPreference.MANUAL && seller.app != null) return CheckoutAction.OpenApp(seller.app)
            if (!seller.statesPreference && !product.isOpenMarketsListing()) return CheckoutAction.Ask(if (seller.isLoaded) AskReason.DOES_NOT_TAKE_ORDERS else AskReason.SELLER_NOT_LOADED)
            return CheckoutAction.Buy
        }

        /** Sold, ended, withdrawn or out of stock, whoever sells it. A family's own stock says nothing. */
        fun hasEnded(product: ClassifiedsEvent): Boolean = product.listingStatus()?.gone == true

        /** It carries what only the shops that take orders write. */
        private fun ClassifiedsEvent.isOpenMarketsListing(): Boolean = productType() != null || stock() != null || shippingOptions().isNotEmpty()
    }
}

/**
 * Whether it can be bought by somebody who has its link. [ClassifiedsEvent.isPurchasable] also
 * refuses `visibility: hidden`, which keeps a listing out of the catalog but not off sale: shops
 * sell such products through an event's page.
 */
fun ClassifiedsEvent.isForSale(): Boolean =
    if (isHidden()) {
        ClassifiedsEvent(id, pubKey, createdAt, tags.filterNot { it.firstOrNull() == VisibilityTag.TAG_NAME }.toTypedArray(), content, sig).isPurchasable()
    } else {
        isPurchasable()
    }
