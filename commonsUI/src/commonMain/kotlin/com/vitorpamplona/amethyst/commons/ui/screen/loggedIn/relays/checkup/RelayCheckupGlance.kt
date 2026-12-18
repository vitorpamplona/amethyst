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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.RoleCountAdvice
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_all_healthy
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_checking
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_done_count
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_dot_checking
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_dot_description
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_kept
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_not_checked
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_phase_waiting
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalScreenLayout
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import kotlinx.coroutines.launch

/*
 * The Checkup at a glance: the map of every list as a row of dots (one per relay, dashed circles
 * for the room left up to the ideal count) while a run goes, and the finish when everything works.
 */

/**
 * Every relay checked passed: a check that springs in, and how many relays that is. A stopped or
 * capped run says how many it never got to instead of calling them healthy.
 */
@Composable
internal fun AllHealthyHero(state: RelayCheckupState) {
    val notChecked = remember(state.relays) { state.relaysNotChecked() }
    val total = state.relays.size - notChecked
    val wide = LocalScreenLayout.current.isLargeScreen
    val lists = remember(state.roles) { state.roles.filter { it.relays.isNotEmpty() }.map { it.role } }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(CheckupCardShape)
            .background(heroBrush(CheckStatus.GOOD)),
    ) {
        val text: @Composable (Alignment.Horizontal, TextAlign) -> Unit = { align, textAlign ->
            Column(horizontalAlignment = align) {
                Text(
                    text = pluralStringRes(Res.plurals.relay_checkup_all_healthy, total, total),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = textAlign,
                )
                if (notChecked > 0) {
                    Text(
                        text = pluralStringRes(Res.plurals.relay_checkup_not_checked, notChecked, notChecked),
                        style = MaterialTheme.typography.bodyMedium,
                        color = CheckStatus.WARN.color(),
                        textAlign = textAlign,
                    )
                }
                checkedAgo(state.finishedAt)?.let {
                    Text(
                        text = it.replaceFirstChar { c -> c.uppercaseChar() },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.grayText,
                        textAlign = textAlign,
                    )
                }
                if (lists.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    // Every list that passed, as a row of green badges.
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        lists.forEach { RoleIconBadge(it, CheckStatus.GOOD, size = 28.dp) }
                    }
                }
            }
        }
        if (wide) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                HealthyMedallion(state.finishedAt, size = 72.dp)
                text(Alignment.Start, TextAlign.Start)
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HealthyMedallion(state.finishedAt, size = 88.dp)
                Spacer(Modifier.height(16.dp))
                text(Alignment.CenterHorizontally, TextAlign.Center)
            }
        }
    }
}

/**
 * The check mark that springs in, with two rings rippling out from it once per report (not each
 * time the card scrolls back into view).
 */
