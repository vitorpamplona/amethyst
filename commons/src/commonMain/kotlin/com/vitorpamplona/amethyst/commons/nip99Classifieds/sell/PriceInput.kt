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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.sell

import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.ClassifiedTemplates
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag

/** Why an amount a seller typed can't be published. */
enum class AmountProblem {
    MISSING,

    /** Letters, separators, exponents: anything but a plain decimal. */
    NOT_A_NUMBER,
    NEGATIVE,

    /** A sat doesn't divide. */
    FRACTION_OF_A_SAT,

    /** "1.000" is one to some sellers and a thousand to others. */
    MAYBE_THOUSANDS,
}

/**
 * Amounts as sellers type them, turned into the plain decimals Open Markets asks for: no sign, no
 * exponent, no thousands separator. The digits typed are the digits published ("18.00" stays
 * "18.00"), never a rounded copy.
 */
object PriceInput {
    /** One comma with one or two digits after it is a decimal comma ("12,50"); "1,000" is ambiguous. */
    private val DECIMAL_COMMA = Regex("^([0-9]+),([0-9]{1,2})$")
    private val WHOLE = Regex("^[0-9]{1,15}$")
    private val NEGATIVE = Regex("^-\\s*[0-9]+([.,][0-9]+)?$")

    /** [text] as a plain decimal, or null when it isn't one. */
    fun decimal(text: String): String? {
        val typed = text.trim()
        if (PriceTag(typed, null, null).hasValidAmount()) return typed
        return DECIMAL_COMMA.matchEntire(typed)?.let { "${it.groupValues[1]}.${it.groupValues[2]}" }
    }

    /** What is wrong with [text] as a price in [currency]; null when it can be published. Zero is free. */
    fun problem(
        text: String,
        currency: String,
    ): AmountProblem? {
        val typed = text.trim()
        if (typed.isEmpty()) return AmountProblem.MISSING
        if (NEGATIVE.matches(typed)) return AmountProblem.NEGATIVE
        val amount = decimal(typed) ?: return AmountProblem.NOT_A_NUMBER
        val fraction = amount.substringAfter('.', "")
        if (fraction.length == 3 && !hasThousandths(currency) && amount.substringBefore('.').any { it != '0' }) return AmountProblem.MAYBE_THOUSANDS
        if (isSats(currency) && fraction.any { it != '0' }) return AmountProblem.FRACTION_OF_A_SAT
        return null
    }

    /** A count of items: whole, never negative. */
    fun count(text: String): Long? = text.trim().takeIf { WHOLE.matches(it) }?.toLongOrNull()

    /** Currencies where three decimals are an amount somebody means. */
    private fun hasThousandths(currency: String) = currency.trim().uppercase() in THREE_DECIMALS

    private val THREE_DECIMALS = setOf("BTC", "BHD", "IQD", "JOD", "KWD", "LYD", "OMR", "TND")

    fun isSats(currency: String): Boolean = currency.trim().uppercase().let { it == "SAT" || it == "SATS" }
}

/**
 * The currencies the forms offer first: sats, then the common ISO 4217 codes. A listing priced in
 * another one keeps it.
 */
object MarketCurrencies {
    val COMMON: List<String> =
        listOf(
            ClassifiedTemplates.SATS,
            "USD",
            "EUR",
            "GBP",
            "BRL",
            "CAD",
            "AUD",
            "CHF",
            "JPY",
            "MXN",
            "ARS",
            "CLP",
            "COP",
            "CZK",
            "DKK",
            "HKD",
            "HUF",
            "IDR",
            "INR",
            "ILS",
            "KES",
            "KRW",
            "MYR",
            "NGN",
            "NOK",
            "NZD",
            "PEN",
            "PHP",
            "PLN",
            "SEK",
            "SGD",
            "THB",
            "TRY",
            "TWD",
            "VND",
            "ZAR",
            "BTC",
        )

    /** The code as it is published: `sats` in any spelling as the one the app writes, others upper-case. */
    fun normalize(code: String?): String {
        val typed = code?.trim()?.uppercase().orEmpty()
        return if (typed.isEmpty() || typed == "SAT") ClassifiedTemplates.SATS else typed
    }

    /** ISO 4217, `SATS` or `BTC`: three or four letters. */
    fun isCode(code: String): Boolean = Regex("^[A-Z]{3,4}$").matches(code)
}

/**
 * A price tag as an editor shows it. Listings in the wild say "1000,00" or "Free", or carry two
 * prices: [text] keeps all of it on screen, and [needsFix] is that same text until the seller
 * writes a price every buyer's app can read. Never guessed: "1000,00" may be a thousand or a million.
 */
class PublishedPrice private constructor(
    val text: String,
    /** Blank when the tag doesn't say. */
    val currency: String,
    val frequency: String?,
    val needsFix: String?,
    /** The tag has to be written again even if the price it means is the same. */
    val isUnreadable: Boolean,
) {
    companion object {
        /** Fiat codes go in capitals; "sats" is no fiat. */
        private fun isWellWritten(currency: String) = PriceInput.isSats(currency) || currency == currency.uppercase()

        fun of(tags: TagArray): PublishedPrice {
            val written = tags.filter { it.size > 1 && it[0] == PriceTag.TAG_NAME }.map { PriceTag(it[1], it.getOrNull(2), it.getOrNull(3)?.ifBlank { null }) }
            val prices = written.distinct()
            val first = prices.firstOrNull() ?: return PublishedPrice("", ClassifiedTemplates.SATS, null, null, false)
            val text = if (prices.size == 1) first.amount else prices.joinToString(" / ") { listOfNotNull(it.amount, it.currency).joinToString(" ") }
            val isReadable = prices.size == 1 && first.hasValidAmount()
            val currency = first.currency?.ifBlank { null }
            return PublishedPrice(
                text = text,
                currency = currency?.let(MarketCurrencies::normalize).orEmpty(),
                frequency = first.frequency?.let { BillingFrequency.of(it)?.code ?: it },
                needsFix = text.takeUnless { isReadable || it.isEmpty() },
                isUnreadable = !isReadable || written.size > 1 || currency == null || !isWellWritten(currency),
            )
        }
    }
}

/** How often a recurring price is due. [code] is the NIP-99 noun; other apps also write [letter]. */
enum class BillingFrequency(
    val code: String,
    private val letter: String?,
) {
    HOUR("hour", "H"),
    DAY("day", "D"),
    WEEK("week", "W"),
    MONTH("month", null),
    YEAR("year", "Y"),
    ;

    companion object {
        fun of(text: String?): BillingFrequency? {
            val typed = text?.trim()?.ifEmpty { null } ?: return null
            return entries.firstOrNull { it.code.equals(typed, ignoreCase = true) || (it.letter != null && it.letter == typed) }
        }
    }
}
