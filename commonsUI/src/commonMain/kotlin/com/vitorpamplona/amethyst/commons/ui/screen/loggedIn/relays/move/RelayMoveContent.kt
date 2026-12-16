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
import androidx.compose.foundation.border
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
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
import com.vitorpamplona.amethyst.commons.resources.relay_monitor_ms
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
import com.vitorpamplona.amethyst.commons.resources.relay_move_events_already
import com.vitorpamplona.amethyst.commons.resources.relay_move_events_estimate
import com.vitorpamplona.amethyst.commons.resources.relay_move_fail_list
import com.vitorpamplona.amethyst.commons.resources.relay_move_fail_no_sources
import com.vitorpamplona.amethyst.commons.resources.relay_move_fail_offline
import com.vitorpamplona.amethyst.commons.resources.relay_move_fail_refuses
import com.vitorpamplona.amethyst.commons.resources.relay_move_from
import com.vitorpamplona.amethyst.commons.resources.relay_move_from_anywhere
import com.vitorpamplona.amethyst.commons.resources.relay_move_has_everything
import com.vitorpamplona.amethyst.commons.resources.relay_move_holds_summary
import com.vitorpamplona.amethyst.commons.resources.relay_move_keep_old
import com.vitorpamplona.amethyst.commons.resources.relay_move_keep_old_hint
import com.vitorpamplona.amethyst.commons.resources.relay_move_leave_hint
import com.vitorpamplona.amethyst.commons.resources.relay_move_looking
import com.vitorpamplona.amethyst.commons.resources.relay_move_missing
import com.vitorpamplona.amethyst.commons.resources.relay_move_negentropy
import com.vitorpamplona.amethyst.commons.resources.relay_move_pause
import com.vitorpamplona.amethyst.commons.resources.relay_move_paused_title
import com.vitorpamplona.amethyst.commons.resources.relay_move_pick_destination
import com.vitorpamplona.amethyst.commons.resources.relay_move_progress_detail
import com.vitorpamplona.amethyst.commons.resources.relay_move_refused_summary
import com.vitorpamplona.amethyst.commons.resources.relay_move_relay_checking
import com.vitorpamplona.amethyst.commons.resources.relay_move_relay_free
import com.vitorpamplona.amethyst.commons.resources.relay_move_relay_login
import com.vitorpamplona.amethyst.commons.resources.relay_move_relay_paid
import com.vitorpamplona.amethyst.commons.resources.relay_move_remove_old
import com.vitorpamplona.amethyst.commons.resources.relay_move_remove_old_hint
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
import com.vitorpamplona.amethyst.commons.ui.note.DateTimeStyle
import com.vitorpamplona.amethyst.commons.ui.note.formatDateTime
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.CardSubtitle
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.CardTitle
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.CheckLine
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.CheckupCard
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.CheckupHero
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.SecondaryFix
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.StatusPill
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.color
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.grouped
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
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

/** A wizard reads best as one narrow column, its button included, even on a wide window. */
private val MoveContentMaxWidth = 640.dp