@Composable
private fun HealthyMedallion(
    finishedAt: Long?,
    size: Dp,
) {
    val color = CheckStatus.GOOD.color()
    val pop = remember(finishedAt) { Animatable(0.6f) }
    val ripple = remember(finishedAt) { Animatable(0f) }
    LaunchedEffect(finishedAt) {
        launch { pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)) }
        ripple.animateTo(1f, tween(1400, easing = LinearOutSlowInEasing))
    }
    Box(
        modifier =
            Modifier
                .size(size)
                .drawBehind {
                    val base = this.size.minDimension / 2
                    // Two waves, the second trailing the first.
                    listOf(0f, 0.35f).forEach { lag ->
                        val t = ((ripple.value - lag) / (1f - lag)).coerceIn(0f, 1f)
                        if (t in 0.001f..0.999f) {
                            drawCircle(color.copy(alpha = 0.35f * (1f - t)), radius = base * (1f + 0.6f * t), style = Stroke(2.dp.toPx()))
                        }
                    }
                }.graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                }.clip(CircleShape)
                .background(color.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(size * 0.73f).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            Icon(MaterialSymbols.Check, contentDescription = null, tint = MaterialTheme.colorScheme.surface, modifier = Modifier.size(size * 0.45f))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The map: one row per list, one dot per relay
// ---------------------------------------------------------------------------------------------

/** One list on the map: its relays, and how many empty slots are left up to the ideal count. */
internal data class GlanceRow(
    val role: RelayRole,
    val relays: List<RelayResult>,
    val emptySlots: Int,
)

/** The lists the map shows, in the Checkup's order: every role with relays, and empty roles the advice flags. */
internal fun RelayCheckupState.glanceRows(): List<GlanceRow> {
    val byRole = roles.associateBy { it.role }
    return RelayRole.CHECKUP_ORDER.mapNotNull { role ->
        val members = relays.values.filter { role in it.roles || role in it.perRole.keys }
        val summary = byRole[role]
        if (members.isEmpty() && summary?.advice != RoleCountAdvice.EMPTY) return@mapNotNull null
        // Room left in the list, up to its ideal: a relay that fails shows in its own colour and
        // asks to be replaced, it does not open another slot.
        val slots = ((role.idealCount ?: 0) - members.size).coerceAtLeast(0)
        GlanceRow(role, members, slots)
    }
}

/** How a relay's dot looks in one role: still waiting, being checked, or its verdict there. */
internal fun RelayCheckupState.dotStatus(
    result: RelayResult,
    role: RelayRole,
): CheckStatus = dotStatus(result, role, isSnoozed(result.relay, role), checking = isChecking(role))

/** True when the running (or last) run checks [role]; a list outside it keeps its last verdicts. */
internal fun RelayCheckupState.isChecking(role: RelayRole) = scope.isEmpty() || role in scope

/** A verdict's dot: an offline relay is gray (it may be the network), not red. */
internal fun RelayVerdict.dotStatus(): CheckStatus = if (this == RelayVerdict.OFFLINE) CheckStatus.NOT_TESTED else status

internal fun dotStatus(
    result: RelayResult,
    role: RelayRole,
    snoozed: Boolean,
    checking: Boolean = true,
): CheckStatus =
    when {
        // A relay checked for another list still shows this list's last verdict.
        !checking && result.perRole[role] != null && snoozed -> {
            CheckStatus.NOT_TESTED
        }

        !checking && result.perRole[role] != null -> {
            result.perRole
                .getValue(role)
                .verdict
                .dotStatus()
        }

        result.phase == RelayCheckPhase.WAITING -> {
            CheckStatus.NOT_TESTED
        }

        result.phase != RelayCheckPhase.DONE -> {
            CheckStatus.RUNNING
        }

        snoozed -> {
            CheckStatus.NOT_TESTED
        }

        else -> {
            result.perRole[role]?.verdict?.dotStatus() ?: CheckStatus.NOT_TESTED
        }
    }

/** The map's rows, without a card around them, so the running view can put them under its progress bar. */
@Composable
internal fun RelayGlanceRows(
    state: RelayCheckupState,
    onOpen: (NormalizedRelayUrl) -> Unit,
) {
    val rows = remember(state.relays, state.roles) { state.glanceRows() }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEach { row -> GlanceRoleRow(row, state, onOpen) }
    }
}

private val GlanceLabelWidth = 124.dp
private val DotSize = 16.dp
private val DotTouch = 30.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlanceRoleRow(
    row: GlanceRow,
    state: RelayCheckupState,
    onOpen: (NormalizedRelayUrl) -> Unit,
) {
    val status = state.roles.firstOrNull { it.role == row.role }?.status ?: CheckStatus.NOT_TESTED
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(GlanceLabelWidth), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoleIconBadge(row.role, status, size = 24.dp)
            Text(
                text = stringRes(row.role.shortRes()),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        FlowRow(Modifier.weight(1f)) {
            row.relays.forEach { result ->
                key(result.relay) {
                    GlanceRelayDot(result, row.role, state.isSnoozed(result.relay, row.role), state.isChecking(row.role), onOpen)
                }
            }
            repeat(row.emptySlots) { EmptySlotDot() }
        }
    }
}

