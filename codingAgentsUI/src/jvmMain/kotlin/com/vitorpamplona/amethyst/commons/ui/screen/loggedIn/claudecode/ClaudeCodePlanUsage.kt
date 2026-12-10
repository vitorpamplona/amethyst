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

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.agents.PlanUsage
import com.vitorpamplona.agents.PlanUsageWindow
import com.vitorpamplona.amethyst.commons.claudecode.AgentPlanUsage
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodePlanUsageViewModel
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeService
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.claude_code_close
import com.vitorpamplona.amethyst.commons.resources.plan_usage_ago_days
import com.vitorpamplona.amethyst.commons.resources.plan_usage_ago_hours
import com.vitorpamplona.amethyst.commons.resources.plan_usage_ago_minutes
import com.vitorpamplona.amethyst.commons.resources.plan_usage_all_models
import com.vitorpamplona.amethyst.commons.resources.plan_usage_desc
import com.vitorpamplona.amethyst.commons.resources.plan_usage_failed
import com.vitorpamplona.amethyst.commons.resources.plan_usage_in_days
import com.vitorpamplona.amethyst.commons.resources.plan_usage_in_hours
import com.vitorpamplona.amethyst.commons.resources.plan_usage_in_minutes
import com.vitorpamplona.amethyst.commons.resources.plan_usage_limit
import com.vitorpamplona.amethyst.commons.resources.plan_usage_limited
import com.vitorpamplona.amethyst.commons.resources.plan_usage_meter
import com.vitorpamplona.amethyst.commons.resources.plan_usage_meter_limited
import com.vitorpamplona.amethyst.commons.resources.plan_usage_meter_tooltip
import com.vitorpamplona.amethyst.commons.resources.plan_usage_meter_tooltip_limited
import com.vitorpamplona.amethyst.commons.resources.plan_usage_month
import com.vitorpamplona.amethyst.commons.resources.plan_usage_none
import com.vitorpamplona.amethyst.commons.resources.plan_usage_resets
import com.vitorpamplona.amethyst.commons.resources.plan_usage_resets_in
import com.vitorpamplona.amethyst.commons.resources.plan_usage_session
import com.vitorpamplona.amethyst.commons.resources.plan_usage_title
import com.vitorpamplona.amethyst.commons.resources.plan_usage_updated_ago
import com.vitorpamplona.amethyst.commons.resources.plan_usage_updated_now
import com.vitorpamplona.amethyst.commons.resources.plan_usage_used
import com.vitorpamplona.amethyst.commons.resources.plan_usage_week
import com.vitorpamplona.amethyst.commons.resources.refresh
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.PluralStringResource
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * How much of each installed agent's plan is used: every limit it reports, how full, and when it
 * starts over. Opening it reads them anew (each agent at most once a minute); the refresh button
 * in the title forces it.
 */
@Composable
internal fun PlanUsageDialog(onDismiss: () -> Unit) {
    val viewModel = rememberViewModel(key = "ClaudeCodePlanUsage") { ClaudeCodePlanUsageViewModel(ClaudeCodeService.shared) }
    val agents by viewModel.agents.collectAsStateWithLifecycle()
    val now = rememberNowMillis()
    // Keyed on which agents are installed: the list may still be loading when the dialog opens.
    val ids = agents.map { it.agentId }
    LaunchedEffect(ids) { viewModel.refresh() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = formDialogColor(),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringRes(Res.string.plan_usage_title), modifier = Modifier.weight(1f))
                RefreshAction(refreshing = agents.any { it.refreshing }, onRefresh = { viewModel.refresh(force = true) })
            }
        },
        text = {
            // Cards grow as their readings arrive: eased, so the centered dialog doesn't jump.
            Column(Modifier.verticalScroll(rememberScrollState()).animateContentSize(), verticalArrangement = Arrangement.spacedBy(FormGap)) {
                Text(stringRes(Res.string.plan_usage_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
                agents.forEach { AgentCard(it, now) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.claude_code_close)) } },
    )
}

/** Reads every agent again; a spinner in its place while any is being read. */
@Composable
private fun RefreshAction(
    refreshing: Boolean,
    onRefresh: () -> Unit,
) {
    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
        if (refreshing) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            val label = stringRes(Res.string.refresh)
            HoverTooltip(label) {
                IconButton(onClick = onRefresh) { Icon(MaterialSymbols.Refresh, contentDescription = label, modifier = Modifier.size(20.dp)) }
            }
        }
    }
}

