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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.move

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayReach
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.WriteOutcome
import com.vitorpamplona.amethyst.commons.relays.move.MoveFailure
import com.vitorpamplona.amethyst.commons.relays.move.MoveSourceProgress
import com.vitorpamplona.amethyst.commons.relays.move.MoveStep
import com.vitorpamplona.amethyst.commons.relays.move.RelayMove
import com.vitorpamplona.amethyst.commons.relays.move.RelayMoveState
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_move_before_title
import com.vitorpamplona.amethyst.commons.resources.relay_move_change_destination
import com.vitorpamplona.amethyst.commons.resources.relay_move_check_accepts
import com.vitorpamplona.amethyst.commons.resources.relay_move_check_again
import com.vitorpamplona.amethyst.commons.resources.relay_move_check_offline
import com.vitorpamplona.amethyst.commons.resources.relay_move_check_ok
import com.vitorpamplona.amethyst.commons.resources.relay_move_check_online
import com.vitorpamplona.amethyst.commons.resources.relay_move_check_paid_active
import com.vitorpamplona.amethyst.commons.resources.relay_move_check_paid_unpaid
import com.vitorpamplona.amethyst.commons.resources.relay_move_check_refuses
import com.vitorpamplona.amethyst.commons.resources.relay_move_check_running
import com.vitorpamplona.amethyst.commons.resources.relay_move_check_sources
import com.vitorpamplona.amethyst.commons.resources.relay_move_check_write_unknown
import com.vitorpamplona.amethyst.commons.resources.relay_move_copy_again
import com.vitorpamplona.amethyst.commons.resources.relay_move_copy_summary
import com.vitorpamplona.amethyst.commons.resources.relay_move_copying_title
import com.vitorpamplona.amethyst.commons.resources.relay_move_done
import com.vitorpamplona.amethyst.commons.resources.relay_move_done_filled
import com.vitorpamplona.amethyst.commons.resources.relay_move_done_switched
import com.vitorpamplona.amethyst.commons.resources.relay_move_fail_list
import com.vitorpamplona.amethyst.commons.resources.relay_move_fail_no_sources
import com.vitorpamplona.amethyst.commons.resources.relay_move_fail_offline
import com.vitorpamplona.amethyst.commons.resources.relay_move_fail_refuses
import com.vitorpamplona.amethyst.commons.resources.relay_move_from
import com.vitorpamplona.amethyst.commons.resources.relay_move_from_anywhere
import com.vitorpamplona.amethyst.commons.resources.relay_move_has_everything
import com.vitorpamplona.amethyst.commons.resources.relay_move_holds_summary
import com.vitorpamplona.amethyst.commons.resources.relay_move_keep_old
import com.vitorpamplona.amethyst.commons.resources.relay_move_leave_hint
import com.vitorpamplona.amethyst.commons.resources.relay_move_looking
import com.vitorpamplona.amethyst.commons.resources.relay_move_missing
import com.vitorpamplona.amethyst.commons.resources.relay_move_negentropy
import com.vitorpamplona.amethyst.commons.resources.relay_move_pause
import com.vitorpamplona.amethyst.commons.resources.relay_move_paused_title
import com.vitorpamplona.amethyst.commons.resources.relay_move_pick_destination
import com.vitorpamplona.amethyst.commons.resources.relay_move_progress
import com.vitorpamplona.amethyst.commons.resources.relay_move_refused_summary
import com.vitorpamplona.amethyst.commons.resources.relay_move_relay_checking
import com.vitorpamplona.amethyst.commons.resources.relay_move_relay_free
import com.vitorpamplona.amethyst.commons.resources.relay_move_relay_login
import com.vitorpamplona.amethyst.commons.resources.relay_move_relay_paid
import com.vitorpamplona.amethyst.commons.resources.relay_move_remove_old
import com.vitorpamplona.amethyst.commons.resources.relay_move_resume
import com.vitorpamplona.amethyst.commons.resources.relay_move_role_dm
import com.vitorpamplona.amethyst.commons.resources.relay_move_role_inbox
import com.vitorpamplona.amethyst.commons.resources.relay_move_role_key_package
import com.vitorpamplona.amethyst.commons.resources.relay_move_role_outbox
import com.vitorpamplona.amethyst.commons.resources.relay_move_role_private
import com.vitorpamplona.amethyst.commons.resources.relay_move_roles_title
import com.vitorpamplona.amethyst.commons.resources.relay_move_source_done
import com.vitorpamplona.amethyst.commons.resources.relay_move_source_failed
import com.vitorpamplona.amethyst.commons.resources.relay_move_source_more
import com.vitorpamplona.amethyst.commons.resources.relay_move_source_more_line
import com.vitorpamplona.amethyst.commons.resources.relay_move_source_new
import com.vitorpamplona.amethyst.commons.resources.relay_move_source_page
import com.vitorpamplona.amethyst.commons.resources.relay_move_source_reading
import com.vitorpamplona.amethyst.commons.resources.relay_move_source_waiting
import com.vitorpamplona.amethyst.commons.resources.relay_move_sources_title
import com.vitorpamplona.amethyst.commons.resources.relay_move_start
import com.vitorpamplona.amethyst.commons.resources.relay_move_step_check
import com.vitorpamplona.amethyst.commons.resources.relay_move_step_copy
import com.vitorpamplona.amethyst.commons.resources.relay_move_step_plan
import com.vitorpamplona.amethyst.commons.resources.relay_move_step_switch
import com.vitorpamplona.amethyst.commons.resources.relay_move_switch
import com.vitorpamplona.amethyst.commons.resources.relay_move_switch_add
import com.vitorpamplona.amethyst.commons.resources.relay_move_switch_indexers
import com.vitorpamplona.amethyst.commons.resources.relay_move_switch_indexers_count
import com.vitorpamplona.amethyst.commons.resources.relay_move_switch_keep
import com.vitorpamplona.amethyst.commons.resources.relay_move_switch_note
import com.vitorpamplona.amethyst.commons.resources.relay_move_switch_remove
import com.vitorpamplona.amethyst.commons.resources.relay_move_switch_title
import com.vitorpamplona.amethyst.commons.resources.relay_move_to
import com.vitorpamplona.amethyst.commons.ui.layouts.FeedContentMaxWidth
import com.vitorpamplona.amethyst.commons.ui.note.DateTimeStyle
import com.vitorpamplona.amethyst.commons.ui.note.formatDateTime
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.allGoodColor
import com.vitorpamplona.amethyst.commons.ui.theme.warningColor
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import org.jetbrains.compose.resources.StringResource

