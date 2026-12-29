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
package com.vitorpamplona.amethyst.commons.ui.note.types

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.catallax_action_edit
import com.vitorpamplona.amethyst.commons.resources.catallax_arbiter_fee
import com.vitorpamplona.amethyst.commons.resources.catallax_arbiter_policy
import com.vitorpamplona.amethyst.commons.resources.catallax_arbiter_range
import com.vitorpamplona.amethyst.commons.resources.catallax_arbiter_range_max
import com.vitorpamplona.amethyst.commons.resources.catallax_arbiter_range_min
import com.vitorpamplona.amethyst.commons.resources.catallax_campaign_closed
import com.vitorpamplona.amethyst.commons.resources.catallax_conclusion_label
import com.vitorpamplona.amethyst.commons.resources.catallax_conclusion_patron
import com.vitorpamplona.amethyst.commons.resources.catallax_conclusion_worker
import com.vitorpamplona.amethyst.commons.resources.catallax_resolution_abandoned
import com.vitorpamplona.amethyst.commons.resources.catallax_resolution_cancelled
import com.vitorpamplona.amethyst.commons.resources.catallax_resolution_rejected
import com.vitorpamplona.amethyst.commons.resources.catallax_resolution_successful
import com.vitorpamplona.amethyst.commons.resources.catallax_task_arbiter
import com.vitorpamplona.amethyst.commons.resources.kind_card_sats
import com.vitorpamplona.amethyst.commons.ui.components.ClickableUrl
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.elements.DisplayUncitedHashtags
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.BitcoinOrange
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.util.showAmount
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.catallax.arbiter.CatallaxArbiterEvent
import com.vitorpamplona.quartz.catallax.conclusion.CatallaxTaskConclusionEvent
import com.vitorpamplona.quartz.catallax.conclusion.tags.CatallaxResolution
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.utils.BigDecimal
import org.jetbrains.compose.resources.StringResource
import kotlin.math.roundToLong