/** One relay's dot in one list. Takes only that relay's result, so a publish recomposes only the dots that changed. */
@Composable
private fun GlanceRelayDot(
    result: RelayResult,
    role: RelayRole,
    snoozed: Boolean,
    checking: Boolean,
    onOpen: (NormalizedRelayUrl) -> Unit,
) {
    val status = dotStatus(result, role, snoozed, checking)
    val verdict = result.perRole[role]?.verdict
    val kept = !checking && verdict != null
    val label =
        when {
            !kept && result.phase == RelayCheckPhase.WAITING -> stringRes(Res.string.relay_checkup_phase_waiting)
            verdict == null || (!kept && status == CheckStatus.RUNNING) -> stringRes(Res.string.relay_checkup_dot_checking)
            snoozed -> stringRes(verdict.labelRes()) + " · " + stringRes(Res.string.relay_checkup_kept)
            else -> stringRes(verdict.labelRes())
        }
    GlanceDot(
        status = status,
        pending = !kept && result.phase == RelayCheckPhase.WAITING,
        description = stringRes(Res.string.relay_checkup_dot_description, result.relay.displayUrl(), label),
        onClick = { onOpen(result.relay) },
    )
}

/**
 * One relay's dot. A finished relay fills with its verdict's colour and pops; one being checked
 * breathes; one waiting is an outline.
 */
@Composable
internal fun GlanceDot(
    status: CheckStatus,
    pending: Boolean,
    description: String,
    onClick: (() -> Unit)?,
    size: Dp = DotSize,
) {
    val target = status.color()
    val color by animateColorAsState(target, tween(400), label = "dot-color")
    val running = status == CheckStatus.RUNNING
    val settled = !running && !pending
    // The animated values are read in the layer and draw phases only, so a breathing dot redraws
    // each frame without recomposing.
    val scale = animateFloatAsState(if (settled) 1f else 0.8f, spring(dampingRatio = Spring.DampingRatioMediumBouncy), label = "dot-pop")
    val breath: State<Float>? =
        if (running) {
            rememberInfiniteTransition(label = "dot-breath")
                .animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "dot-alpha")
        } else {
            null
        }
    val outline = MaterialTheme.colorScheme.outline
    val touch =
        Modifier.size(DotTouch).clip(CircleShape).semantics { contentDescription = description }
    Box(
        modifier = if (onClick != null) touch.clickable(role = Role.Button, onClick = onClick) else touch,
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }.drawBehind {
                    if (pending) {
                        drawCircle(outline, radius = this.size.minDimension / 2 - 1.dp.toPx(), style = Stroke(1.5.dp.toPx()))
                    } else {
                        drawCircle(color.copy(alpha = color.alpha * (breath?.value ?: 1f)))
                    }
                },
        )
    }
}

/** Room for one more relay in a list: a dashed circle. */
@Composable
internal fun EmptySlotDot() {
    val outline = MaterialTheme.colorScheme.outline
    Box(Modifier.size(DotTouch), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(DotSize).drawBehind {
                drawCircle(
                    color = outline,
                    radius = size.minDimension / 2 - 1.dp.toPx(),
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.5.dp.toPx()))),
                )
            },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// The running view's header
// ---------------------------------------------------------------------------------------------

/** While a check runs: how far it got, and the map filling in dot by dot. */
@Composable
internal fun RunningGlanceCard(
    state: RelayCheckupState,
    total: Int,
    done: Int,
    onOpen: (NormalizedRelayUrl) -> Unit,
) {
    val progress by animateFloatAsState(if (total == 0) 0f else done.toFloat() / total, tween(500), label = "run-progress")
    CheckupCard {
        CardTitle(pluralStringRes(Res.plurals.relay_checkup_checking, total, total)) {
            Text(
                pluralStringRes(Res.plurals.relay_checkup_done_count, done, done),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.grayText,
            )
        }
        // A run of some lists says which; the others keep their last verdicts on the map.
        if (state.isPartialRun) CardSubtitle(rolesLine(state.scope))
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        RelayGlanceRows(state, onOpen)
    }
}
