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
package com.vitorpamplona.amethyst.commons.notices.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Bolt12ZapFailure
import com.vitorpamplona.amethyst.commons.notices.ActionFailed
import com.vitorpamplona.amethyst.commons.notices.Bolt12OfferNotice
import com.vitorpamplona.amethyst.commons.notices.CashuMeltNotice
import com.vitorpamplona.amethyst.commons.notices.CashuRedeemNotice
import com.vitorpamplona.amethyst.commons.notices.ClinkDebitFailed
import com.vitorpamplona.amethyst.commons.notices.ConcordNotice
import com.vitorpamplona.amethyst.commons.notices.EmojiListNotice
import com.vitorpamplona.amethyst.commons.notices.InvoiceNotice
import com.vitorpamplona.amethyst.commons.notices.MarmotNotice
import com.vitorpamplona.amethyst.commons.notices.MuteSetSubscriptionNotice
import com.vitorpamplona.amethyst.commons.notices.NoWalletFound
import com.vitorpamplona.amethyst.commons.notices.NoteActionNotice
import com.vitorpamplona.amethyst.commons.notices.NutzapNotice
import com.vitorpamplona.amethyst.commons.notices.PostNotSent
import com.vitorpamplona.amethyst.commons.notices.PowPublishFailed
import com.vitorpamplona.amethyst.commons.notices.RelayGroupCreateNotice
import com.vitorpamplona.amethyst.commons.notices.RelayGroupNotice
import com.vitorpamplona.amethyst.commons.notices.SignerNotice
import com.vitorpamplona.amethyst.commons.notices.UploadNotice
import com.vitorpamplona.amethyst.commons.notices.UserNotice
import com.vitorpamplona.amethyst.commons.notices.V4VNotice
import com.vitorpamplona.amethyst.commons.notices.ZapNotice
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.bottom_bar_category_you
import com.vitorpamplona.amethyst.commons.resources.cashu_sats
import com.vitorpamplona.amethyst.commons.resources.notice_cause_receiver_setup
import com.vitorpamplona.amethyst.commons.resources.notice_cause_your_connection
import com.vitorpamplona.amethyst.commons.resources.notice_gauge_fee
import com.vitorpamplona.amethyst.commons.resources.notice_gauge_fee_limit
import com.vitorpamplona.amethyst.commons.resources.notice_gauge_have
import com.vitorpamplona.amethyst.commons.resources.notice_gauge_need
import com.vitorpamplona.amethyst.commons.resources.notice_hop_ln_server
import com.vitorpamplona.amethyst.commons.resources.wallet
import com.vitorpamplona.amethyst.commons.ui.components.visual.HopChain
import com.vitorpamplona.amethyst.commons.ui.components.visual.PaymentOutcome
import com.vitorpamplona.amethyst.commons.ui.components.visual.PaymentOutcomePill
import com.vitorpamplona.amethyst.commons.ui.components.visual.TonedPill
import com.vitorpamplona.amethyst.commons.ui.components.visual.TrackStep
import com.vitorpamplona.amethyst.commons.ui.components.visual.VisualTone
import com.vitorpamplona.amethyst.commons.ui.components.visual.color
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import org.jetbrains.compose.resources.StringResource

/**
 * The glyph for what a notice is about, so a dialog reads at a glance as a signer, a payment, an
 * upload or a relay problem; its severity still colours it. Same glyph, same meaning as everywhere
 * else (`GLYPHS.md`).
 */
fun UserNotice.glyph(): MaterialSymbol =
    when (this) {
        SignerNotice.ReadOnly, NoteActionNotice.ReadOnlyCannotBoost -> MaterialSymbols.VisibilityOff
        is SignerNotice, is PostNotSent -> MaterialSymbols.Key
        is ActionFailed -> MaterialSymbols.Error
        is EmojiListNotice, is MuteSetSubscriptionNotice -> MaterialSymbols.CloudSync
        NoteActionNotice.CannotQuoteDraft -> MaterialSymbols.Drafts
        is NoteActionNotice -> MaterialSymbols.PrivacyTip
        is UploadNotice.UploadedToAnotherServer -> MaterialSymbols.CloudUpload
        is UploadNotice -> MaterialSymbols.Videocam
        is PowPublishFailed -> MaterialSymbols.Manufacturing
        is ConcordNotice.Kicked -> MaterialSymbols.GroupRemove
        is ConcordNotice, is MarmotNotice -> MaterialSymbols.Groups
        is RelayGroupNotice, is RelayGroupCreateNotice -> MaterialSymbols.Dns
        NoWalletFound, is CashuRedeemNotice, is CashuMeltNotice, is NutzapNotice -> MaterialSymbols.AccountBalanceWallet
        is Bolt12OfferNotice, is ZapNotice, is InvoiceNotice, is ClinkDebitFailed, is V4VNotice -> MaterialSymbols.Bolt
    }

/** Where a payment path broke: the user's side, or the receiver's. */
enum class NoticeCause(
    val symbol: MaterialSymbol,
    val label: StringResource,
) {
    YOUR_CONNECTION(MaterialSymbols.WifiOff, Res.string.notice_cause_your_connection),
    RECEIVER_SETUP(MaterialSymbols.Construction, Res.string.notice_cause_receiver_setup),
}

/** A picture that goes with a notice's words. */
@Immutable
sealed interface NoticeVisual {
    /** you → lightning server → wallet, broken after hop [brokenAfter], and whose side it is. */
    class LightningPath(
        val brokenAfter: Int,
        val cause: NoticeCause,
    ) : NoticeVisual

    /** Whether the money moved. */
    class Outcome(
        val outcome: PaymentOutcome,
    ) : NoticeVisual

