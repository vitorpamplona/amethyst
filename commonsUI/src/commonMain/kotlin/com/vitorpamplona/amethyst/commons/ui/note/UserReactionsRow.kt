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
package com.vitorpamplona.amethyst.commons.ui.note

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment.Companion.CenterVertically
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.notifications.NotificationSummaryState
import com.vitorpamplona.amethyst.commons.notifications.NotificationTypeFilter
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.notification_filter_reactions
import com.vitorpamplona.amethyst.commons.resources.notification_filter_replies
import com.vitorpamplona.amethyst.commons.resources.notification_filter_reposts
import com.vitorpamplona.amethyst.commons.resources.notification_filter_zaps
import com.vitorpamplona.amethyst.commons.resources.notification_summary_toggle_chart
import com.vitorpamplona.amethyst.commons.resources.zaps
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.BitcoinOrange
import com.vitorpamplona.amethyst.commons.ui.theme.LikedColor
import com.vitorpamplona.amethyst.commons.ui.theme.RepostedColor
import com.vitorpamplona.amethyst.commons.ui.theme.RoyalBlue
import com.vitorpamplona.amethyst.commons.ui.theme.Size18Modifier
import com.vitorpamplona.amethyst.commons.ui.theme.Size20Modifier

private val SummaryPillShape = RoundedCornerShape(8.dp)

@Composable
fun UserReactionsRow(
    model: NotificationSummaryState,
    showChart: Boolean = false,
    selectedFilter: NotificationTypeFilter = NotificationTypeFilter.ALL,
    onSelectFilter: ((NotificationTypeFilter) -> Unit)? = null,
    onToggleChart: () -> Unit,
) {
    val replyCount by model.summaryReplyCount.collectAsStateWithLifecycle("")
    val boostCount by model.summaryBoostCount.collectAsStateWithLifecycle("")
    val reactionCount by model.summaryReactionCount.collectAsStateWithLifecycle("")
    val zapAmount by model.summaryZapAmount.collectAsStateWithLifecycle("")

    UserReactionsRowContent(
        replyCount = replyCount,
        boostCount = boostCount,
        reactionCount = reactionCount,
        zapAmount = zapAmount,
        showChart = showChart,
        selectedFilter = selectedFilter,
        onSelectFilter = onSelectFilter,
        onToggleChart = onToggleChart,
    )
}

@Composable
internal fun UserReactionsRowContent(
    replyCount: String,
    boostCount: String,
    reactionCount: String,
    zapAmount: String,
    showChart: Boolean = false,
    selectedFilter: NotificationTypeFilter = NotificationTypeFilter.ALL,
    onSelectFilter: ((NotificationTypeFilter) -> Unit)? = null,
    onToggleChart: () -> Unit,
) {
    Row(
        verticalAlignment = CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        ChartToggleButton(
            showChart = showChart,
            onToggleChart = onToggleChart,
        )

        Spacer(modifier = Modifier.width(6.dp))
        Box(
            modifier =
                Modifier
                    .width(1.dp)
                    .height(18.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        )
        Spacer(modifier = Modifier.width(4.dp))

        // Natural-width filter pills distributed evenly across the available space;
        // falls back to horizontal scroll on very narrow panels so digits never clip.
        BoxWithConstraints(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier =
                    Modifier
                        .horizontalScroll(rememberScrollState())
                        .widthIn(min = maxWidth),
            ) {
                SummaryFilterSlot(
                    filter = NotificationTypeFilter.REPLIES,
                    selectedFilter = selectedFilter,
                    accentColor = RoyalBlue,
                    label = stringRes(Res.string.notification_filter_replies),
                    onSelectFilter = onSelectFilter,
                    onFallbackClick = onToggleChart,
                ) {
                    CommentIcon(Size18Modifier, RoyalBlue)
                    Spacer(modifier = Modifier.width(3.dp))
                    SummaryCountText(replyCount)
                }

                SummaryFilterSlot(
                    filter = NotificationTypeFilter.REPOSTS,
                    selectedFilter = selectedFilter,
                    accentColor = RepostedColor,
                    label = stringRes(Res.string.notification_filter_reposts),
                    onSelectFilter = onSelectFilter,
                    onFallbackClick = onToggleChart,
                ) {
                    RepostedIcon(modifier = Size20Modifier)
                    Spacer(modifier = Modifier.width(3.dp))
                    SummaryCountText(boostCount)
                }

                SummaryFilterSlot(
                    filter = NotificationTypeFilter.REACTIONS,
                    selectedFilter = selectedFilter,
                    accentColor = LikedColor,
                    label = stringRes(Res.string.notification_filter_reactions),
                    onSelectFilter = onSelectFilter,
                    onFallbackClick = onToggleChart,
                ) {
                    LikedIcon(modifier = Size18Modifier)
                    Spacer(modifier = Modifier.width(3.dp))
                    SummaryCountText(reactionCount)
                }

                SummaryFilterSlot(
                    filter = NotificationTypeFilter.ZAPS,
                    selectedFilter = selectedFilter,
                    accentColor = BitcoinOrange,
                    label = stringRes(Res.string.notification_filter_zaps),
                    onSelectFilter = onSelectFilter,
                    onFallbackClick = onToggleChart,
                ) {
                    Icon(
                        symbol = MaterialSymbols.Bolt,
                        contentDescription = stringRes(Res.string.zaps),
                        modifier = Size20Modifier,
                        tint = BitcoinOrange,
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    SummaryCountText(zapAmount)
                }
            }
        }
    }
}

@Composable
private fun ChartToggleButton(
    showChart: Boolean,
    onToggleChart: () -> Unit,
) {
    val chartTooltip = stringRes(Res.string.notification_summary_toggle_chart)
    val containerColor =
        if (showChart) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        }
    val borderColor =
        if (showChart) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        }
    val iconTint =
        if (showChart) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }

    HoverTooltip(chartTooltip) {
        Box(
            modifier =
                Modifier
                    .clip(SummaryPillShape)
                    .background(containerColor)
                    .border(1.dp, borderColor, SummaryPillShape)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .toggleable(
                        value = showChart,
                        role = Role.Button,
                        onValueChange = { onToggleChart() },
                    ).semantics { contentDescription = chartTooltip }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            SplineChartIcon(
                tint = iconTint,
                modifier = Size20Modifier,
            )
        }
    }
}

