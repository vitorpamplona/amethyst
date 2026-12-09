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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.agents.PlanUsage
import com.vitorpamplona.agents.PlanUsageWindow
import com.vitorpamplona.amethyst.commons.claudecode.AgentPlanUsage
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodePlanUsageViewModel
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeService
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.claude_code_close
import com.vitorpamplona.amethyst.commons.resources.plan_usage_desc
import com.vitorpamplona.amethyst.commons.resources.plan_usage_limit
import com.vitorpamplona.amethyst.commons.resources.plan_usage_limited
import com.vitorpamplona.amethyst.commons.resources.plan_usage_meter
import com.vitorpamplona.amethyst.commons.resources.plan_usage_meter_tooltip
import com.vitorpamplona.amethyst.commons.resources.plan_usage_month
import com.vitorpamplona.amethyst.commons.resources.plan_usage_none
import com.vitorpamplona.amethyst.commons.resources.plan_usage_reading
import com.vitorpamplona.amethyst.commons.resources.plan_usage_resets
import com.vitorpamplona.amethyst.commons.resources.plan_usage_session
import com.vitorpamplona.amethyst.commons.resources.plan_usage_title
import com.vitorpamplona.amethyst.commons.resources.plan_usage_used
import com.vitorpamplona.amethyst.commons.resources.plan_usage_week
import com.vitorpamplona.amethyst.commons.resources.refresh
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs

/**
 * How much of each installed agent's plan is used: every limit it reports, how full, and when it
 * starts over. Opening it reads them anew (each agent at most once a minute); Refresh forces it.
 */
@Composable
internal fun PlanUsageDialog(onDismiss: () -> Unit) {
    val viewModel = rememberViewModel(key = "ClaudeCodePlanUsage") { ClaudeCodePlanUsageViewModel(ClaudeCodeService.shared) }
    val agents by viewModel.agents.collectAsStateWithLifecycle()
    // Keyed on which agents are installed: the list may still be loading when the dialog opens.
    val ids = agents.map { it.agentId }
    LaunchedEffect(ids) { viewModel.refresh() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = formDialogColor(),
        title = { Text(stringRes(Res.string.plan_usage_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(FormGap)) {
                Text(stringRes(Res.string.plan_usage_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
                agents.forEach { AgentCard(it) }
            }
        },
        dismissButton = {
            TextButton(enabled = agents.none { it.refreshing }, onClick = { viewModel.refresh(force = true) }) { Text(stringRes(Res.string.refresh)) }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.claude_code_close)) } },
    )
}

/** One agent: its name, then a bar per limit. */
@Composable
private fun AgentCard(agent: AgentPlanUsage) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(CardPadding), verticalArrangement = Arrangement.spacedBy(PartGap)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(agent.agentName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (agent.refreshing) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            }
            val windows = agent.usage?.windows.orEmpty()
            when {
                windows.isNotEmpty() -> windows.forEach { WindowRow(it) }
                agent.refreshing -> Text(stringRes(Res.string.plan_usage_reading), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
                else -> Text(stringRes(Res.string.plan_usage_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
            }
        }
    }
}

@Composable
private fun WindowRow(window: PlanUsageWindow) {
    val color = usageColor(window)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(windowLabel(window), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(InlineGap))
            Text(
                if (window.limited) stringRes(Res.string.plan_usage_limited) else stringRes(Res.string.plan_usage_used, window.usedPercent),
                style = MaterialTheme.typography.labelMedium,
                color = color,
            )
        }
        LinearProgressIndicator(
            progress = { (window.usedPercent / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
            color = color,
            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            drawStopIndicator = {},
        )
        resetText(window)?.let {
            Text(stringRes(Res.string.plan_usage_resets, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
        }
    }
}

/**
 * Under the composer, beside the context meter: how full the plan's tightest limit is. A click
 * opens every limit of every agent.
 */
@Composable
internal fun PlanMeter(
    usage: PlanUsage,
    onClick: () -> Unit,
) {
    val window = usage.tightest ?: return
    val color = usageColor(window, quiet = MaterialTheme.colorScheme.grayText)
    HoverTooltip(stringRes(Res.string.plan_usage_meter_tooltip, windowLabel(window), window.usedPercent)) {
        Row(
            Modifier.clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(
                progress = { (window.usedPercent / 100f).coerceIn(0.02f, 1f) },
                modifier = Modifier.size(12.dp),
                strokeWidth = 2.dp,
                color = color,
                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            )
            Spacer(Modifier.width(6.dp))
            Text(stringRes(Res.string.plan_usage_meter, window.usedPercent), style = MaterialTheme.typography.labelSmall, color = color)
        }
    }
}

/** Red when full or nearly, amber past most of it, else [quiet]. */
@Composable
private fun usageColor(
    window: PlanUsageWindow,
    quiet: Color = MaterialTheme.colorScheme.primary,
): Color =
    when {
        window.limited || window.usedPercent >= 90 -> MaterialTheme.colorScheme.error
        window.usedPercent >= 70 -> MaterialTheme.colorScheme.tertiary
        else -> quiet
    }

/** "Current session", "Current week · Opus", "Current month": the window's length, and the model it counts alone. */
@Composable
private fun windowLabel(window: PlanUsageWindow): String {
    val base =
        when {
            window.minutes.isAbout(PlanUsageWindow.SESSION_MINUTES) -> stringRes(Res.string.plan_usage_session)

            window.minutes.isAbout(PlanUsageWindow.WEEK_MINUTES) -> stringRes(Res.string.plan_usage_week)

            // Codex's free plan: one window of 30 days.
            window.minutes.isAbout(PlanUsageWindow.MONTH_MINUTES) -> stringRes(Res.string.plan_usage_month)

            else -> stringRes(Res.string.plan_usage_limit)
        }
    return window.scope?.let { "$base · $it" } ?: base
}

/** Agents round a window's length (a five-hour one may say 299 minutes). */
private fun Long?.isAbout(minutes: Long) = this != null && abs(this - minutes) <= minutes / 20

/** When [window] starts over, in the user's own format: the time alone when that is within a day. */
private fun resetText(window: PlanUsageWindow): String? {
    val at = window.resetsAt ?: return window.resetsText
    val reset = Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault())
    val soon = at - Instant.now().epochSecond < 24 * 60 * 60
    val format = if (soon) DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT) else DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    return reset.format(format)
}
