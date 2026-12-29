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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cashu_sats
import com.vitorpamplona.amethyst.commons.resources.catallax_due_in_days
import com.vitorpamplona.amethyst.commons.resources.catallax_due_today
import com.vitorpamplona.amethyst.commons.resources.catallax_escrow_progress
import com.vitorpamplona.amethyst.commons.resources.catallax_overdue
import com.vitorpamplona.amethyst.commons.resources.catallax_task_status_concluded
import com.vitorpamplona.amethyst.commons.resources.catallax_task_status_funded
import com.vitorpamplona.amethyst.commons.resources.catallax_task_status_in_progress
import com.vitorpamplona.amethyst.commons.resources.catallax_task_status_open
import com.vitorpamplona.amethyst.commons.resources.catallax_task_status_proposed
import com.vitorpamplona.amethyst.commons.resources.catallax_task_status_submitted
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.bitcoinColor
import com.vitorpamplona.amethyst.commons.ui.theme.fundraiserProgressColor
import com.vitorpamplona.amethyst.commons.ui.theme.goodStatusText
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.ui.theme.warningStatusText
import com.vitorpamplona.amethyst.commons.util.showAmount
import com.vitorpamplona.amethyst.commons.util.showAmountWithZero
import com.vitorpamplona.quartz.catallax.conclusion.tags.CatallaxResolution
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.TimeUtils
import org.jetbrains.compose.resources.StringResource

/** The steps a task walks, in order. A campaign ([CatallaxTaskStatus.OPEN]) has no steps. */
internal val CatallaxLifecycle =
    listOf(
        CatallaxTaskStatus.PROPOSED,
        CatallaxTaskStatus.FUNDED,
        CatallaxTaskStatus.IN_PROGRESS,
        CatallaxTaskStatus.SUBMITTED,
        CatallaxTaskStatus.CONCLUDED,
    )

internal fun CatallaxTaskStatus.label(): StringResource =
    when (this) {
        CatallaxTaskStatus.PROPOSED -> Res.string.catallax_task_status_proposed
        CatallaxTaskStatus.FUNDED -> Res.string.catallax_task_status_funded
        CatallaxTaskStatus.IN_PROGRESS -> Res.string.catallax_task_status_in_progress
        CatallaxTaskStatus.SUBMITTED -> Res.string.catallax_task_status_submitted
        CatallaxTaskStatus.CONCLUDED -> Res.string.catallax_task_status_concluded
        CatallaxTaskStatus.OPEN -> Res.string.catallax_task_status_open
    }

internal fun CatallaxTaskStatus.icon(): MaterialSymbol =
    when (this) {
        CatallaxTaskStatus.PROPOSED -> MaterialSymbols.Flag
        CatallaxTaskStatus.FUNDED -> MaterialSymbols.Lock
        CatallaxTaskStatus.IN_PROGRESS -> MaterialSymbols.Work
        CatallaxTaskStatus.SUBMITTED -> MaterialSymbols.Done
        CatallaxTaskStatus.CONCLUDED -> MaterialSymbols.CheckCircle
        CatallaxTaskStatus.OPEN -> MaterialSymbols.Flag
    }

/** A status's color: open work in the accent, money held in bitcoin orange, done in green. */
@Composable
internal fun CatallaxTaskStatus.color(): Color =
    when (this) {
        CatallaxTaskStatus.PROPOSED, CatallaxTaskStatus.OPEN -> MaterialTheme.colorScheme.primary
        CatallaxTaskStatus.FUNDED -> MaterialTheme.colorScheme.bitcoinColor
        CatallaxTaskStatus.IN_PROGRESS -> MaterialTheme.colorScheme.tertiary
        CatallaxTaskStatus.SUBMITTED -> MaterialTheme.colorScheme.warningStatusText
        CatallaxTaskStatus.CONCLUDED -> MaterialTheme.colorScheme.goodStatusText
    }

@Composable
internal fun CatallaxResolution.color(): Color =
    when (this) {
        CatallaxResolution.SUCCESSFUL -> MaterialTheme.colorScheme.goodStatusText
        CatallaxResolution.REJECTED -> MaterialTheme.colorScheme.error
        CatallaxResolution.CANCELLED, CatallaxResolution.ABANDONED -> MaterialTheme.colorScheme.grayText
    }

/** A tinted pill: the label in [color] on a wash of it, so the status reads before the words do. */
@Composable
internal fun CatallaxPill(
    label: String,
    icon: MaterialSymbol?,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier =
            modifier
                .clip(CircleShape)
                .background(color.copy(alpha = 0.14f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        icon?.let { Icon(symbol = it, contentDescription = null, tint = color, modifier = Modifier.size(14.dp)) }
        Text(text = label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
    }
}

/** The reward, the first thing a worker reads: big, in sats, with the bolt. */
@Composable
internal fun CatallaxReward(
    sats: Long,
    modifier: Modifier = Modifier,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Icon(symbol = MaterialSymbols.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.bitcoinColor, modifier = Modifier.size(22.dp))
        Text(
            text = satsText(sats),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** "Due in 3 days", "Due today", "Overdue": the deadline as the time left, colored as it nears. */
@Composable
internal fun CatallaxDeadline(
    deadline: Long,
    isOpen: Boolean,
) {
    val left = deadline - TimeUtils.now()
    val days = (left / TimeUtils.ONE_DAY).toInt()
    val (text, color) =
        when {
            left < 0 -> stringRes(Res.string.catallax_overdue) to if (isOpen) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.grayText
            days < 1 -> stringRes(Res.string.catallax_due_today) to MaterialTheme.colorScheme.warningStatusText
            else -> pluralStringRes(Res.plurals.catallax_due_in_days, days, days) to if (days <= 3) MaterialTheme.colorScheme.warningStatusText else MaterialTheme.colorScheme.grayText
        }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(symbol = MaterialSymbols.Schedule, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Text(text = text, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = color)
    }
}

/** Where the task is in its life: a dot per step, filled up to the current one. */
@Composable
internal fun CatallaxStepper(
    status: CatallaxTaskStatus,
    endColor: Color = status.color(),
) {
    val current = CatallaxLifecycle.indexOf(status)
    if (current < 0) return
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CatallaxLifecycle.forEachIndexed { index, _ ->
                val reached = index <= current
                val dotColor = if (reached) endColor else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
                Box(Modifier.size(if (index == current) 12.dp else 8.dp).clip(CircleShape).background(dotColor))
                if (index < CatallaxLifecycle.lastIndex) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(2.dp)
                            .background(if (index < current) endColor else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)),
                    )
                }
            }
        }
    }
}

/** The escrow filling toward the reward, for tasks whose zaps go to the arbiter. */
@Composable
internal fun CatallaxEscrowBar(
    fundedSats: Long,
    rewardSats: Long,
) {
    val progress = if (rewardSats > 0) (fundedSats.toFloat() / rewardSats).coerceIn(0f, 1f) else 0f
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
            color = MaterialTheme.colorScheme.fundraiserProgressColor,
            gapSize = 0.dp,
            strokeCap = StrokeCap.Round,
            drawStopIndicator = {},
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(symbol = MaterialSymbols.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(14.dp))
            Text(
                text = stringRes(Res.string.catallax_escrow_progress, showAmountWithZero(BigDecimal(fundedSats)), showAmount(BigDecimal(rewardSats))),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.grayText,
            )
        }
    }
}

/** "1 sat", "21k sats": an amount with the noun in the right form. */
@Composable
internal fun satsText(sats: Long): String = pluralStringRes(Res.plurals.cashu_sats, sats.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), showAmountWithZero(BigDecimal(sats)))
