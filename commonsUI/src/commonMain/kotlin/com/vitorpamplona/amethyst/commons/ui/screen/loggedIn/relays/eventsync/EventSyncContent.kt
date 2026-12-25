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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.eventsync

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.RangeSliderState
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyRefusals
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyTargetState
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync
import com.vitorpamplona.amethyst.commons.relays.eventsync.SyncDates
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.event_sync_activity_log
import com.vitorpamplona.amethyst.commons.resources.event_sync_activity_log_finished
import com.vitorpamplona.amethyst.commons.resources.event_sync_cancel
import com.vitorpamplona.amethyst.commons.resources.event_sync_catching_up
import com.vitorpamplona.amethyst.commons.resources.event_sync_date_filter_12_months
import com.vitorpamplona.amethyst.commons.resources.event_sync_date_filter_30_days
import com.vitorpamplona.amethyst.commons.resources.event_sync_date_filter_all_time
import com.vitorpamplona.amethyst.commons.resources.event_sync_date_filter_custom
import com.vitorpamplona.amethyst.commons.resources.event_sync_date_filter_now
import com.vitorpamplona.amethyst.commons.resources.event_sync_date_filter_since
import com.vitorpamplona.amethyst.commons.resources.event_sync_date_filter_title
import com.vitorpamplona.amethyst.commons.resources.event_sync_date_filter_until
import com.vitorpamplona.amethyst.commons.resources.event_sync_destination_later
import com.vitorpamplona.amethyst.commons.resources.event_sync_destination_missed
import com.vitorpamplona.amethyst.commons.resources.event_sync_dm_relays
import com.vitorpamplona.amethyst.commons.resources.event_sync_done_accepted
import com.vitorpamplona.amethyst.commons.resources.event_sync_done_duration
import com.vitorpamplona.amethyst.commons.resources.event_sync_done_title
import com.vitorpamplona.amethyst.commons.resources.event_sync_error_title
import com.vitorpamplona.amethyst.commons.resources.event_sync_events_sent
import com.vitorpamplona.amethyst.commons.resources.event_sync_inbox_relays
import com.vitorpamplona.amethyst.commons.resources.event_sync_incomplete_title
import com.vitorpamplona.amethyst.commons.resources.event_sync_log_new
import com.vitorpamplona.amethyst.commons.resources.event_sync_log_recv
import com.vitorpamplona.amethyst.commons.resources.event_sync_log_sent
import com.vitorpamplona.amethyst.commons.resources.event_sync_missed_relay
import com.vitorpamplona.amethyst.commons.resources.event_sync_outbox_relays
import com.vitorpamplona.amethyst.commons.resources.event_sync_relay_said
import com.vitorpamplona.amethyst.commons.resources.event_sync_relays_progress
import com.vitorpamplona.amethyst.commons.resources.event_sync_resume_body
import com.vitorpamplona.amethyst.commons.resources.event_sync_sending_to
import com.vitorpamplona.amethyst.commons.resources.event_sync_start
import com.vitorpamplona.amethyst.commons.resources.event_sync_start_over
import com.vitorpamplona.amethyst.commons.resources.event_sync_status_completed
import com.vitorpamplona.amethyst.commons.resources.event_sync_status_connecting
import com.vitorpamplona.amethyst.commons.resources.event_sync_status_downloading
import com.vitorpamplona.amethyst.commons.resources.event_sync_status_error
import com.vitorpamplona.amethyst.commons.resources.event_sync_step1
import com.vitorpamplona.amethyst.commons.resources.event_sync_step2
import com.vitorpamplona.amethyst.commons.resources.event_sync_step3
import com.vitorpamplona.amethyst.commons.resources.event_sync_stopped_title
import com.vitorpamplona.amethyst.commons.resources.event_sync_unfinished_sources
import com.vitorpamplona.amethyst.commons.resources.event_sync_what_happens_body
import com.vitorpamplona.amethyst.commons.resources.event_sync_what_happens_title
import com.vitorpamplona.amethyst.commons.resources.event_sync_wifi_warning
import com.vitorpamplona.amethyst.commons.resources.notification_summary_period_7d_description
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_failure_offline
import com.vitorpamplona.amethyst.commons.resources.relay_move_leave_hint
import com.vitorpamplona.amethyst.commons.resources.relay_move_refused_summary
import com.vitorpamplona.amethyst.commons.resources.relay_move_relay_login
import com.vitorpamplona.amethyst.commons.resources.relay_move_resume
import com.vitorpamplona.amethyst.commons.resources.relay_move_source_more
import com.vitorpamplona.amethyst.commons.ui.note.DateTimeStyle
import com.vitorpamplona.amethyst.commons.ui.note.formatDateTime
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.CardSubtitle
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.CardTitle
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.CheckupCard
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.CheckupCardShape
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.CheckupScreenPadding
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.CheckupSpinner
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.SectionLabel
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.StatusPill
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.color
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.grouped
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.MobileDataConfirmDialog
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import com.vitorpamplona.quartz.utils.TimeUtils

