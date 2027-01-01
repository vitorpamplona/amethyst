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
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceRecurrence

/** Why one product can't be ordered as it is in the cart. */
enum class LineProblem {
    /** Sold, inactive, out of stock or withdrawn. */
    NOT_FOR_SALE,

    /** It is the family, not one of its variations: the buyer has to choose. */
    CHOOSE_A_VARIATION,

    /** No price, or one that can't be read. */
    NO_PRICE,

    /** More than the listing says there are. */
    NOT_ENOUGH_STOCK,
    BAD_QUANTITY,

    /** An order goes to one seller. */
    ANOTHER_SELLER,
}

@Immutable
data class CheckoutLine(
    val product: ClassifiedsEvent,
    val quantity: Long,
    val unitPrice: MarketMoney?,
    val total: MarketMoney?,
    /** The listing's own count, a claim; null when it keeps none. */
    val stock: Long?,
    /** It is charged again every period. The order pays the first one only. */
    val recurrence: PriceRecurrence?,
    val problems: Set<LineProblem>,
)

/** What the order costs before the seller answers. */
@Immutable
data class CheckoutQuote(
    val seller: HexKey,
    val lines: List<CheckoutLine>,
    val shipping: ShippingQuote,
    /** The way the buyer picked, when it is one they can have. */
    val shippingChoice: ShippingChoice?,
    /** Products and shipping, one total per currency. */
    val totals: List<MarketMoney>,
    /** The rates used, by currency: show each with its source and time. */
    val rates: Map<String, ExchangeRate>,
    /** Currencies of [totals] with no rate here. */
    val withoutRate: Set<String>,
    /** The whole total in sats, each currency rounded up. Null while a rate or a price is missing. */
    val totalInSats: Long?,
) {
    /** The seller published a way to send it that hasn't loaded, and none that has: what it costs is not in [totalInSats]. */
    val isShippingNotLoaded: Boolean get() = shipping.need == DeliveryNeed.SHIPPED && shipping.choices.isEmpty() && shipping.isIncomplete

    /** [totalInSats] is not the whole price: the shipping isn't in it, whatever the reason. */
    val isBeforeShipping: Boolean
        get() =
            when (shipping.need) {
                DeliveryNeed.NONE -> false
                DeliveryNeed.UNSTATED -> true
                DeliveryNeed.SHIPPED -> shippingChoice?.charge !is ShippingCharge.Known
            }

    /** The seller leaves the shipping cost out of what they published, and adds it in the payment request. */
    val isShippingSetBySeller: Boolean get() = isBeforeShipping && !isShippingNotLoaded

    /** Every total is bitcoin already: nothing was converted. */
    val isInBitcoin: Boolean get() = totals.all { it.isBitcoin }

    /**
     * What this costs, or how it is sent, is not what [before] said. Nothing priced or chosen yet is
     * nothing to compare with.
     */
    fun isAnotherOrderThan(before: CheckoutQuote): Boolean {
        if (before.shippingChoice != null && before.shippingChoice.address != shippingChoice?.address) return true
        return if (totalInSats != null && before.totalInSats != null) {
            totalInSats != before.totalInSats
        } else {
            before.totals.isNotEmpty() && totals != before.totals
        }
    }

    val hasLineProblems: Boolean get() = lines.any { it.problems.isNotEmpty() }

    companion object {
        /** The currencies a rate is needed for. */
        fun currenciesToConvert(
            lines: List<CartLine>,
            shipping: ShippingQuote,
        ): Set<String> {
            val prices = lines.mapNotNull { MarketMoney.of(it.product.price()) }
            val charges = shipping.choices.flatMap { (it.charge as? ShippingCharge.Known)?.amounts.orEmpty() }
            return (prices + charges).filterNot { it.isBitcoin || it.isZero }.mapTo(LinkedHashSet()) { it.currency }
        }

        fun of(
            seller: HexKey,
            cart: List<CartLine>,
            shipping: ShippingQuote,
            shippingChoice: ShippingChoice?,
            rates: Map<String, ExchangeRate>,
        ): CheckoutQuote {
            val lines = cart.map { line(it, seller) }
            val charges = (shippingChoice?.charge as? ShippingCharge.Known)?.amounts.orEmpty()
            val totals = (lines.mapNotNull { it.total } + charges).totals()
            val converted = totals.filterNot { it.isBitcoin || it.isZero }
            val sats = totals.map { if (it.isZero) 0L else it.toSats(rates[it.currency]) }
            return CheckoutQuote(
                seller = seller,
                lines = lines,
                shipping = shipping,
                shippingChoice = shippingChoice,
                totals = totals,
                rates = converted.mapNotNull { rates[it.currency] }.associateBy { it.currency },
                withoutRate = converted.map { it.currency }.filterTo(LinkedHashSet()) { it !in rates },
                totalInSats = if (lines.any { it.total == null } || sats.any { it == null }) null else sats.sumOf { it ?: 0L },
            )
        }

        private fun line(
            line: CartLine,
            seller: HexKey,
        ): CheckoutLine {
            val product = line.product
            val price = MarketMoney.of(product.price())
            val stock = product.stock()
            val problems =
                buildSet {
                    if (product.pubKey != seller) add(LineProblem.ANOTHER_SELLER)
                    if (product.productType()?.isVariable() == true) add(LineProblem.CHOOSE_A_VARIATION)
                    if (price == null) add(LineProblem.NO_PRICE)
                    if (line.quantity !in 1..MAX_QUANTITY) add(LineProblem.BAD_QUANTITY)
                    if (stock != null && stock > 0 && line.quantity > stock) add(LineProblem.NOT_ENOUGH_STOCK)
                    if (isEmpty() && !product.isForSale()) add(LineProblem.NOT_FOR_SALE)
                }
            return CheckoutLine(
                product = product,
                quantity = line.quantity,
                unitPrice = price,
                total = if (LineProblem.BAD_QUANTITY in problems) null else price?.times(line.quantity),
                stock = stock,
                recurrence = product.price()?.recurrence(),
                problems = problems,
            )
        }

        const val MAX_QUANTITY = 1_000_000L
    }
}