/** One agent: its name and plan, a bar per limit, and how old the reading is. */
@Composable
private fun AgentCard(
    agent: AgentPlanUsage,
    now: Long,
) {
    val usage = agent.usage?.asOf(now)
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(CardPadding), verticalArrangement = Arrangement.spacedBy(PartGap)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(agent.agentName, style = MaterialTheme.typography.titleSmall)
                planName(usage?.plan)?.let {
                    Text(" · $it", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.grayText)
                }
            }
            val windows = usage?.windows.orEmpty()
            when {
                windows.isNotEmpty() -> {
                    windows.forEach { WindowRow(it, windows, now) }
                    if (agent.failed) FailedNote() else UpdatedNote(usage!!.updatedAt, now)
                }

                // Two placeholders, the most limits a plan usually has, so the card barely grows.
                agent.refreshing -> {
                    repeat(2) { PlaceholderRow() }
                }

                agent.failed -> {
                    FailedNote()
                }

                else -> {
                    Text(stringRes(Res.string.plan_usage_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
                }
            }
        }
    }
}

@Composable
private fun FailedNote() {
    Text(stringRes(Res.string.plan_usage_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun UpdatedNote(
    updatedAt: Long,
    now: Long,
) {
    val age = now - updatedAt
    val text = if (age < 60_000) stringRes(Res.string.plan_usage_updated_now) else stringRes(Res.string.plan_usage_updated_ago, agoText(age))
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.grayText)
}

@Composable
private fun WindowRow(
    window: PlanUsageWindow,
    siblings: List<PlanUsageWindow>,
    now: Long,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(windowLabel(window, siblings), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(InlineGap))
            Text(
                if (window.limited) stringRes(Res.string.plan_usage_limited) else stringRes(Res.string.plan_usage_used, window.usedPercent),
                style = MaterialTheme.typography.labelMedium,
                color = usageColor(window, quiet = MaterialTheme.colorScheme.grayText),
            )
        }
        LinearProgressIndicator(
            progress = { (window.usedPercent / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
            color = usageColor(window, quiet = MaterialTheme.colorScheme.primary),
            trackColor = MaterialTheme.colorScheme.outlineVariant,
            drawStopIndicator = {},
        )
        resetLine(window, now)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
        }
    }
}

/** A [WindowRow]'s shape while its reading is on the way: the same height, so nothing moves when it lands. */
@Composable
private fun PlaceholderRow() {
    val shade = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth(0.35f).clip(RoundedCornerShape(4.dp)).background(shade)) { Text(" ", style = MaterialTheme.typography.bodyMedium) }
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.outlineVariant),
        )
        Box(Modifier.fillMaxWidth(0.55f).clip(RoundedCornerShape(4.dp)).background(shade)) { Text(" ", style = MaterialTheme.typography.bodySmall) }
    }
}

/**
 * Under the composer, beside the context meter: how full the plan's tightest limit is, or when it
 * comes back once one is reached. A chip like the mode and model ones beside it: a click opens
 * every limit of every agent.
 */
@Composable
internal fun PlanMeter(
    usage: PlanUsage,
    onClick: () -> Unit,
) {
    val now = rememberNowMillis()
    val window = usage.asOf(now).tightest ?: return
    val color = usageColor(window, quiet = MaterialTheme.colorScheme.grayText)
    val label = windowLabel(window, usage.windows)
    val resetsAt = window.resetsAt?.takeIf { window.limited }
    val text: String
    val tooltip: String
    if (resetsAt != null) {
        val left = inText(resetsAt * 1000 - now)
        text = stringRes(Res.string.plan_usage_meter_limited, left)
        tooltip = stringRes(Res.string.plan_usage_meter_tooltip_limited, label, left, absoluteTime(resetsAt, now))
    } else {
        text = if (window.limited) stringRes(Res.string.plan_usage_limited) else stringRes(Res.string.plan_usage_meter, window.usedPercent)
        tooltip = stringRes(Res.string.plan_usage_meter_tooltip, label, window.usedPercent)
    }
    HoverTooltip(tooltip) {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .clickable(onClickLabel = stringRes(Res.string.plan_usage_title), role = Role.Button, onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 4.dp),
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
            Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
        }
    }
}

/** The time, ticking every half minute: ages and countdowns on screen move without a new reading. */
@Composable
private fun rememberNowMillis(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    return now
}

/** Red when full or nearly, amber past most of it, else [quiet]. */
@Composable
private fun usageColor(
    window: PlanUsageWindow,
    quiet: Color,
): Color =
    when {
        window.limited || window.usedPercent >= 90 -> MaterialTheme.colorScheme.error
        window.usedPercent >= 70 -> MaterialTheme.colorScheme.tertiary
        else -> quiet
    }