/** What the Move screen can ask of [RelayMove]. */
@Stable
class RelayMoveActions(
    val onToggleRole: (RelayRole) -> Unit = {},
    val onStart: () -> Unit = {},
    val onPause: () -> Unit = {},
    val onRecheck: () -> Unit = {},
    val onChangeDestination: () -> Unit = {},
    val onRemoveOldChange: (Boolean) -> Unit = {},
    val onSwitch: () -> Unit = {},
    val onDone: () -> Unit = {},
)

/** How many source rows the copy step lists before folding the rest into "N more". */
private const val SOURCE_ROWS = 5

/**
 * The Move wizard (plan §6, mockups E1-E3), drawn from [state] only, so it renders headless.
 * [pendingFrom] is the relay being left while no destination is picked yet; [destinationPicker]
 * draws the field that picks one. [relayIcon] draws a relay's icon.
 */
@Composable
fun RelayMoveContent(
    state: RelayMoveState,
    removeOld: Boolean,
    switching: Boolean,
    indexerCount: Int,
    actions: RelayMoveActions,
    relayIcon: @Composable (NormalizedRelayUrl) -> Unit,
    modifier: Modifier = Modifier,
    pendingFrom: NormalizedRelayUrl? = null,
    destinationPicker: @Composable () -> Unit = {},
) {
    val plan = state.plan
    val fillOnly = if (plan != null) plan.from == null else pendingFrom == null
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = FeedContentMaxWidth).fillMaxSize()) {
            StepIndicator(state.step, fillOnly, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (state.step) {
                    MoveStep.PLAN -> PlanStep(pendingFrom, relayIcon, destinationPicker)
                    MoveStep.PREFLIGHT -> PreflightStep(state, actions, relayIcon)
                    MoveStep.COPYING -> CopyStep(state, actions, relayIcon)
                    MoveStep.VERIFYING, MoveStep.SWITCH, MoveStep.DONE -> VerifyStep(state, removeOld, indexerCount, actions)
                }
            }
            BottomAction(state, switching, actions, Modifier.fillMaxWidth().padding(16.dp))
        }
    }
}

