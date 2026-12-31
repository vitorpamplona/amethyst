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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.notifications

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.compose.common.ProvideVicoTheme
import com.vitorpamplona.amethyst.commons.notifications.NotificationSummaryPeriod
import com.vitorpamplona.amethyst.commons.notifications.NotificationSummaryState
import com.vitorpamplona.amethyst.commons.notifications.NotificationTypeFilter
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.notification_filter_reactions
import com.vitorpamplona.amethyst.commons.resources.notification_filter_replies
import com.vitorpamplona.amethyst.commons.resources.notification_filter_reposts
import com.vitorpamplona.amethyst.commons.resources.notification_filter_zaps
import com.vitorpamplona.amethyst.commons.resources.notification_summary_period_24h
import com.vitorpamplona.amethyst.commons.resources.notification_summary_period_24h_description
import com.vitorpamplona.amethyst.commons.resources.notification_summary_period_7d
import com.vitorpamplona.amethyst.commons.resources.notification_summary_period_7d_description
import com.vitorpamplona.amethyst.commons.resources.route_notifications
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.note.UserReactionsRow
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.notifications.chart.ShowChart
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.notifications.chart.toChartModel
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.chartStyle
import org.jetbrains.compose.resources.StringResource

private val PeriodToggleShape = RoundedCornerShape(8.dp)
private val PeriodSegmentShape = RoundedCornerShape(6.dp)

fun notificationTypeFilterLabel(filter: NotificationTypeFilter): StringResource =
    when (filter) {
        NotificationTypeFilter.ALL -> Res.string.route_notifications
        NotificationTypeFilter.REPLIES -> Res.string.notification_filter_replies
        NotificationTypeFilter.REPOSTS -> Res.string.notification_filter_reposts
        NotificationTypeFilter.REACTIONS -> Res.string.notification_filter_reactions
        NotificationTypeFilter.ZAPS -> Res.string.notification_filter_zaps
    }

/** Compact `24h | 7d` segmented toggle that sits beside the Notifications header title. */
@Composable
fun NotificationSummaryPeriodToggle(
    state: NotificationSummaryState,
    modifier: Modifier = Modifier,
) {
    val selectedPeriod by state.summaryPeriod.collectAsStateWithLifecycle()
    NotificationSummaryPeriodToggleContent(
        selectedPeriod = selectedPeriod,
        onSelectPeriod = state::setSummaryPeriod,
        modifier = modifier,
    )
}

@Composable
internal fun NotificationSummaryPeriodToggleContent(
    selectedPeriod: NotificationSummaryPeriod,
    onSelectPeriod: (NotificationSummaryPeriod) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .clip(PeriodToggleShape)
                .background(colors.surfaceVariant.copy(alpha = 0.35f))
                .border(1.dp, colors.outlineVariant.copy(alpha = 0.45f), PeriodToggleShape)
                .padding(2.dp),
    ) {
        PeriodSegment(
            label = stringRes(Res.string.notification_summary_period_24h),
            description = stringRes(Res.string.notification_summary_period_24h_description),
            selected = selectedPeriod == NotificationSummaryPeriod.LAST_24H,
            onClick = { onSelectPeriod(NotificationSummaryPeriod.LAST_24H) },
        )
        PeriodSegment(
            label = stringRes(Res.string.notification_summary_period_7d),
            description = stringRes(Res.string.notification_summary_period_7d_description),
            selected = selectedPeriod == NotificationSummaryPeriod.LAST_7D,
            onClick = { onSelectPeriod(NotificationSummaryPeriod.LAST_7D) },
        )
    }
}

@Composable
private fun PeriodSegment(
    label: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    HoverTooltip(description) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) colors.primary else colors.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            modifier =
                Modifier
                    .clip(PeriodSegmentShape)
                    .background(if (selected) colors.primary.copy(alpha = 0.16f) else Color.Transparent)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .selectable(
                        selected = selected,
                        role = Role.Tab,
                        onClick = onClick,
                    ).semantics { contentDescription = description }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
fun SummaryBar(
    state: NotificationSummaryState,
    typeFilter: NotificationTypeFilter = NotificationTypeFilter.ALL,
    onTypeFilterChange: ((NotificationTypeFilter) -> Unit)? = null,
) {
    // Saved, so the chart stays open when the panel is folded and shown again, or popped out.
    var showChart by rememberSaveable { mutableStateOf(false) }

    // Opaque background: DisappearingScaffold layers feed content under the topBar
    // on scroll, and SummaryBar otherwise has no container of its own.
    Column(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
        UserReactionsRow(
            model = state,
            showChart = showChart,
            selectedFilter = typeFilter,
            onSelectFilter = onTypeFilterChange,
            onToggleChart = { showChart = !showChart },
        )

        AnimatedVisibility(
            visible = showChart,
            enter = slideInVertically() + expandVertically(),
            exit = slideOutVertically() + shrinkVertically(),
        ) {
            Row(
                modifier =
                    Modifier
                        .padding(vertical = 0.dp, horizontal = 20.dp)
                        .clickable(onClick = { showChart = !showChart }),
            ) {
                ProvideVicoTheme(MaterialTheme.colorScheme.chartStyle) {
                    ObserveAndShowChart(state)
                }
            }
        }
    }
}

@Composable
private fun ObserveAndShowChart(state: NotificationSummaryState) {
    val chartData by state.chart.collectAsStateWithLifecycle(state.chartData.value)

    chartData?.let {
        val chartModel = remember(it) { it.toChartModel(state) }
        ShowChart(chartModel)
    }
}