/**
 * "Current session", "Current week · Opus", "Current month": the window's length, and the model it
 * counts alone. A window that counts everything says so when [siblings] has a model's own of the
 * same length, so "Current week" doesn't read as either.
 */
@Composable
private fun windowLabel(
    window: PlanUsageWindow,
    siblings: List<PlanUsageWindow>,
): String {
    val base =
        when {
            window.minutes.isAbout(PlanUsageWindow.SESSION_MINUTES) -> stringRes(Res.string.plan_usage_session)

            window.minutes.isAbout(PlanUsageWindow.WEEK_MINUTES) -> stringRes(Res.string.plan_usage_week)

            // Codex's free plan: one window of 30 days.
            window.minutes.isAbout(PlanUsageWindow.MONTH_MINUTES) -> stringRes(Res.string.plan_usage_month)

            else -> stringRes(Res.string.plan_usage_limit)
        }
    val scope =
        window.scope
            ?: stringRes(Res.string.plan_usage_all_models).takeIf { siblings.any { it.scope != null && it.minutes == window.minutes } }
    return scope?.let { "$base · $it" } ?: base
}

/** Agents round a window's length (a five-hour one may say 299 minutes). */
private fun Long?.isAbout(minutes: Long) = this != null && abs(this - minutes) <= minutes / 20

/** `free`, `pro`: the plan's name, capitalized as a product name. */
private fun planName(plan: String?): String? =
    plan
        ?.takeIf { it.isNotBlank() }
        ?.split('_', '-')
        ?.joinToString(" ") { word -> word.replaceFirstChar { it.titlecase(Locale.ROOT) } }

/** "Resets in 3 days · Sat 4:00 AM": how long first, which is what the user waits on, then when. */
@Composable
private fun resetLine(
    window: PlanUsageWindow,
    now: Long,
): String? {
    val at = window.resetsAt ?: return window.resetsText?.let { stringRes(Res.string.plan_usage_resets, it) }
    return stringRes(Res.string.plan_usage_resets_in, inText(at * 1000 - now), absoluteTime(at, now))
}

/** "in 3 days", "in 2 hours", "in 25 minutes": [millis] ahead, in its largest whole unit; at least a minute. */
@Composable
private fun inText(millis: Long): String = spanText(millis, Res.plurals.plan_usage_in_days, Res.plurals.plan_usage_in_hours, Res.plurals.plan_usage_in_minutes)

/** "3 days ago", "4 minutes ago": [millis] past, as [inText] counts it. */
@Composable
private fun agoText(millis: Long): String = spanText(millis, Res.plurals.plan_usage_ago_days, Res.plurals.plan_usage_ago_hours, Res.plurals.plan_usage_ago_minutes)

/**
 * [millis] in its largest whole unit, through phrases each locale words whole ("vor 3 Tagen",
 * "před 3 dny"): a bare count dropped into a sentence would take the wrong case.
 */
@Composable
private fun spanText(
    millis: Long,
    days: PluralStringResource,
    hours: PluralStringResource,
    minutes: PluralStringResource,
): String {
    val total = (millis / 60_000).coerceAtLeast(1)
    return when {
        total >= 24 * 60 -> (total / (24 * 60)).toInt().let { pluralStringRes(days, it, it) }
        total >= 60 -> (total / 60).toInt().let { pluralStringRes(hours, it, it) }
        else -> total.toInt().let { pluralStringRes(minutes, it, it) }
    }
}

/**
 * [epochSeconds] in the user's own format, as short as is still clear from [nowMillis]: the time
 * within a day, the weekday and time within a week, else the date, with the year only when it
 * isn't this one. CLDR skeletons, so each locale orders and punctuates them its own way.
 */
internal fun absoluteTime(
    epochSeconds: Long,
    nowMillis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
): String {
    val at = Instant.ofEpochSecond(epochSeconds).atZone(zone)
    val ahead = epochSeconds * 1000 - nowMillis
    val skeleton =
        when {
            ahead < DAY_MS -> "jm"
            ahead < WEEK_MS -> "Ejm"
            at.year == Instant.ofEpochMilli(nowMillis).atZone(zone).year -> "MMMd"
            else -> "yMMMd"
        }
    return DateTimeFormatter.ofLocalizedPattern(skeleton).withLocale(locale).format(at)
}

private const val DAY_MS = 24 * 60 * 60_000L
private const val WEEK_MS = 7 * DAY_MS