@Composable
private fun StepIndicator(
    step: MoveStep,
    fillOnly: Boolean,
    modifier: Modifier = Modifier,
) {
    val current =
        when (step) {
            MoveStep.PLAN, MoveStep.PREFLIGHT -> 0
            MoveStep.COPYING -> 1
            else -> 2
        }
    val labels = listOf(Res.string.relay_move_step_plan, Res.string.relay_move_step_copy, if (fillOnly) Res.string.relay_move_step_check else Res.string.relay_move_step_switch)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { index, label ->
            Column(Modifier.weight(1f)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (index <= current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                )
                Text(
                    text = stringRes(label),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (index == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// E1: plan and preflight
// ---------------------------------------------------------------------------------------------

@Composable
private fun PlanStep(
    pendingFrom: NormalizedRelayUrl?,
    relayIcon: @Composable (NormalizedRelayUrl) -> Unit,
    destinationPicker: @Composable () -> Unit,
) {
    if (pendingFrom != null) {
        MoveCard {
            SectionLabel(Res.string.relay_move_from)
            RelayLine(pendingFrom, null, relayIcon)
        }
    }
    Text(stringRes(Res.string.relay_move_pick_destination), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    destinationPicker()
}

@Composable
private fun PreflightStep(
    state: RelayMoveState,
    actions: RelayMoveActions,
    relayIcon: @Composable (NormalizedRelayUrl) -> Unit,
) {
    val plan = state.plan ?: return
    MoveCard {
        SectionLabel(Res.string.relay_move_from)
        val from = plan.from
        if (from != null) {
            RelayLine(from, rolesLine(plan.roles), relayIcon)
        } else {
            Text(stringRes(Res.string.relay_move_from_anywhere), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp))
        }
        Icon(
            symbol = MaterialSymbols.ArrowDownward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 10.dp).size(18.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(Res.string.relay_move_to, Modifier.weight(1f))
            if (!state.checking) {
                TextButton(onClick = actions.onChangeDestination) {
                    Text(stringRes(Res.string.relay_move_change_destination))
                }
            }
        }
        RelayLine(plan.to, destinationLine(state.preflight, state.checking), relayIcon)
    }

    MoveCard {
        CardTitle(stringRes(Res.string.relay_move_before_title))
        PreflightChecks(state)
    }

    Text(stringRes(Res.string.relay_move_roles_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    RoleChips(plan.roles, enabled = !state.checking, onToggle = actions.onToggleRole)

    state.failure?.let { failure ->
        Text(
            text = failureText(failure, plan.to),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun PreflightChecks(state: RelayMoveState) {
    val plan = state.plan ?: return
    val name = plan.to.displayUrl()
    val result = state.preflight
    val connects = result?.common?.firstNotNullOfOrNull { it as? RelayCheck.Connects }
    val write = result?.common?.firstNotNullOfOrNull { (it as? RelayCheck.Write)?.takeIf { w -> !w.asStranger } }
    val info = result?.common?.firstNotNullOfOrNull { it as? RelayCheck.Info }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.checking && connects == null) {
            CheckLine(CheckStatus.RUNNING, stringRes(Res.string.relay_move_check_running, name))
        }
        connects?.let {
            val offline = it.reach == RelayReach.OFFLINE || it.reach == RelayReach.TIMEOUT || it.reach == RelayReach.BLOCKED
            if (offline) {
                CheckLine(CheckStatus.BAD, stringRes(Res.string.relay_move_check_offline, name))
            } else {
                CheckLine(CheckStatus.GOOD, stringRes(Res.string.relay_move_check_online, name), it.connectMs?.let { ms -> "$ms ms" })
            }
        }
        when {
            write == null || write.outcome == WriteOutcome.NOT_TESTED -> {
                if (!state.checking) CheckLine(CheckStatus.NOT_TESTED, stringRes(Res.string.relay_move_check_write_unknown))
            }

            write.outcome == WriteOutcome.ACCEPTED || write.outcome == WriteOutcome.RATE_LIMITED -> {
                CheckLine(if (write.outcome == WriteOutcome.ACCEPTED) CheckStatus.GOOD else CheckStatus.WARN, stringRes(Res.string.relay_move_check_accepts, name), stringRes(Res.string.relay_move_check_ok))
            }

            else -> {
                CheckLine(CheckStatus.BAD, stringRes(Res.string.relay_move_check_refuses, name), write.message)
            }
        }
        if (info?.paid == true) {
            if (write?.outcome == WriteOutcome.ACCEPTED) {
                CheckLine(CheckStatus.GOOD, stringRes(Res.string.relay_move_check_paid_active))
            } else {
                CheckLine(CheckStatus.WARN, stringRes(Res.string.relay_move_check_paid_unpaid), info.paymentsUrl)
            }
        }
        val sources = state.sources.size
        CheckLine(
            if (sources > 0) CheckStatus.GOOD else CheckStatus.BAD,
            pluralStringRes(Res.plurals.relay_move_check_sources, sources, sources),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoleChips(
    selected: Set<RelayRole>,
    enabled: Boolean,
    onToggle: (RelayRole) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RelayMove.MOVABLE_ROLES.forEach { role ->
            FilterChip(
                selected = role in selected,
                enabled = enabled,
                onClick = { onToggle(role) },
                label = { Text(stringRes(roleLabel(role))) },
            )
        }
    }
}

private fun roleLabel(role: RelayRole): StringResource =
    when (role) {
        RelayRole.INBOX -> Res.string.relay_move_role_inbox
        RelayRole.DM_INBOX -> Res.string.relay_move_role_dm
        RelayRole.PRIVATE_HOME -> Res.string.relay_move_role_private
        RelayRole.KEY_PACKAGE -> Res.string.relay_move_role_key_package
        else -> Res.string.relay_move_role_outbox
    }

@Composable
private fun rolesLine(roles: Set<RelayRole>): String =
    RelayMove.MOVABLE_ROLES
        .filter { it in roles }
        .map { stringRes(roleLabel(it)) }
        .joinToString(" · ")

@Composable
private fun destinationLine(
    result: RelayResult?,
    checking: Boolean,
): String? {
    val info = result?.common?.firstNotNullOfOrNull { it as? RelayCheck.Info }
    return when {
        info?.paid == true -> stringRes(Res.string.relay_move_relay_paid)
        info?.authRequired == true -> stringRes(Res.string.relay_move_relay_login)
        info?.info != null -> stringRes(Res.string.relay_move_relay_free)
        checking -> stringRes(Res.string.relay_move_relay_checking)
        else -> null
    }
}

@Composable
private fun failureText(
    failure: MoveFailure,
    to: NormalizedRelayUrl,
): String =
    when (failure) {
        MoveFailure.DESTINATION_REFUSES_WRITES -> stringRes(Res.string.relay_move_fail_refuses, to.displayUrl())
        MoveFailure.DESTINATION_OFFLINE -> stringRes(Res.string.relay_move_fail_offline, to.displayUrl())
        MoveFailure.NO_SOURCES -> stringRes(Res.string.relay_move_fail_no_sources)
        MoveFailure.LIST_NOT_SAVED -> stringRes(Res.string.relay_move_fail_list)
    }

// ---------------------------------------------------------------------------------------------
// E2: copying
// ---------------------------------------------------------------------------------------------

@Composable
private fun CopyStep(
    state: RelayMoveState,
    actions: RelayMoveActions,
    relayIcon: @Composable (NormalizedRelayUrl) -> Unit,
) {
    val plan = state.plan ?: return
    MoveCard {
        val name = plan.to.displayUrl()
        CardTitle(stringRes(if (state.paused) Res.string.relay_move_paused_title else Res.string.relay_move_copying_title, name))
        if (state.total > 0) {
            LinearProgressIndicator(
                progress = { (state.processed.toFloat() / state.total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            Text(
                text = stringRes(Res.string.relay_move_progress, state.processed.toString(), state.total.toString(), state.alreadyThere.toString(), state.refused.toString()),
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            if (!state.paused) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            Text(stringRes(Res.string.relay_move_looking), style = MaterialTheme.typography.bodyMedium)
        }
        state.negentropyWith?.let {
            Text(
                text = stringRes(Res.string.relay_move_negentropy, it.displayUrl()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = if (state.paused) actions.onStart else actions.onPause) {
            Icon(
                symbol = if (state.paused) MaterialSymbols.PlayArrow else MaterialSymbols.Pause,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(stringRes(if (state.paused) Res.string.relay_move_resume else Res.string.relay_move_pause))
        }
    }

    Text(stringRes(Res.string.relay_move_sources_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    MoveCard {
        val shown = state.sources.take(SOURCE_ROWS)
        shown.forEach { SourceRow(it, relayIcon) }
        val more = state.sources.size - shown.size
        if (more > 0) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        symbol = MaterialSymbols.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(pluralStringRes(Res.plurals.relay_move_source_more, more, more), style = MaterialTheme.typography.bodyMedium)
                    Text(stringRes(Res.string.relay_move_source_more_line), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    Text(
        text = stringRes(Res.string.relay_move_leave_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SourceRow(
    source: MoveSourceProgress,
    relayIcon: @Composable (NormalizedRelayUrl) -> Unit,
) {
    val line =
        when (source.status) {
            CheckStatus.RUNNING -> {
                val until = source.pageUntil
                if (until != null && source.pages > 0) {
                    stringRes(Res.string.relay_move_source_page, source.pages, formatDateTime(until * 1000, DateTimeStyle.MEDIUM, DateTimeStyle.NONE))
                } else {
                    stringRes(Res.string.relay_move_source_reading)
                }
            }

            CheckStatus.GOOD -> {
                pluralStringRes(Res.plurals.relay_move_source_new, source.newEvents, source.newEvents)
            }

            CheckStatus.BAD -> {
                stringRes(Res.string.relay_move_source_failed)
            }

            else -> {
                stringRes(Res.string.relay_move_source_waiting)
            }
        }
    RelayLine(source.relay, line, relayIcon) {
        when (source.status) {
            CheckStatus.RUNNING -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            CheckStatus.GOOD -> Pill(stringRes(Res.string.relay_move_source_done), CheckStatus.GOOD)
            CheckStatus.BAD -> Pill(stringRes(Res.string.relay_move_source_failed), CheckStatus.BAD)
            else -> Pill(stringRes(Res.string.relay_move_source_waiting), CheckStatus.NOT_TESTED)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// E3: verify and switch
// ---------------------------------------------------------------------------------------------

@Composable
private fun VerifyStep(
    state: RelayMoveState,
    removeOld: Boolean,
    indexerCount: Int,
    actions: RelayMoveActions,
) {
    val plan = state.plan ?: return
    val name = plan.to.displayUrl()
    val holds =
        state.verify
            ?.perRole
            ?.values
            ?.mapNotNull { it.holds }
            .orEmpty()
    val missing = holds.sumOf { it.missing }
    val verifying = state.step == MoveStep.VERIFYING
    val good = missing == 0 && state.refused == 0

    MoveCard(
        container =
            when {
                verifying -> MaterialTheme.colorScheme.surfaceVariant
                good -> MaterialTheme.colorScheme.allGoodColor.copy(alpha = 0.12f)
                else -> MaterialTheme.colorScheme.warningColor.copy(alpha = 0.14f)
            },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                if (verifying) {
                    CircularProgressIndicator(Modifier.size(32.dp))
                } else {
                    Icon(
                        symbol = if (good) MaterialSymbols.CheckCircle else MaterialSymbols.Warning,
                        contentDescription = null,
                        tint = if (good) MaterialTheme.colorScheme.allGoodColor else MaterialTheme.colorScheme.warningColor,
                        modifier = Modifier.size(40.dp),
                    )
                }
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    text =
                        when {
                            verifying -> stringRes(Res.string.relay_move_check_running, name)
                            missing > 0 -> pluralStringRes(Res.plurals.relay_move_missing, missing, name, missing)
                            else -> stringRes(Res.string.relay_move_has_everything, name)
                        },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                val found = holds.sumOf { it.found }
                val expected = holds.sumOf { it.expected }
                Text(
                    text =
                        if (holds.isNotEmpty()) {
                            stringRes(Res.string.relay_move_holds_summary, found.toString(), expected.toString())
                        } else {
                            stringRes(Res.string.relay_move_copy_summary, state.copied.toString(), state.alreadyThere.toString())
                        },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.refused > 0) {
                    Text(
                        text = pluralStringRes(Res.plurals.relay_move_refused_summary, state.refused, state.refused),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        if (!verifying && !good) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = actions.onStart) { Text(stringRes(Res.string.relay_move_copy_again)) }
        }
    }

    when {
        state.step == MoveStep.DONE -> {
            Text(
                text =
                    if (plan.from != null) {
                        stringRes(Res.string.relay_move_done_switched, name)
                    } else {
                        stringRes(Res.string.relay_move_done_filled, name)
                    },
                style = MaterialTheme.typography.bodyLarge,
            )
        }

        plan.from != null -> {
            SwitchSummary(state, removeOld, indexerCount, actions)
        }
    }
}

@Composable
private fun SwitchSummary(
    state: RelayMoveState,
    removeOld: Boolean,
    indexerCount: Int,
    actions: RelayMoveActions,
) {
    val plan = state.plan ?: return
    val from = plan.from ?: return
    MoveCard {
        CardTitle(stringRes(Res.string.relay_move_switch_title))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CheckLine(CheckStatus.GOOD, stringRes(Res.string.relay_move_switch_add, plan.to.displayUrl()))
            if (removeOld) {
                CheckLine(CheckStatus.WARN, stringRes(Res.string.relay_move_switch_remove, from.displayUrl()))
            } else {
                CheckLine(CheckStatus.NOT_TESTED, stringRes(Res.string.relay_move_switch_keep, from.displayUrl()))
            }
            CheckLine(
                CheckStatus.GOOD,
                stringRes(Res.string.relay_move_switch_indexers),
                if (indexerCount > 0) pluralStringRes(Res.plurals.relay_move_switch_indexers_count, indexerCount, indexerCount) else null,
            )
        }
        Text(
            text = stringRes(Res.string.relay_move_switch_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = removeOld, onClick = { actions.onRemoveOldChange(true) }, label = { Text(stringRes(Res.string.relay_move_remove_old)) })
        FilterChip(selected = !removeOld, onClick = { actions.onRemoveOldChange(false) }, label = { Text(stringRes(Res.string.relay_move_keep_old)) })
    }
    if (state.failure == MoveFailure.LIST_NOT_SAVED) {
        Text(stringRes(Res.string.relay_move_fail_list), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun BottomAction(
    state: RelayMoveState,
    switching: Boolean,
    actions: RelayMoveActions,
    modifier: Modifier = Modifier,
) {
    when (state.step) {
        MoveStep.PREFLIGHT -> {
            Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.failure != null && !state.checking) {
                    OutlinedButton(onClick = actions.onRecheck, modifier = Modifier.fillMaxWidth()) {
                        Text(stringRes(Res.string.relay_move_check_again))
                    }
                }
                Button(onClick = actions.onStart, enabled = state.canStartCopy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringRes(Res.string.relay_move_start))
                }
            }
        }

        MoveStep.SWITCH -> {
            Button(onClick = actions.onSwitch, enabled = !switching, modifier = modifier) {
                if (switching) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Text(stringRes(Res.string.relay_move_switch))
                }
            }
        }

        MoveStep.DONE -> {
            Button(onClick = actions.onDone, modifier = modifier) { Text(stringRes(Res.string.relay_move_done)) }
        }

        MoveStep.PLAN, MoveStep.COPYING, MoveStep.VERIFYING -> {}
    }
}

// ---------------------------------------------------------------------------------------------
// Pieces
// ---------------------------------------------------------------------------------------------

@Composable
private fun MoveCard(
    container: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Column(Modifier.padding(14.dp)) { content() }
    }
}

@Composable
private fun CardTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
private fun SectionLabel(
    label: StringResource,
    modifier: Modifier = Modifier,
) {
    Text(
        text = stringRes(label),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
private fun RelayLine(
    relay: NormalizedRelayUrl,
    line: String?,
    relayIcon: @Composable (NormalizedRelayUrl) -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Box(Modifier.size(32.dp).clip(CircleShape), contentAlignment = Alignment.Center) { relayIcon(relay) }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(relay.displayUrl(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (line != null) {
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing()
    }
}

@Composable
private fun statusColor(status: CheckStatus): Color =
    when (status) {
        CheckStatus.GOOD -> MaterialTheme.colorScheme.allGoodColor
        CheckStatus.WARN -> MaterialTheme.colorScheme.warningColor
        CheckStatus.BAD -> MaterialTheme.colorScheme.error
        CheckStatus.RUNNING -> MaterialTheme.colorScheme.primary
        CheckStatus.NOT_TESTED -> MaterialTheme.colorScheme.outline
    }

@Composable
private fun CheckLine(
    status: CheckStatus,
    text: String,
    value: String? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (status == CheckStatus.RUNNING) {
            CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp)
        } else {
            Box(Modifier.size(10.dp).clip(CircleShape).background(statusColor(status)))
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
        if (value != null) {
            Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp))
        }
    }
}

@Composable
private fun Pill(
    text: String,
    status: CheckStatus,
) {
    val color = statusColor(status)
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        modifier =
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(color.copy(alpha = 0.14f))
                .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}
