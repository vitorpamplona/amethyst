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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.vitorpamplona.amethyst.commons.nip15Marketplace.PriceFrequency
import com.vitorpamplona.amethyst.commons.nip15Marketplace.PricePeriod
import com.vitorpamplona.amethyst.commons.nip15Marketplace.formatMarketPrice
import com.vitorpamplona.amethyst.commons.nip15Marketplace.pricePeriod
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_price_per_day
import com.vitorpamplona.amethyst.commons.resources.market_price_per_hour
import com.vitorpamplona.amethyst.commons.resources.market_price_per_month
import com.vitorpamplona.amethyst.commons.resources.market_price_per_week
import com.vitorpamplona.amethyst.commons.resources.market_price_per_year
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag

/**
 * A listing's price as every listing card, tile and page shows it: the exact amount, its currency
 * and what it is for ("12.50 USD", "149,999 sats", "30 EUR / month"). Never the zap format, which
 * rounds: a buyer reads a price exactly.
 */
@Composable
fun listingPriceText(price: PriceTag): String {
    val amount = remember(price) { formatMarketPrice(price.amount, price.currency) }
    return when (val period = remember(price) { pricePeriod(price.frequency) }) {
        null -> amount
        is PricePeriod.Written -> "$amount / ${period.text}"
        is PricePeriod.Known -> stringRes(period.frequency.label(), amount)
    }
}

private fun PriceFrequency.label() =
    when (this) {
        PriceFrequency.HOUR -> Res.string.market_price_per_hour
        PriceFrequency.DAY -> Res.string.market_price_per_day
        PriceFrequency.WEEK -> Res.string.market_price_per_week
        PriceFrequency.MONTH -> Res.string.market_price_per_month
        PriceFrequency.YEAR -> Res.string.market_price_per_year
    }

/** [listingPriceText] in the theme's primary color; it wraps before it hides what the price is for. */
@Composable
fun ListingPrice(
    price: PriceTag,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    maxLines: Int = 2,
) {
    Text(
        text = listingPriceText(price),
        style = style,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}