    /** Two amounts side by side (have vs need, fee vs limit); [first] in the red when it is the wrong side of [second]. */
    class Gauge(
        val firstLabel: StringResource,
        val first: Long,
        val secondLabel: StringResource,
        val second: Long,
        val firstShouldBeAtLeastSecond: Boolean,
    ) : NoticeVisual
}

/** The lightning-address path picture for an invoice failure; null when the path itself was fine. */
fun InvoiceNotice.pathVisual(): NoticeVisual? =
    when (this) {
        is InvoiceNotice.CannotResolve -> NoticeVisual.LightningPath(0, NoticeCause.YOUR_CONNECTION)

        is InvoiceNotice.CannotAssembleLnurl, is InvoiceNotice.ServiceUnavailable, is InvoiceNotice.CannotFetch -> NoticeVisual.LightningPath(0, NoticeCause.RECEIVER_SETUP)

        is InvoiceNotice.AddressJsonInvalid, is InvoiceNotice.CallbackNotFound, is InvoiceNotice.InvoiceJsonInvalid,
        is InvoiceNotice.InvoiceMissing, is InvoiceNotice.WalletRefused, is InvoiceNotice.ReceiverFailed,
        -> NoticeVisual.LightningPath(1, NoticeCause.RECEIVER_SETUP)

        else -> null
    }

/** Whether a melt's money moved, and the amounts that explain why it did not. */
fun CashuMeltNotice.visuals(): List<NoticeVisual> =
    listOfNotNull(
        NoticeVisual.Outcome(
            when (this) {
                is CashuMeltNotice.PaidUnrecorded -> PaymentOutcome.PAID_UNRECORDED
                is CashuMeltNotice.Unconfirmed -> PaymentOutcome.PENDING
                else -> PaymentOutcome.FAILED
            },
        ),
        when (this) {
            is CashuMeltNotice.CannotFund -> {
                heldSats?.let { NoticeVisual.Gauge(Res.string.notice_gauge_have, it, Res.string.notice_gauge_need, neededSats, true) }
            }

            is CashuMeltNotice.FeeTooHigh -> {
                NoticeVisual.Gauge(Res.string.notice_gauge_fee, feeSats, Res.string.notice_gauge_fee_limit, maxFeeSats, false)
            }

            else -> {
                null
            }
        },
    )

/** The pictures for [notice], if it has any. */
fun UserNotice.visuals(): List<NoticeVisual> =
    when (this) {
        is InvoiceNotice -> listOfNotNull(pathVisual())
        is CashuMeltNotice -> visuals()
        is ZapNotice.CashuMeltFailed -> failure.visuals()
        is NutzapNotice.SendAborted -> listOf(NoticeVisual.Outcome(if (sent) PaymentOutcome.PAID_UNRECORDED else PaymentOutcome.FAILED))
        is ZapNotice.Bolt12ReceiptFailed -> if (failure == Bolt12ZapFailure.PaidNoReceipt) listOf(NoticeVisual.Outcome(PaymentOutcome.PAID_UNRECORDED)) else emptyList()
        is ZapNotice.PayInvoiceFailed, is ZapNotice.Bolt12PaymentFailed, is Bolt12OfferNotice.PaymentFailed, is V4VNotice.PaymentFailed -> listOf(NoticeVisual.Outcome(PaymentOutcome.FAILED))
        is ZapNotice.Bolt12PaymentTimedOut -> listOf(NoticeVisual.Outcome(PaymentOutcome.PENDING))
        else -> emptyList()
    }

@Composable
fun NoticeVisuals(visuals: List<NoticeVisual>) {
    if (visuals.isEmpty()) return
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        visuals.forEach { visual ->
            when (visual) {
                is NoticeVisual.LightningPath -> LightningPath(visual)
                is NoticeVisual.Outcome -> PaymentOutcomePill(visual.outcome)
                is NoticeVisual.Gauge -> AmountGauge(visual)
            }
        }
    }
}

@Composable
private fun LightningPath(visual: NoticeVisual.LightningPath) {
    HopChain(
        hops =
            listOf(
                TrackStep(MaterialSymbols.PhoneAndroid, stringRes(Res.string.bottom_bar_category_you)),
                TrackStep(MaterialSymbols.Dns, stringRes(Res.string.notice_hop_ln_server)),
                TrackStep(MaterialSymbols.AccountBalanceWallet, stringRes(Res.string.wallet)),
            ),
        brokenAfter = visual.brokenAfter,
    )
    TonedPill(symbol = visual.cause.symbol, label = stringRes(visual.cause.label), tone = VisualTone.WARN)
}

@Composable
private fun AmountGauge(gauge: NoticeVisual.Gauge) {
    val max = maxOf(gauge.first, gauge.second, 1L).toFloat()
    val firstWrong = if (gauge.firstShouldBeAtLeastSecond) gauge.first < gauge.second else gauge.first > gauge.second
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GaugeRow(stringRes(gauge.firstLabel), gauge.first, gauge.first / max, if (firstWrong) VisualTone.BAD else VisualTone.GOOD)
        GaugeRow(stringRes(gauge.secondLabel), gauge.second, gauge.second / max, VisualTone.NEUTRAL)
    }
}

@Composable
private fun GaugeRow(
    label: String,
    sats: Long,
    fraction: Float,
    tone: VisualTone,
) {
    val color = tone.color()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(84.dp), maxLines = 1)
        Box(
            Modifier
                .weight(1f)
                .height(8.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction.coerceIn(0.02f, 1f))
                    .clip(RoundedCornerShape(50))
                    .background(color),
            )
        }
        val count = sats.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        Text(pluralStringRes(Res.plurals.cashu_sats, count, sats.toString()), style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}
