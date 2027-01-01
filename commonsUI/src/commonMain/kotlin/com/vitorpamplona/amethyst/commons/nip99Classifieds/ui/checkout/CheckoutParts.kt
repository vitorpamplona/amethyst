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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nip15Marketplace.formatMarketPrice
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.MarketMoney
import com.vitorpamplona.amethyst.commons.notices.UserNotice
import com.vitorpamplona.amethyst.commons.notices.ui.renderText
import com.vitorpamplona.amethyst.commons.notices.ui.text
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.clink_confirm_amount_sats
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.quartz.utils.toPlainStringValue

/** "42,000 sats", exact. */
@Composable
fun satsText(sats: Long): String = pluralStringRes(Res.plurals.clink_confirm_amount_sats, sats.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), formatGrouped(sats))

/** Every digit of it: a total is never rounded for show. */
@Composable
fun MarketMoney.exactText(): String =
    if (currency == MarketMoney.SATS) {
        toSats()?.let { satsText(it) } ?: toString()
    } else {
        remember(this) { formatMarketPrice(amount.toPlainStringValue(), currency) }
    }

/** An icon and a sentence on a tinted card. A warning says so with its icon, not only its color. */
@Composable
fun MarketNoteCard(
    text: String,
    modifier: Modifier = Modifier,
    icon: MaterialSymbol = MaterialSymbols.Info,
    isWarning: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(if (isWarning) colors.errorContainer else colors.surfaceContainer)
                .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tint = if (isWarning) colors.onErrorContainer else colors.onSurfaceVariant
        Icon(if (isWarning) MaterialSymbols.Warning else icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = tint)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = tint)
    }
}

/** What a [UserNotice] says, on a warning card. A screen reader hears it when it comes up. */
@Composable
fun MarketNoticeCard(
    notice: UserNotice,
    modifier: Modifier = Modifier,
) = MarketNoteCard(notice.text().message.renderText(), modifier.semantics { liveRegion = LiveRegionMode.Polite }, isWarning = true)

/** "Label ........ amount". */
@Composable
fun MarketTotalRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    isMain: Boolean = false,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val style = if (isMain) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium
        val weight = if (isMain) FontWeight.Bold else FontWeight.Normal
        Text(label, Modifier.weight(1f), style = style, fontWeight = weight)
        Text(value, style = style, fontWeight = weight, textAlign = TextAlign.End)
    }
}

/** A spinner beside what is being waited for. */
@Composable
fun MarketBusyRow(
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