/**
 * A Catallax arbiter announcement (kind 33400): who judges tasks, what they charge and the policy
 * they judge by. Tasks name it with an `a`, so it is usually met as a quote or a link.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RenderCatallaxArbiter(
    baseNote: Note,
    makeItShort: Boolean,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? CatallaxArbiterEvent ?: return

    val name = remember(event) { event.name() ?: event.dTag() }
    val about = remember(event) { event.about() }
    val policy = remember(event) { event.policyText() }
    val flatFee = remember(event) { event.flatFeeInSats() }
    val feeFraction = remember(event) { event.feeFraction() }

    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CatallaxChip(stringRes(Res.string.catallax_task_arbiter), MaterialSymbols.Gavel)
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = name,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        about?.let {
            Spacer(Modifier.height(4.dp))
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (makeItShort) 4 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val fee =
            when {
                flatFee != null -> stringRes(Res.string.kind_card_sats, showAmount(BigDecimal(flatFee)))
                feeFraction != null -> formatPercent(feeFraction)
                else -> null
            }
        fee?.let {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(symbol = MaterialSymbols.Bolt, contentDescription = null, tint = BitcoinOrange, modifier = Modifier.size(18.dp))
                Text(
                    text = stringRes(Res.string.catallax_arbiter_fee, it),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (policy != null && !makeItShort) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringRes(Res.string.catallax_arbiter_policy),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.grayText,
            )
            Text(text = policy, style = MaterialTheme.typography.bodyMedium)
        }

        val min = remember(event) { event.minAmountInSats()?.takeIf { it > 0 } }
        val max = remember(event) { event.maxAmountInSats() }
        val range =
            when {
                min != null && max != null -> stringRes(Res.string.catallax_arbiter_range, showAmount(BigDecimal(min)), showAmount(BigDecimal(max)))
                min != null -> stringRes(Res.string.catallax_arbiter_range_min, showAmount(BigDecimal(min)))
                max != null -> stringRes(Res.string.catallax_arbiter_range_max, showAmount(BigDecimal(max)))
                else -> null
            }
        range?.let {
            Spacer(Modifier.height(4.dp))
            Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
        }

        if (!makeItShort) {
            val links = remember(event) { listOfNotNull(event.policyUrl(), event.url()).distinct() }
            links.forEach { link ->
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(symbol = MaterialSymbols.Link, contentDescription = null, tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(16.dp))
                    ClickableUrl(url = link, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        if (!makeItShort && event.topics().isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            DisplayUncitedHashtags(event = event, accountViewModel = accountViewModel, nav = nav)
        }

        if (!makeItShort && accountViewModel.isLoggedUser(event.pubKey)) {
            Spacer(Modifier.height(10.dp))
            CatallaxActionButton(Res.string.catallax_action_edit, MaterialSymbols.Edit) { guarded(accountViewModel) { nav.nav(Route.EditCatallaxArbiter(event.address())) } }
        }
    }
}

/**
 * A Catallax task conclusion (kind 3402): how the arbiter ruled, who did the work and what was paid,
 * above the task it concludes and, for a curation campaign, the contribution it pays for.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RenderCatallaxConclusion(
    baseNote: Note,
    makeItShort: Boolean,
    quotesLeft: Int,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? CatallaxTaskConclusionEvent ?: return

    val resolution = remember(event) { event.resolution() }
    val details = remember(event) { event.resolutionDetails() }
    val paid = remember(event) { event.paidInSats()?.takeIf { it > 0 } }
    // The worker is worth naming only when it is someone other than the arbiter who signed it.
    val worker = remember(event) { event.worker()?.pubKey?.takeIf { it != event.pubKey } }
    val patron = remember(event) { event.patron()?.pubKey?.takeIf { it != event.pubKey } }
    val campaignFinal = remember(event) { event.isCampaignFinal() }
    val task = remember(event) { event.task() }
    val contribution = remember(event) { event.contribution() }

    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CatallaxChip(stringRes(Res.string.catallax_conclusion_label), MaterialSymbols.Gavel)
            resolution?.let { CatallaxChip(stringRes(it.label()), it.icon()) }
            if (campaignFinal) CatallaxChip(stringRes(Res.string.catallax_campaign_closed), MaterialSymbols.Lock)
        }

        details?.let {
            Spacer(Modifier.height(8.dp))
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (makeItShort) 4 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )
        }

        paid?.let {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(symbol = MaterialSymbols.Bolt, contentDescription = null, tint = BitcoinOrange, modifier = Modifier.size(18.dp))
                Text(
                    text = stringRes(Res.string.kind_card_sats, showAmount(BigDecimal(it))),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        worker?.let {
            Spacer(Modifier.height(8.dp))
            CatallaxPersonRow(stringRes(Res.string.catallax_conclusion_worker), MaterialSymbols.Person, it, accountViewModel, nav)
        }

        patron?.let {
            Spacer(Modifier.height(4.dp))
            CatallaxPersonRow(stringRes(Res.string.catallax_conclusion_patron), MaterialSymbols.AccountBalanceWallet, it, accountViewModel, nav)
        }

        if (quotesLeft > 0) {
            task?.let { CatallaxQuote(Address(it.kind, it.pubKeyHex, it.dTag), quotesLeft, backgroundColor, accountViewModel, nav) }
            if (!makeItShort) {
                contribution?.let { CatallaxQuote(it.address, quotesLeft, backgroundColor, accountViewModel, nav) }
            }
        }
    }
}

/** A fee fraction as a percentage: `0.05` reads `5%`, `0.025` reads `2.5%`. */
internal fun formatPercent(fraction: Double): String {
    val tenths = (fraction * 1000).roundToLong()
    return if (tenths % 10 == 0L) "${tenths / 10}%" else "${tenths / 10}.${tenths % 10}%"
}

internal fun CatallaxResolution.label(): StringResource =
    when (this) {
        CatallaxResolution.SUCCESSFUL -> Res.string.catallax_resolution_successful
        CatallaxResolution.REJECTED -> Res.string.catallax_resolution_rejected
        CatallaxResolution.CANCELLED -> Res.string.catallax_resolution_cancelled
        CatallaxResolution.ABANDONED -> Res.string.catallax_resolution_abandoned
    }

internal fun CatallaxResolution.icon(): MaterialSymbol =
    when (this) {
        CatallaxResolution.SUCCESSFUL -> MaterialSymbols.CheckCircle
        CatallaxResolution.REJECTED -> MaterialSymbols.Block
        CatallaxResolution.CANCELLED -> MaterialSymbols.Cancel
        CatallaxResolution.ABANDONED -> MaterialSymbols.DirectionsRun
    }
