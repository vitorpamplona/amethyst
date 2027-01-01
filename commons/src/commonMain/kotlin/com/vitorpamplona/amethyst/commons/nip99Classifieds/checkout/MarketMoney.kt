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
import com.vitorpamplona.amethyst.commons.nip15Marketplace.formatMarketPrice
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.compareToValue
import com.vitorpamplona.quartz.utils.parseBigDecimalOrNull
import com.vitorpamplona.quartz.utils.toDoubleValue
import com.vitorpamplona.quartz.utils.toPlainStringValue

/**
 * An exact, non-negative amount of one currency. [currency] is one spelling per money: "SATS" for
 * sat, sats and satoshis, "MSAT", "BTC", and the upper-case code of anything else.
 */
@Immutable
class MarketMoney private constructor(
    val amount: BigDecimal,
    val currency: String,
) {
    val isZero: Boolean get() = amount.signum() == 0

    /** Bitcoin in any unit: it is worth sats without an exchange rate. */
    val isBitcoin: Boolean get() = currency == SATS || currency == BTC || currency == MSAT

    operator fun plus(other: MarketMoney): MarketMoney {
        require(currency == other.currency) { "Cannot add $currency and ${other.currency}" }
        return MarketMoney(amount.add(other.amount), currency)
    }

    operator fun times(quantity: Long): MarketMoney = MarketMoney(amount.multiply(BigDecimal(quantity)), currency)

    operator fun times(factor: BigDecimal): MarketMoney = MarketMoney(amount.multiply(factor), currency)

    /** What it is worth in sats, rounded up. Null when it needs a [rate] of its own currency, or is more bitcoin than there will be. */
    fun toSats(rate: ExchangeRate? = null): Long? =
        when (currency) {
            SATS -> ceilDivide(amount, ONE)
            MSAT -> ceilDivide(amount, THOUSAND)
            BTC -> ceilDivide(amount.multiply(SATS_PER_BTC), ONE)
            else -> if (rate == null || rate.currency != currency) null else ceilDivide(amount.multiply(SATS_PER_BTC), rate.pricePerBtc)
        }

    /** As a buyer reads it: "12.50 USD", "2100 sats". */
    override fun toString(): String = formatMarketPrice(amount.toDoubleValue(), currency)

    fun toExactString(): String = "${amount.toPlainStringValue()} $currency"

    override fun equals(other: Any?): Boolean = this === other || (other is MarketMoney && currency == other.currency && amount.compareToValue(other.amount) == 0)

    // Through the double: 1.0 and 1.00 are equal and must hash alike.
    override fun hashCode(): Int = 31 * currency.hashCode() + amount.toDoubleValue().hashCode()

    companion object {
        const val SATS = "SATS"
        const val MSAT = "MSAT"
        const val BTC = "BTC"

        private val ONE = BigDecimal(1)
        private val THOUSAND = BigDecimal(1000)
        private val SATS_PER_BTC = BigDecimal(100_000_000)
        private const val MAX_SATS = 21_000_000L * 100_000_000L

        /** Longer than any price: more digits only cost time to add up. */
        private const val MAX_DIGITS = 40

        /** Null for an amount that is not a plain decimal, or no currency. */
        fun of(
            amount: String?,
            currency: String?,
        ): MarketMoney? {
            val digits = amount?.trim()?.takeIf { it.length <= MAX_DIGITS } ?: return null
            val code = normalizeCurrency(currency) ?: return null
            val value = parseBigDecimalOrNull(digits)?.takeIf { it.signum() >= 0 } ?: return null
            return MarketMoney(value, code)
        }

        fun of(price: PriceTag?): MarketMoney? = of(price?.amount, price?.currency)

        fun sats(amount: Long) = MarketMoney(BigDecimal(amount), SATS)

        /** [minor] units of [currency] the way Conduit counts them: cents of a fiat currency, whole sats of SATS. */
        fun ofMinor(
            minor: Long,
            currency: String,
        ): MarketMoney? {
            val code = normalizeCurrency(currency) ?: return null
            return MarketMoney(if (code == SATS) BigDecimal(minor) else BigDecimal(minor).multiply(BigDecimal("0.01")), code)
        }

        fun normalizeCurrency(currency: String?): String? {
            val code = currency?.trim()?.uppercase()?.ifEmpty { null } ?: return null
            return when (code) {
                "SAT", "SATS", "SATOSHI", "SATOSHIS" -> SATS
                "MSAT", "MSATS" -> MSAT
                "BTC", "XBT" -> BTC
                else -> code
            }
        }

        /**
         * The smallest whole number that times [denominator] reaches [numerator]. The double only
         * guesses; exact products settle it, so a fraction of a sat is always the buyer's to pay and
         * an exact amount never gains one.
         */
        private fun ceilDivide(
            numerator: BigDecimal,
            denominator: BigDecimal,
        ): Long? {
            if (denominator.signum() <= 0) return null
            val guess = numerator.toDoubleValue() / denominator.toDoubleValue()
            if (guess.isNaN() || guess > MAX_SATS) return null

            fun reaches(value: Long) = BigDecimal(value).multiply(denominator).compareToValue(numerator) >= 0
            var result = guess.toLong()
            while (result > 0 && reaches(result - 1)) result--
            while (!reaches(result)) result++
            return result.takeIf { it <= MAX_SATS }
        }
    }
}

/** Sums by currency, in the order each currency first appears. */
fun Iterable<MarketMoney>.totals(): List<MarketMoney> {
    val sums = LinkedHashMap<String, MarketMoney>()
    forEach { money -> sums[money.currency] = sums[money.currency]?.plus(money) ?: money }
    return sums.values.toList()
}