/**
 * Miniature curved spline + soft area fill icon mirroring the Vico cubic line chart revealed below.
 */
@Composable
private fun SplineChartIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val primaryCurve =
            Path().apply {
                moveTo(w * 0.08f, h * 0.72f)
                cubicTo(w * 0.24f, h * 0.72f, w * 0.26f, h * 0.24f, w * 0.42f, h * 0.28f)
                cubicTo(w * 0.56f, h * 0.32f, w * 0.58f, h * 0.68f, w * 0.72f, h * 0.62f)
                cubicTo(w * 0.84f, h * 0.56f, w * 0.86f, h * 0.22f, w * 0.94f, h * 0.18f)
            }

        val areaFill =
            Path().apply {
                addPath(primaryCurve)
                lineTo(w * 0.94f, h * 0.88f)
                lineTo(w * 0.08f, h * 0.88f)
                close()
            }

        drawPath(
            path = areaFill,
            brush =
                Brush.verticalGradient(
                    colors = listOf(tint.copy(alpha = 0.26f), Color.Transparent),
                    startY = h * 0.18f,
                    endY = h * 0.88f,
                ),
        )

        val secondaryCurve =
            Path().apply {
                moveTo(w * 0.08f, h * 0.82f)
                cubicTo(w * 0.28f, h * 0.78f, w * 0.36f, h * 0.52f, w * 0.54f, h * 0.58f)
                cubicTo(w * 0.70f, h * 0.64f, w * 0.78f, h * 0.76f, w * 0.94f, h * 0.48f)
            }

        drawPath(
            path = secondaryCurve,
            color = tint.copy(alpha = 0.42f),
            style = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        drawPath(
            path = primaryCurve,
            color = tint,
            style = Stroke(width = 1.75.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
private fun SummaryFilterSlot(
    filter: NotificationTypeFilter,
    selectedFilter: NotificationTypeFilter,
    accentColor: Color,
    label: String,
    onSelectFilter: ((NotificationTypeFilter) -> Unit)?,
    onFallbackClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val isSelected = selectedFilter == filter
    val isDimmed = selectedFilter != NotificationTypeFilter.ALL && !isSelected
    val containerColor = if (isSelected) accentColor.copy(alpha = 0.16f) else Color.Transparent
    val borderModifier =
        if (isSelected) {
            Modifier.border(1.dp, accentColor.copy(alpha = 0.5f), SummaryPillShape)
        } else {
            Modifier
        }

    val clickModifier =
        if (onSelectFilter != null) {
            Modifier
                .selectable(
                    selected = isSelected,
                    role = Role.Tab,
                    onClick = {
                        val next = if (isSelected) NotificationTypeFilter.ALL else filter
                        onSelectFilter(next)
                    },
                ).semantics { contentDescription = label }
        } else {
            Modifier.clickable(onClick = onFallbackClick)
        }

    HoverTooltip(label) {
        Row(
            verticalAlignment = CenterVertically,
            modifier =
                modifier
                    .padding(horizontal = 1.dp)
                    .clip(SummaryPillShape)
                    .background(containerColor)
                    .then(borderModifier)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .then(clickModifier)
                    .alpha(if (isDimmed) 0.42f else 1f)
                    .padding(horizontal = 5.dp, vertical = 4.dp),
            content = content,
        )
    }
}

@Composable
private fun SummaryCountText(text: String) {
    Text(
        text = text,
        fontWeight = FontWeight.Bold,
        fontSize = MaterialTheme.typography.bodyLarge.fontSize,
        maxLines = 1,
        softWrap = false,
    )
}