/** The relay icon's size in a row; the From → To arrow centers on it. */
private val RelayIconSize = 32.dp
private val RelayRowGap = 12.dp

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
        Column(Modifier.widthIn(max = MoveContentMaxWidth).fillMaxSize()) {
            StepIndicator(state.step, fillOnly, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            // fill = false: the button follows the content when it is short, and stays pinned at
            // the bottom once the content has to scroll.
            Column(
                modifier =
                    Modifier
                        .weight(1f, fill = false)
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
    // Numbered steps on one track: a done step turns into a check, the current one is filled.
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.outlineVariant
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        labels.forEachIndexed { index, label ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(28.dp), contentAlignment = Alignment.Center) {
                    // The track runs behind the circles, to the neighbours on each side.
                    Row(Modifier.fillMaxWidth()) {
                        Box(
                            Modifier.weight(1f).height(2.dp).background(
                                if (index == 0) {
                                    Color.Transparent
                                } else if (index <= current) {
                                    primary
                                } else {
                                    track
                                },
                            ),
                        )
                        Box(
                            Modifier.weight(1f).height(2.dp).background(
                                if (index == labels.lastIndex) {
                                    Color.Transparent
                                } else if (index < current) {
                                    primary
                                } else {
                                    track
                                },
                            ),
                        )
                    }
                    val done = index < current
                    val here = index == current
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(if (done || here) primary else MaterialTheme.colorScheme.surface)
                            .border(2.dp, if (done || here) primary else track, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (done) {
                            Icon(MaterialSymbols.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                        } else {
                            Text(
                                text = (index + 1).toString(),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (here) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Text(
                    text = stringRes(label),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (index == current) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (index == current) FontWeight.SemiBold else null,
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
        CheckupCard {
            FieldLabel(Res.string.relay_move_from)
            RelayLine(pendingFrom, null, relayIcon)
        }
    }
    CheckupCard {
        CardTitle(stringRes(Res.string.relay_move_pick_destination))
        Spacer(Modifier.height(8.dp))
        destinationPicker()
    }
}

@Composable
private fun PreflightStep(
    state: RelayMoveState,
    actions: RelayMoveActions,
    relayIcon: @Composable (NormalizedRelayUrl) -> Unit,
) {
    val plan = state.plan ?: return
    CheckupCard {
        FieldLabel(Res.string.relay_move_from)
        val from = plan.from
        if (from != null) {
            RelayLine(from, rolesLine(plan.roles), relayIcon)
        } else {
            Text(stringRes(Res.string.relay_move_from_anywhere), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 6.dp))
        }
        // Centered on the relay icons above and below it, so From and To read as one path.
        Box(Modifier.width(RelayIconSize).padding(bottom = 6.dp), contentAlignment = Alignment.Center) {
            Icon(
                symbol = MaterialSymbols.ArrowDownward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        FieldLabel(Res.string.relay_move_to)
        RelayLine(plan.to, destinationLine(state.preflight, state.checking), relayIcon) {
            if (!state.checking) {
                TextButton(onClick = actions.onChangeDestination) {
                    Text(stringRes(Res.string.relay_move_change_destination))
                }
            }
        }
    }

    CheckupCard {
        CardTitle(stringRes(Res.string.relay_move_before_title))
        Spacer(Modifier.height(6.dp))
        PreflightChecks(state)
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
        CopyEstimate(state)
        state.failure?.let { failure ->
            Text(
                text = failureText(failure, plan.to),
                style = MaterialTheme.typography.bodyMedium,
                color = CheckStatus.BAD.color(),
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }

    CheckupCard {
        CardTitle(stringRes(Res.string.relay_move_roles_title))
        Spacer(Modifier.height(6.dp))
        RoleChips(plan.roles, state.preflight, enabled = !state.checking, onToggle = actions.onToggleRole)
    }
}

/** The destination's checks: each one a [CheckLine] with the dot of how it went. */
@Composable
private fun PreflightChecks(state: RelayMoveState) {
    val plan = state.plan ?: return
    val name = plan.to.displayUrl()
    val result = state.preflight
    val connects = result?.common?.firstNotNullOfOrNull { it as? RelayCheck.Connects }
    val write = result?.common?.firstNotNullOfOrNull { (it as? RelayCheck.Write)?.takeIf { w -> !w.asStranger } }
    val info = result?.common?.firstNotNullOfOrNull { it as? RelayCheck.Info }

    if (state.checking && connects == null) {
        CheckLine(CheckStatus.RUNNING, stringRes(Res.string.relay_move_check_running, name), null)
    }
    connects?.let {
        val offline = it.reach == RelayReach.OFFLINE || it.reach == RelayReach.TIMEOUT || it.reach == RelayReach.BLOCKED
        if (offline) {
            CheckLine(CheckStatus.BAD, stringRes(Res.string.relay_move_check_offline, name), null)
        } else {
            CheckLine(CheckStatus.GOOD, stringRes(Res.string.relay_move_check_online, name), it.connectMs?.let { ms -> stringRes(Res.string.relay_monitor_ms, ms) })
        }
    }
    when {
        write == null || write.outcome == WriteOutcome.NOT_TESTED -> {
            if (!state.checking) CheckLine(CheckStatus.NOT_TESTED, stringRes(Res.string.relay_move_check_write_unknown), null)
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
            CheckLine(CheckStatus.GOOD, stringRes(Res.string.relay_move_check_paid_active), null)
        } else {
            CheckLine(CheckStatus.WARN, stringRes(Res.string.relay_move_check_paid_unpaid), info.paymentsUrl)
        }
    }
}

/**
 * Where the copy will read from and, once the preflight has compared the destination with the
 * user's other relays, about how much it will add. Information, not a check, so no dot.
 */
@Composable
private fun CopyEstimate(state: RelayMoveState) {
    val plan = state.plan ?: return
    val sources = state.sources.size
    if (sources > 0) {
        Text(
            text = pluralStringRes(Res.plurals.relay_move_check_sources, sources, grouped(sources)),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    val holds =
        plan.roles.mapNotNull {
            state.preflight
                ?.perRole
                ?.get(it)
                ?.holds
        }
    if (holds.isNotEmpty()) {
        val missing = holds.sumOf { it.missing }
        Text(
            text =
                if (missing > 0) {
                    pluralStringRes(Res.plurals.relay_move_events_estimate, missing, grouped(missing))
                } else {
                    stringRes(Res.string.relay_move_events_already, plan.to.displayUrl())
                },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.grayText,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoleChips(
    selected: Set<RelayRole>,
    preflight: RelayResult?,
    enabled: Boolean,
    onToggle: (RelayRole) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RelayMove.MOVABLE_ROLES.forEach { role ->
            val isSelected = role in selected
            // The user's events of this role on their other relays, once the preflight counted them.
            val count =
                preflight
                    ?.perRole
                    ?.get(role)
                    ?.holds
                    ?.expected
            FilterChip(
                selected = isSelected,
                enabled = enabled,
                onClick = { onToggle(role) },
                label = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringRes(roleLabel(role)))
                        if (count != null) {
                            Text(
                                text = grouped(count),
                                color = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f) else MaterialTheme.colorScheme.grayText,
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                    }
                },
                leadingIcon =
                    if (isSelected) {
                        { Icon(MaterialSymbols.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                    } else {
                        null
                    },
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
    CheckupCard {
        val name = plan.to.displayUrl()
        CardTitle(stringRes(if (state.paused) Res.string.relay_move_paused_title else Res.string.relay_move_copying_title, name)) {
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
        if (state.total > 0) {
            LinearProgressIndicator(
                progress = { (state.processed.toFloat() / state.total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            )
            Text(
                text = stringRes(Res.string.relay_move_holds_summary, grouped(state.processed), grouped(state.total)),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            CardSubtitle(
                text = stringRes(Res.string.relay_move_progress_detail, grouped(state.alreadyThere), grouped(state.refused)),
                status = if (state.refused > 0) CheckStatus.WARN else null,
            )
        } else {
            if (!state.paused) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 10.dp))
            Text(stringRes(Res.string.relay_move_looking), style = MaterialTheme.typography.bodyMedium)
        }
        state.negentropyWith?.let {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Icon(MaterialSymbols.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Text(
                    text = stringRes(Res.string.relay_move_negentropy, it.displayUrl()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.grayText,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
    }

    CheckupCard {
        CardTitle(stringRes(Res.string.relay_move_sources_title))
        // MoveCopyTracker orders them: at work, then those that gave something, failed, waiting.
        // The waiting crowd folds into "N more".
        val shown = state.sources.take(SOURCE_ROWS)
        shown.forEach { SourceRow(it, relayIcon) }
        val more = state.sources.size - shown.size
        if (more > 0) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RelayRowGap),
                modifier = Modifier.padding(vertical = 6.dp),
            ) {
                Box(
                    Modifier.size(RelayIconSize).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        symbol = MaterialSymbols.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(pluralStringRes(Res.plurals.relay_move_source_more, more, grouped(more)), style = MaterialTheme.typography.bodyLarge)
                    Text(stringRes(Res.string.relay_move_source_more_line), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
                }
            }
        }
    }

    Text(
        text = stringRes(Res.string.relay_move_leave_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.grayText,
        modifier = Modifier.padding(horizontal = 4.dp),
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

            CheckStatus.GOOD, CheckStatus.WARN -> {
                pluralStringRes(Res.plurals.relay_move_source_new, source.newEvents, grouped(source.newEvents))
            }

            CheckStatus.BAD, CheckStatus.NOT_TESTED -> {
                null
            }
        }
    RelayLine(source.relay, line, relayIcon) {
        when (source.status) {
            CheckStatus.RUNNING -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            CheckStatus.GOOD, CheckStatus.WARN -> StatusPill(stringRes(Res.string.relay_move_source_done), CheckStatus.GOOD)
            CheckStatus.BAD -> StatusPill(stringRes(Res.string.relay_move_source_failed), CheckStatus.BAD)
            CheckStatus.NOT_TESTED -> StatusPill(stringRes(Res.string.relay_move_source_waiting), CheckStatus.NOT_TESTED)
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
    val status =
        when {
            verifying -> CheckStatus.RUNNING
            good -> CheckStatus.GOOD
            else -> CheckStatus.WARN
        }

    CheckupHero(
        status = status,
        title =
            when {
                verifying -> stringRes(Res.string.relay_move_check_running, name)
                missing > 0 -> pluralStringRes(Res.plurals.relay_move_missing, missing, name, grouped(missing))
                else -> stringRes(Res.string.relay_move_has_everything, name)
            },
        subtitle =
            if (holds.isNotEmpty()) {
                stringRes(Res.string.relay_move_holds_summary, grouped(holds.sumOf { it.found }), grouped(holds.sumOf { it.expected }))
            } else {
                stringRes(Res.string.relay_move_copy_summary, grouped(state.copied), grouped(state.alreadyThere))
            },
    ) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            if (verifying) {
                CircularProgressIndicator(Modifier.size(32.dp))
            } else {
                Icon(
                    symbol = if (good) MaterialSymbols.CheckCircle else MaterialSymbols.Warning,
                    contentDescription = null,
                    tint = status.color(),
                    modifier = Modifier.size(40.dp),
                )
            }
        }
    }

    // What went wrong and the one thing to do about it, under the banner rather than inside it.
    if (!verifying && !good) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        ) {
            Box(Modifier.weight(1f)) {
                if (state.refused > 0) {
                    CardSubtitle(pluralStringRes(Res.plurals.relay_move_refused_summary, state.refused, grouped(state.refused)), status = CheckStatus.BAD)
                }
            }
            SecondaryFix(stringRes(Res.string.relay_move_copy_again), actions.onStart)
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
                modifier = Modifier.padding(horizontal = 4.dp),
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
    CheckupCard {
        CardTitle(stringRes(Res.string.relay_move_switch_title))
        Spacer(Modifier.height(4.dp))
        ChangeLine(MaterialSymbols.Add, CheckStatus.GOOD.color(), stringRes(Res.string.relay_move_switch_add, plan.to.displayUrl()))
        if (removeOld) {
            ChangeLine(MaterialSymbols.Remove, MaterialTheme.colorScheme.onSurfaceVariant, stringRes(Res.string.relay_move_switch_remove, from.displayUrl()))
        } else {
            ChangeLine(MaterialSymbols.Check, MaterialTheme.colorScheme.onSurfaceVariant, stringRes(Res.string.relay_move_switch_keep, from.displayUrl()))
        }
        ChangeLine(
            MaterialSymbols.Public,
            MaterialTheme.colorScheme.onSurfaceVariant,
            stringRes(Res.string.relay_move_switch_indexers),
            if (indexerCount > 0) pluralStringRes(Res.plurals.relay_move_switch_indexers_count, indexerCount, grouped(indexerCount)) else null,
        )
        Text(
            text = stringRes(Res.string.relay_move_switch_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.grayText,
            modifier = Modifier.padding(top = 6.dp),
        )
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Column(Modifier.selectableGroup()) {
            OldRelayChoice(
                selected = removeOld,
                title = stringRes(Res.string.relay_move_remove_old),
                hint = stringRes(Res.string.relay_move_remove_old_hint, from.displayUrl()),
                onSelect = { actions.onRemoveOldChange(true) },
            )
            OldRelayChoice(
                selected = !removeOld,
                title = stringRes(Res.string.relay_move_keep_old),
                hint = stringRes(Res.string.relay_move_keep_old_hint, from.displayUrl()),
                onSelect = { actions.onRemoveOldChange(false) },
            )
        }
    }
    if (state.failure == MoveFailure.LIST_NOT_SAVED) {
        Text(
            text = stringRes(Res.string.relay_move_fail_list),
            style = MaterialTheme.typography.bodyMedium,
            color = CheckStatus.BAD.color(),
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** One change the switch makes, marked add, remove or keep: never a status dot. */
@Composable
private fun ChangeLine(
    symbol: MaterialSymbol,
    tint: Color,
    text: String,
    value: String? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Icon(symbol, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (value != null) {
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.grayText, maxLines = 1)
        }
    }
}

/** A radio row for what happens to the old relay, with what that choice does under it. */
@Composable
private fun OldRelayChoice(
    selected: Boolean,
    title: String,
    hint: String,
    onSelect: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
                .padding(vertical = 6.dp),
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(start = 2.dp, top = 2.dp, end = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
        }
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

/** "From" or "To", over its relay. */
@Composable
private fun FieldLabel(label: StringResource) {
    Text(
        text = stringRes(label),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.grayText,
    )
}

@Composable
private fun RelayLine(
    relay: NormalizedRelayUrl,
    line: String?,
    relayIcon: @Composable (NormalizedRelayUrl) -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RelayRowGap),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Box(Modifier.size(RelayIconSize).clip(CircleShape), contentAlignment = Alignment.Center) { relayIcon(relay) }
        Column(Modifier.weight(1f)) {
            Text(relay.displayUrl(), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (line != null) {
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing()
    }
}
