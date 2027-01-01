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
package com.vitorpamplona.amethyst.commons.nip15Marketplace

import com.vitorpamplona.amethyst.commons.util.formatDecimal
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.round

/**
 * A NIP-15 price as written: whole amounts without decimals ("2100"), others to the cent
 * ("12.50"). Not the compact zap format (`showAmount` reads 12.50 as "13" and 210000 as "210k"),
 * because a buyer reads a price exactly. Below one unit, cents would round a real price to
 * nothing (0.0021 BTC to "0.00"), so those keep four significant digits, up to a satoshi's eight
 * decimals: "0.0021", "0.5".
 */
fun formatMarketAmount(amount: Double): String {
    if (!amount.isFinite()) return ""
    val sign = if (amount < 0) "-" else ""
    val value = abs(amount)
    if (value == floor(value) && value < 1e15) return sign + value.toLong().toString()
    if (value < 1) return sign + formatSubUnit(value)
    val cents = round(value * 100).toLong()
    val fraction = (cents % 100).toString().padStart(2, '0')
    return "$sign${cents / 100}.$fraction"
}

/** Up to a satoshi's eight decimals, trailing zeros dropped: "1.2345", "0.00021", "2". */
private fun formatBitcoinAmount(amount: Double): String {
    if (!amount.isFinite()) return ""
    val sign = if (amount < 0) "-" else ""
    val sats = round(abs(amount) * 1e8).toLong()
    val whole = sats / 100_000_000
    val fraction = (sats % 100_000_000).toString().padStart(8, '0').trimEnd('0')
    return if (fraction.isEmpty()) "$sign$whole" else "$sign$whole.$fraction"
}

/** [value] in (0, 1): four significant digits, at most eight decimals, trailing zeros dropped. */
private fun formatSubUnit(value: Double): String {
    val decimals = (3 - floor(log10(value)).toInt()).coerceIn(2, 8)
    var scale = 1L
    repeat(decimals) { scale *= 10 }
    val scaled = round(value * scale).toLong()
    if (scaled >= scale) return "1"
    val fraction = scaled.toString().padStart(decimals, '0').trimEnd('0')
    return if (fraction.isEmpty()) "0" else "0.$fraction"
}

private val SATS_NAMES = setOf("sat", "sats", "satoshi", "satoshis")

/** The currency as a buyer reads it: `sat`/`sats` (any case) as "sats", codes upper-cased. */
fun marketCurrencyLabel(currency: String?): String? {
    val code = currency?.trim()?.ifEmpty { null } ?: return null
    return if (code.lowercase() in SATS_NAMES) "sats" else code.uppercase()
}

private val PLAIN_AMOUNT = Regex("""^(\d*)(?:\.(\d*))?$""")

/**
 * [plain], a decimal written with a dot ("149999.5"), the way the reader's locale writes numbers:
 * "149,999.50" in English, "149.999,50" in German. Every digit is kept, because it works on the
 * text and never on a Double, but zeros that say nothing are dropped ("10.00" is "10"). With
 * [asMoney] a lone decimal gets its second digit ("12.5" is "12.50"). Null when [plain] is not
 * such a decimal.
 */
private fun localizeAmount(
    plain: String,
    asMoney: Boolean,
): String? {
    val match = PLAIN_AMOUNT.matchEntire(plain.trim()) ?: return null
    val (whole, decimals) = match.destructured
    if (whole.isEmpty() && decimals.isEmpty()) return null
    val fraction = decimals.trimEnd('0').let { if (asMoney && it.length == 1) it + "0" else it }
    val digits = whole.trimStart('0').ifEmpty { "0" }
    // Past a Long nothing groups it, and nothing is sold for it.
    val grouped = digits.toLongOrNull()?.let { formatGrouped(it) } ?: digits
    if (fraction.isEmpty()) return grouped
    // The locale's own mark and digits, read off a number it formats.
    val mark = formatDecimal(0.5, 1, 1).drop(1).dropLast(1).ifEmpty { "." }
    return grouped + mark + fraction.map { formatGrouped(it.digitToInt().toLong()) }.joinToString("")
}

/** A currency people write with two decimals: everything but Bitcoin's units. */
private fun isMoney(label: String?) = label != "BTC" && label != "sats"

/**
 * A price exactly as its seller wrote it, with the locale's digit grouping: "149,999 USD",
 * "0.00000001 BTC", "2,100 sats". An amount that is not a plain number is shown as written: with
 * its currency when it holds a digit ("1000,00 EUR"), alone when it is words ("Ask me", "Free").
 */
fun formatMarketPrice(
    amount: String,
    currency: String?,
): String {
    val label = marketCurrencyLabel(currency)
    val written = amount.trim()
    val number = localizeAmount(written, isMoney(label))
    return when {
        label == null -> number ?: written
        number != null -> "$number $label"
        written.none { it.isDigit() } || written.contains(label, ignoreCase = true) -> written
        else -> "$written $label"
    }
}

/** What a price is for, when it is not the whole thing: 20 USD an hour. */
enum class PriceFrequency {
    HOUR,
    DAY,
    WEEK,
    MONTH,
    YEAR,
}

/** NIP-99's frequency as a listing page says it. */
sealed interface PricePeriod {
    /** One this app has words for. */
    data class Known(
        val frequency: PriceFrequency,
    ) : PricePeriod

    /** The seller's own words: "request", "slice". */
    data class Written(
        val text: String,
    ) : PricePeriod
}

private val FREQUENCIES =
    mapOf(
        "hour" to PriceFrequency.HOUR,
        "hourly" to PriceFrequency.HOUR,
        "day" to PriceFrequency.DAY,
        "daily" to PriceFrequency.DAY,
        "week" to PriceFrequency.WEEK,
        "weekly" to PriceFrequency.WEEK,
        "month" to PriceFrequency.MONTH,
        "monthly" to PriceFrequency.MONTH,
        "year" to PriceFrequency.YEAR,
        "yearly" to PriceFrequency.YEAR,
        "annual" to PriceFrequency.YEAR,
        "annually" to PriceFrequency.YEAR,
    )

/** How sellers in the wild say a price is paid once, which is what a price without a period means. */
private val PAID_ONCE = setOf("fixed", "once", "one time", "one-time", "one_time", "onetime", "none")

/**
 * What a price's frequency says, or null when it says nothing: absent, paid once, or a bare
 * number some clients write there.
 */
fun pricePeriod(frequency: String?): PricePeriod? {
    val text = frequency?.trim()?.removePrefix("/")?.trim() ?: return null
    if (text.none { it.isLetter() }) return null
    val word = text.lowercase().removePrefix("per ").trim()
    if (word in PAID_ONCE) return null
    return FREQUENCIES[word]?.let { PricePeriod.Known(it) } ?: PricePeriod.Written(text)
}

/** "2,100 sats", "12.50 USD", or the bare amount when the currency is unknown. */
fun formatMarketPrice(
    amount: Double,
    currency: String?,
): String {
    val label = marketCurrencyLabel(currency)
    // Bitcoin is priced in fractions cents would erase: 1.2345 BTC is not "1.23".
    val number = if (label == "BTC") formatBitcoinAmount(amount) else formatMarketAmount(amount)
    val shown = localizeAmount(number, isMoney(label)) ?: number
    return if (label == null) shown else "$shown $label"
}