/** What the Relay Sync screen can ask for. [onResume] is null when there is no sync to go on with. */
@Stable
class EventSyncActions(
    val onStart: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onResume: (() -> Unit)? = null,
    val onDatesChange: (SyncDates) -> Unit = {},
)

/** How many finished relays are listed even when they had nothing, before the rest fold into "N more". */
private const val EMPTY_ROWS = 5

private val RelayIconSize = 32.dp
private val RelayRowGap = 12.dp

/**
 * The Relay Sync screen, drawn from its arguments only, so it renders headless. The top card is what
 * the sync is doing or how it ended; the one below it sets up a new sync, and is gone while one runs.
 */
@Composable
fun EventSyncContent(
    state: EventSync.SyncState,
    activity: EventSync.LiveSyncActivity,
    actions: EventSyncActions,
    relayIcon: @Composable (NormalizedRelayUrl) -> Unit,
    modifier: Modifier = Modifier,
    dates: SyncDates = SyncDates.ALL_TIME,
    isMetered: Boolean = false,
) {
    // A sync of hundreds of relays ends with most of them empty: those stay folded.
    var showAll by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = CheckupScreenPadding,
    ) {
        item(key = "status") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (state) {
                    is EventSync.SyncState.Idle -> if (actions.onResume != null) StoppedEarlierCard(isMetered, actions.onResume)
                    is EventSync.SyncState.Running -> ProgressCard(state, actions.onCancel)
                    is EventSync.SyncState.Done -> ResultCard(state, isMetered, actions.onResume)
                    is EventSync.SyncState.Error -> ErrorCard(state, isMetered, actions.onResume)
                }
                if (state !is EventSync.SyncState.Running) {
                    SetupCard(state, isMetered, dates, actions)
                }
            }
        }

        if (activity.outboxTargets.isNotEmpty() || activity.inboxTargets.isNotEmpty() || activity.dmTargets.isNotEmpty()) {
            item(key = "destinations") {
                DestinationsCard(activity, relayIcon, Modifier.padding(top = 12.dp))
            }
        }

        val running = activity.runningRelays.values.toList()
        if (running.isNotEmpty()) {
            item(key = "running-label") {
                SectionLabel(pluralStringRes(Res.plurals.event_sync_activity_log, running.size, running.size))
            }
            itemsIndexed(running, key = { _, info -> "running-${info.relay.url}" }) { index, info ->
                if (index > 0) RowDivider()
                SourceRow(info, relayIcon)
            }
        }

        val finished = activity.sortedCompletedRelays
        if (finished.isNotEmpty()) {
            // Sorted by what they had, so the empty ones are the tail.
            val useful = finished.count { it.eventsFound.value > 0 }
            val shown = if (showAll) finished else finished.take(maxOf(useful, EMPTY_ROWS))
            item(key = "finished-label") {
                SectionLabel(pluralStringRes(Res.plurals.event_sync_activity_log_finished, finished.size, finished.size))
            }
            itemsIndexed(shown, key = { _, info -> "finished-${info.relay.url}" }) { index, info ->
                if (index > 0) RowDivider()
                SourceRow(info, relayIcon, isRunning = false)
            }
            val rest = finished.size - shown.size
            if (rest > 0) {
                item(key = "finished-more") {
                    TextButton(onClick = { showAll = true }) {
                        Text(pluralStringRes(Res.plurals.relay_move_source_more, rest, grouped(rest)))
                        Icon(MaterialSymbols.ExpandMore, contentDescription = null, modifier = Modifier.padding(start = 4.dp).size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun RowDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

// -------------------------------------------------------------------------
// What the sync is doing, or how it ended
// -------------------------------------------------------------------------

/** A sync of an earlier session that did not get to its end. */
@Composable
private fun StoppedEarlierCard(
    isMetered: Boolean,
    onResume: () -> Unit,
) {
    StatusCard(
        status = CheckStatus.WARN,
        icon = MaterialSymbols.Pause,
        title = stringRes(Res.string.event_sync_stopped_title),
        lines = listOf(stringRes(Res.string.event_sync_resume_body)),
    ) {
        RunButton(stringRes(Res.string.relay_move_resume), isMetered, isPrimary = true, onResume)
    }
}

@Composable
private fun ProgressCard(
    state: EventSync.SyncState.Running,
    onCancel: () -> Unit,
) {
    val catchingUp by state.catchingUp.collectAsStateWithLifecycle()
    val completed by state.relaysCompleted.collectAsStateWithLifecycle()
    val total by state.totalRelays.collectAsStateWithLifecycle()
    val received by state.eventsReceived.collectAsStateWithLifecycle()
    val sent by state.eventsSent.collectAsStateWithLifecycle()
    val accepted by state.eventsAccepted.collectAsStateWithLifecycle()
    val relays = stringRes(Res.string.event_sync_relays_progress, completed, total)

    CheckupCard {
        CardTitle(if (catchingUp) stringRes(Res.string.event_sync_catching_up) else relays) {
            OutlinedButton(onClick = onCancel) { Text(stringRes(Res.string.event_sync_cancel)) }
        }
        val barModifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)
        if (completed > 0 && total > 0) {
            LinearProgressIndicator(progress = { (completed.toFloat() / total).coerceIn(0f, 1f) }, modifier = barModifier)
        } else {
            // With no relay through yet there is no share to show, only that it is at work.
            LinearProgressIndicator(barModifier)
        }
        if (catchingUp) Text(relays, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = stringRes(Res.string.event_sync_events_sent, grouped(accepted), grouped(sent), grouped(received)),
            style = MaterialTheme.typography.bodyMedium,
        )
        CardSubtitle(stringRes(Res.string.relay_move_leave_hint))
    }
}

@Composable
private fun ResultCard(
    state: EventSync.SyncState.Done,
    isMetered: Boolean,
    onResume: (() -> Unit)?,
) {
    val accepted = pluralStringRes(Res.plurals.event_sync_done_accepted, state.totalEventsAccepted, grouped(state.totalEventsAccepted))
    if (state.isComplete) {
        val seconds = (state.durationMs / 1000).toInt()
        StatusCard(
            status = CheckStatus.GOOD,
            icon = MaterialSymbols.Check,
            title = stringRes(Res.string.event_sync_done_title),
            lines = listOf(accepted, pluralStringRes(Res.plurals.event_sync_done_duration, seconds, seconds)),
        )
        return
    }

    val missed = state.missedTargets.sortedBy { it.url }.map { stringRes(Res.string.event_sync_missed_relay, it.displayUrl()) }
    val unfinished = state.unfinishedSources.size
    StatusCard(
        status = CheckStatus.WARN,
        icon = if (state.interrupted) MaterialSymbols.Pause else MaterialSymbols.Warning,
        title = stringRes(if (state.interrupted) Res.string.event_sync_stopped_title else Res.string.event_sync_incomplete_title),
        lines =
            listOf(if (state.isOffline) stringRes(Res.string.relay_checkup_failure_offline) else accepted) + missed +
                listOfNotNull(
                    if (unfinished > 0) pluralStringRes(Res.plurals.event_sync_unfinished_sources, unfinished, unfinished) else null,
                    if (onResume != null) stringRes(Res.string.event_sync_resume_body) else null,
                ),
    ) {
        if (onResume != null) RunButton(stringRes(Res.string.relay_move_resume), isMetered, isPrimary = true, onResume)
    }
}

@Composable
private fun ErrorCard(
    state: EventSync.SyncState.Error,
    isMetered: Boolean,
    onResume: (() -> Unit)?,
) {
    StatusCard(
        status = CheckStatus.BAD,
        icon = MaterialSymbols.Error,
        title = stringRes(Res.string.event_sync_error_title),
        lines = listOf(state.message),
    ) {
        if (onResume != null) RunButton(stringRes(Res.string.relay_move_resume), isMetered, isPrimary = true, onResume)
    }
}

/** The Checkup's hero with room for more lines and a button: a tint of [status] says how it went. */
@Composable
private fun StatusCard(
    status: CheckStatus,
    icon: MaterialSymbol,
    title: String,
    lines: List<String>,
    action: @Composable () -> Unit = {},
) {
    val color = status.color()
    Surface(shape = CheckupCardShape, color = color.copy(alpha = 0.10f), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(color.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            action()
        }
    }
}

// -------------------------------------------------------------------------
// A new sync
// -------------------------------------------------------------------------

/** What a new sync does and how far back it goes. Everything here is about the next one, never the last. */
@Composable
private fun SetupCard(
    state: EventSync.SyncState,
    isMetered: Boolean,
    dates: SyncDates,
    actions: EventSyncActions,
) {
    CheckupCard {
        if (state is EventSync.SyncState.Idle) {
            CardTitle(stringRes(Res.string.event_sync_what_happens_title))
            Text(
                text = stringRes(Res.string.event_sync_what_happens_body).trim(),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 6.dp, bottom = 8.dp),
            )
            ExplanationRow(MaterialSymbols.Public, stringRes(Res.string.event_sync_step1))
            ExplanationRow(MaterialSymbols.Notifications, stringRes(Res.string.event_sync_step2))
            ExplanationRow(MaterialSymbols.Mail, stringRes(Res.string.event_sync_step3))
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
        DatesRow(dates, actions.onDatesChange)
        if (isMetered) {
            Text(
                text = stringRes(Res.string.event_sync_wifi_warning),
                style = MaterialTheme.typography.bodyMedium,
                color = CheckStatus.WARN.color(),
                modifier = Modifier.padding(vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        val resumable = actions.onResume != null
        RunButton(
            label = stringRes(if (resumable) Res.string.event_sync_start_over else Res.string.event_sync_start),
            isMetered = isMetered,
            // Next to a Resume, or right after a sync that got everything, it is the second choice.
            isPrimary = !resumable && state !is EventSync.SyncState.Done,
            onClick = actions.onStart,
        )
    }
}

@Composable
private fun ExplanationRow(
    icon: MaterialSymbol,
    text: String,
) {
    Row(Modifier.padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

/** A full-width button that asks first on a metered connection. */
@Composable
private fun RunButton(
    label: String,
    isMetered: Boolean,
    isPrimary: Boolean,
    onClick: () -> Unit,
) {
    var asking by remember { mutableStateOf(false) }
    val run = { if (isMetered) asking = true else onClick() }

    if (isPrimary) {
        Button(onClick = run, modifier = Modifier.fillMaxWidth()) { Text(label) }
    } else {
        OutlinedButton(onClick = run, modifier = Modifier.fillMaxWidth()) { Text(label) }
    }

    if (asking) {
        MobileDataConfirmDialog(
            onConfirm = {
                asking = false
                onClick()
            },
            onDismiss = { asking = false },
        )
    }
}

/** 2023-01-01: the slider's left end, which stands for "all time". */
private const val SLIDER_START = 1_672_549_201L

/** The usual answers to "how far back", so the slider is only for the unusual ones. */
private val DATE_PRESETS =
    listOf(
        SyncDates.ALL_TIME to Res.string.event_sync_date_filter_all_time,
        SyncDates.Last(7) to Res.string.notification_summary_period_7d_description,
        SyncDates.Last(30) to Res.string.event_sync_date_filter_30_days,
        SyncDates.Last(365) to Res.string.event_sync_date_filter_12_months,
    )

/** The dates to sync, as one row; the choices open under it. */
@Composable
private fun DatesRow(
    dates: SyncDates,
    onChange: (SyncDates) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { open = !open }
                .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(MaterialSymbols.DateRange, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(stringRes(Res.string.event_sync_date_filter_title), style = MaterialTheme.typography.bodyLarge)
        Text(
            text = datesLabel(dates),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.grayText,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
        Icon(
            symbol = if (open) MaterialSymbols.ExpandLess else MaterialSymbols.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.grayText,
            modifier = Modifier.size(20.dp),
        )
    }
    AnimatedVisibility(open) { DateChoices(dates, onChange) }
}

@Composable
private fun DateChoices(
    dates: SyncDates,
    onChange: (SyncDates) -> Unit,
) {
    var isCustom by rememberSaveable { mutableStateOf(DATE_PRESETS.none { it.first == dates }) }

    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DATE_PRESETS.forEach { (preset, label) ->
                DateChip(stringRes(label), isSelected = !isCustom && preset == dates) {
                    isCustom = false
                    onChange(preset)
                }
            }
            DateChip(stringRes(Res.string.event_sync_date_filter_custom), isSelected = isCustom) {
                isCustom = true
                // The slider starts from the preset it replaces.
                onChange(dates.resolve())
            }
        }
        if (isCustom) {
            Spacer(Modifier.height(8.dp))
            DateRangeSlider(dates.resolve(), onChange)
        }
    }
}

@Composable
private fun DateChip(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
) = FilterChip(
    selected = isSelected,
    onClick = onClick,
    label = { Text(label) },
    leadingIcon =
        if (isSelected) {
            { Icon(MaterialSymbols.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        } else {
            null
        },
)

@Composable
private fun datesLabel(dates: SyncDates): String =
    DATE_PRESETS.firstOrNull { it.first == dates }?.let { stringRes(it.second) }
        ?: dates.resolve().let { rangeLabel(it.since, it.until) }

@Composable
private fun rangeLabel(
    since: Long?,
    until: Long?,
): String {
    fun day(seconds: Long) = formatDateTime(seconds * 1000, DateTimeStyle.MEDIUM, DateTimeStyle.NONE)
    return when {
        since != null && until != null -> "${day(since)} – ${day(until)}"
        since != null -> stringRes(Res.string.event_sync_date_filter_since) + " " + day(since)
        until != null -> stringRes(Res.string.event_sync_date_filter_until) + " " + day(until)
        else -> stringRes(Res.string.event_sync_date_filter_all_time)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRangeSlider(
    dates: SyncDates.Range,
    onChange: (SyncDates) -> Unit,
) {
    val now = remember { TimeUtils.now() }
    val span = (now - SLIDER_START).toFloat()

    fun position(seconds: Long) = ((seconds - SLIDER_START) / span).coerceIn(0f, 1f)

    val range =
        remember {
            RangeSliderState(
                startValue = dates.since?.let(::position) ?: 0f,
                endValue = dates.until?.let(::position) ?: 1f,
            )
        }

    Column(Modifier.padding(horizontal = 4.dp)) {
        Box(
            // Keeps the drawer and back gestures out of the drag.
            Modifier.pointerInput(Unit) { detectDragGestures { change, _ -> change.consume() } },
        ) {
            RangeSlider(
                state = range,
                onValueChange = {
                    range.startValue = it.start
                    range.endValue = it.endInclusive
                    onChange(
                        SyncDates.Range(
                            since = if (it.start <= 0.001f) null else SLIDER_START + (it.start * span).toLong(),
                            until = if (it.endInclusive >= 0.999f) null else SLIDER_START + (it.endInclusive * span).toLong(),
                        ),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                startThumb = { SliderThumb() },
                endThumb = { SliderThumb() },
                track = {
                    SliderDefaults.Track(
                        rangeSliderState = it,
                        modifier = Modifier.height(4.dp),
                        colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant),
                        drawStopIndicator = null,
                        thumbTrackGapSize = 0.dp,
                    )
                },
            )
        }
        // Under the ends of the track, which starts half a thumb in.
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(Res.string.event_sync_date_filter_all_time, Res.string.event_sync_date_filter_now).forEach {
                Text(stringRes(it), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.grayText)
            }
        }
    }
}

@Composable
private fun SliderThumb() = Box(Modifier.size(20.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))

// -------------------------------------------------------------------------
// Relays
// -------------------------------------------------------------------------

/** Where the events go: each relay once, with a line for each of the lists it is in. */
@Composable
private fun DestinationsCard(
    activity: EventSync.LiveSyncActivity,
    relayIcon: @Composable (NormalizedRelayUrl) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lists =
        listOf(
            Res.string.event_sync_outbox_relays to activity.outboxTargets,
            Res.string.event_sync_inbox_relays to activity.inboxTargets,
            Res.string.event_sync_dm_relays to activity.dmTargets,
        )
    val relays = lists.flatMap { it.second.keys }.distinct()

    CheckupCard(modifier) {
        CardTitle(stringRes(Res.string.event_sync_sending_to))
        relays.forEachIndexed { index, relay ->
            if (index > 0) RowDivider()
            key(relay) {
                val roles = lists.mapNotNull { (label, targets) -> targets[relay]?.let { label to it } }
                // Every list's entry of a relay is told the same.
                val state by roles
                    .first()
                    .second.state
                    .collectAsStateWithLifecycle()
                val refusals by roles
                    .first()
                    .second.refusals
                    .collectAsStateWithLifecycle()
                RelayRow(
                    relay = relay,
                    lines =
                        roles.map { (label, info) ->
                            val sent by info.eventsSent.collectAsStateWithLifecycle()
                            val accepted by info.eventsAccepted.collectAsStateWithLifecycle()
                            if (sent == 0) {
                                stringRes(label)
                            } else {
                                listOf(
                                    stringRes(label),
                                    stringRes(Res.string.event_sync_log_new, grouped(accepted)),
                                    stringRes(Res.string.event_sync_log_sent, grouped(sent)),
                                ).joinToString(" · ")
                            }
                        } + refusalLines(refusals),
                    relayIcon = relayIcon,
                ) {
                    when (state) {
                        CopyTargetState.RECEIVING -> {}

                        CopyTargetState.LATER -> {
                            StatusPill(stringRes(Res.string.event_sync_destination_later), CheckStatus.NOT_TESTED)
                        }

                        CopyTargetState.NOT_ANSWERING -> {
                            StatusPill(stringRes(Res.string.event_sync_destination_missed), CheckStatus.BAD)
                        }
                    }
                }
            }
        }
    }
}

/** How much the relay would not take, and what it said about it. */
@Composable
private fun refusalLines(refusals: CopyRefusals): List<String> =
    listOfNotNull(
        if (refusals.count > 0) pluralStringRes(Res.plurals.relay_move_refused_summary, refusals.count, grouped(refusals.count)) else null,
        (refusals.mainReason ?: refusals.rateLimit)?.let { stringRes(Res.string.event_sync_relay_said, it) },
    )

@Composable
private fun SourceRow(
    info: EventSync.LiveSyncActivity.SourceRelayInfo,
    relayIcon: @Composable (NormalizedRelayUrl) -> Unit,
    /** False once the sync is through with it, also when it was stopped halfway through the relay. */
    isRunning: Boolean = true,
) {
    val status by info.status.collectAsStateWithLifecycle()
    val found by info.eventsFound.collectAsStateWithLifecycle()
    val accepted by info.eventsAccepted.collectAsStateWithLifecycle()
    val readUntil by info.pageUntil.collectAsStateWithLifecycle()
    val now = status

    val line =
        when {
            now is EventSync.LiveSyncActivity.ConnectionStatus.Error && now.msg.isNotBlank() -> {
                now.msg
            }

            found > 0 -> {
                listOfNotNull(
                    stringRes(Res.string.event_sync_log_new, grouped(accepted)),
                    stringRes(Res.string.event_sync_log_recv, grouped(found)),
                    readUntil?.takeIf { now is EventSync.LiveSyncActivity.ConnectionStatus.Querying }?.let { rangeLabel(it, null) },
                ).joinToString(" · ")
            }

            !isRunning -> {
                null
            }

            now is EventSync.LiveSyncActivity.ConnectionStatus.Connecting -> {
                stringRes(Res.string.event_sync_status_connecting)
            }

            now is EventSync.LiveSyncActivity.ConnectionStatus.Querying -> {
                stringRes(Res.string.event_sync_status_downloading)
            }

            else -> {
                null
            }
        }
    val whyItStopped =
        (now as? EventSync.LiveSyncActivity.ConnectionStatus.Stopped)?.let {
            when {
                it.msg != null -> stringRes(Res.string.event_sync_relay_said, it.msg)
                it.why == EventSync.LiveSyncActivity.ConnectionStatus.Stopped.Why.LOGIN -> stringRes(Res.string.relay_move_relay_login)
                else -> null
            }
        }
    // In line with the section's label.
    RelayRow(info.relay, listOfNotNull(line, whyItStopped), relayIcon, Modifier.padding(horizontal = 4.dp)) {
        when (now) {
            is EventSync.LiveSyncActivity.ConnectionStatus.Connecting,
            is EventSync.LiveSyncActivity.ConnectionStatus.Querying,
            -> {
                if (isRunning) CheckupSpinner()
            }

            // Many relays an app has seen are long gone: that is no fault of the sync.
            is EventSync.LiveSyncActivity.ConnectionStatus.Error -> {
                StatusPill(stringRes(Res.string.event_sync_status_error), CheckStatus.NOT_TESTED)
            }

            is EventSync.LiveSyncActivity.ConnectionStatus.Stopped -> {
                val isSilent = now.why == EventSync.LiveSyncActivity.ConnectionStatus.Stopped.Why.SILENT
                StatusPill(stringRes(if (isSilent) Res.string.event_sync_destination_missed else Res.string.event_sync_status_error), CheckStatus.WARN)
            }

            is EventSync.LiveSyncActivity.ConnectionStatus.Completed -> {
                StatusPill(stringRes(Res.string.event_sync_status_completed), if (found > 0) CheckStatus.GOOD else CheckStatus.NOT_TESTED)
            }
        }
    }
}

@Composable
private fun RelayRow(
    relay: NormalizedRelayUrl,
    lines: List<String>,
    relayIcon: @Composable (NormalizedRelayUrl) -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RelayRowGap),
    ) {
        Box(Modifier.size(RelayIconSize).clip(CircleShape)) { relayIcon(relay) }
        Column(Modifier.weight(1f)) {
            // Beside the name only, so the counts under it get the whole width.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = relay.displayUrl(),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                trailing()
            }
            lines.forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
