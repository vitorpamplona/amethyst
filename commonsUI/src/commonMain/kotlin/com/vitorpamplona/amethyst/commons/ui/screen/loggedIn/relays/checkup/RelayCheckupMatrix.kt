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

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRoleResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.RoleCountAdvice
import com.vitorpamplona.amethyst.commons.relays.checkup.RoleSummary
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_all_good
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_cell_count
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_cell_current
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_cell_finds_you
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_cell_private
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_column_ping
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_column_relay
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_find_a_relay
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_not_available
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_pill_add
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_pill_empty
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_pill_need_attention
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_select_relay
import com.vitorpamplona.amethyst.commons.resources.relay_monitor_ms
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl

/*
 * Screen A2: the same report on a large screen, as a relay x role matrix. A relay used in four
 * roles shows once; reading across its row shows everything it is trusted with. Selecting a row
 * shows its report (C) beside the matrix, or under it when the pane is too narrow for both.
 */

private val RelayColumnWidth = 170.dp
private val RoleColumnWidth = 92.dp
private val PingColumnWidth = 64.dp
private val ReportPaneWidth = 400.dp
private val SideBySideMinWidth = 920.dp

@Composable
internal fun CheckupWide(
    state: RelayCheckupState,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
    latency: @Composable (NormalizedRelayUrl) -> Unit,
    onStart: () -> Unit,
    contentPadding: PaddingValues,
) {
    var selectedUrl by rememberSaveable { mutableStateOf<String?>(null) }
    val selected =
        selectedUrl?.let { NormalizedRelayUrl(it) }?.takeIf { it in state.relays }
            ?: state.relays.values
                .maxByOrNull { it.worst.status.severity }
                ?.relay
    val onSelect = { relay: NormalizedRelayUrl -> selectedUrl = relay.url }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= SideBySideMinWidth) {
            Row(Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = contentPadding,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    matrixItems(state, actions, selected, onSelect, onStart)
                }
                VerticalDivider()
                LazyColumn(
                    modifier = Modifier.width(ReportPaneWidth).fillMaxHeight(),
                    contentPadding = contentPadding,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    reportPaneItems(state, selected, actions, iconOf, latency)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                matrixItems(state, actions, selected, onSelect, onStart)
                reportPaneItems(state, selected, actions, iconOf, latency)
            }
        }
    }
}

private fun LazyListScope.reportPaneItems(
    state: RelayCheckupState,
    selected: NormalizedRelayUrl?,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
    latency: @Composable (NormalizedRelayUrl) -> Unit,
) {
    if (selected == null) {
        item(key = "select") { CardSubtitle(stringRes(Res.string.relay_checkup_select_relay)) }
    } else {
        relayReportItems(selected, state.relays[selected], actions, iconOf, latency, showHero = true) { state.isSnoozed(selected, it) }
    }
}

private fun LazyListScope.matrixItems(
    state: RelayCheckupState,
    actions: RelayCheckupActions,
    selected: NormalizedRelayUrl?,
    onSelect: (NormalizedRelayUrl) -> Unit,
    onStart: () -> Unit,
) {
    state.failure?.let { failure -> item(key = "failure") { CheckupFailureCard(failure, actions, onStart) } }
    if (state.relays.isNotEmpty()) {
        item(key = "hero") { CheckupSummaryHero(state) }
        item(key = "matrix") { RelayRoleMatrix(state, selected, onSelect) }
        if (state.findability.any { it.status == CheckStatus.WARN || it.status == CheckStatus.BAD }) {
            item(key = "findability") { FindabilityCard(state.findability, actions) }
        }
        val short = state.shownRoles().filter { it.advice == RoleCountAdvice.EMPTY || it.advice == RoleCountAdvice.TOO_FEW }
        if (short.isNotEmpty()) {
            item(key = "advice") { RoleCountCard(short, actions) }
        }
    }
    advancedItems(actions)
}

/** The roles that get a column: every role any relay of the report holds, in the Checkup's order. */
internal fun RelayCheckupState.matrixRoles(): List<RelayRole> {
    val held = relays.values.flatMapTo(mutableSetOf()) { it.roles + it.perRole.keys }
    return RelayRole.CHECKUP_ORDER.filter { it in held }
}

@Composable
internal fun RelayRoleMatrix(
    state: RelayCheckupState,
    selected: NormalizedRelayUrl?,
    onSelect: (NormalizedRelayUrl) -> Unit,
) {
    val roles = state.matrixRoles()
    CheckupCard {
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                HeaderCell(stringRes(Res.string.relay_checkup_column_relay), RelayColumnWidth, Alignment.CenterStart)
                // Ping next to the name, so it stays in view when the role columns scroll.
                HeaderCell(stringRes(Res.string.relay_checkup_column_ping), PingColumnWidth, Alignment.CenterEnd)
                roles.forEach { HeaderCell(stringRes(it.shortRes()), RoleColumnWidth, Alignment.Center) }
            }
            state.relays.values.forEach { result ->
                HorizontalDivider(Modifier.width(RelayColumnWidth + RoleColumnWidth * roles.size + PingColumnWidth), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                MatrixRow(state, result, roles, result.relay == selected) { onSelect(result.relay) }
            }
        }
    }
}

@Composable
private fun HeaderCell(
    text: String,
    width: Dp,
    alignment: Alignment,
) {
    Box(Modifier.width(width).padding(horizontal = 6.dp), contentAlignment = alignment) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.grayText, maxLines = 1)
    }
}

@Composable
private fun MatrixRow(
    state: RelayCheckupState,
    result: RelayResult,
    roles: List<RelayRole>,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val background = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surface
    Row(
        modifier =
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(background)
                .clickable(onClick = onClick)
                .height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(RelayColumnWidth).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) {
            Text(
                result.relay.displayUrl(),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.width(PingColumnWidth).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterEnd) {
            Text(
                result.connectMs?.let { stringRes(Res.string.relay_monitor_ms, it) } ?: stringRes(Res.string.relay_checkup_not_available),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.grayText,
                maxLines = 1,
            )
        }
        roles.forEach { role ->
            Box(Modifier.width(RoleColumnWidth), contentAlignment = Alignment.Center) {
                result.perRole[role]?.let { MatrixCell(it, state.isSnoozed(result.relay, role)) }
            }
        }
    }
}

/** A cell: counts where the role holds the user's notes, else the verdict in the role's words. */
@Composable
private fun MatrixCell(
    roleResult: RelayRoleResult,
    snoozed: Boolean,
) {
    val verdict = roleResult.verdict
    val holds = roleResult.holds
    val text =
        when {
            holds != null && roleResult.role == RelayRole.OUTBOX && verdict.status != CheckStatus.BAD -> {
                stringRes(Res.string.relay_checkup_cell_count, grouped(holds.found), grouped(holds.expected))
            }

            verdict == RelayVerdict.GOOD -> {
                when (roleResult.role) {
                    RelayRole.DM_INBOX, RelayRole.PRIVATE_HOME -> stringRes(Res.string.relay_checkup_cell_private)
                    RelayRole.INDEXER, RelayRole.KEY_PACKAGE -> stringRes(Res.string.relay_checkup_cell_current)
                    RelayRole.SEARCH -> stringRes(Res.string.relay_checkup_cell_finds_you)
                    else -> stringRes(verdict.labelRes())
                }
            }

            else -> {
                stringRes(verdict.labelRes())
            }
        }
    StatusPill(text, if (snoozed) CheckStatus.NOT_TESTED else verdict.status)
}

@Composable
internal fun AttentionPill(state: RelayCheckupState) {
    val problems = state.problemCount
    if (problems == 0) {
        StatusPill(stringRes(Res.string.relay_checkup_all_good), CheckStatus.GOOD)
    } else {
        StatusPill(pluralStringRes(Res.plurals.relay_checkup_pill_need_attention, problems, problems), state.overallStatus())
    }
    Spacer(Modifier.width(4.dp))
}

/** On the wide Checkup, the roles short of relays in one card, each with its own "Find a relay". */
@Composable
private fun RoleCountCard(
    summaries: List<RoleSummary>,
    actions: RelayCheckupActions,
) {
    CheckupCard {
        summaries.forEachIndexed { index, summary ->
            if (index > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringRes(summary.role.titleRes()), style = MaterialTheme.typography.titleSmall)
                        if (summary.advice == RoleCountAdvice.EMPTY) {
                            StatusPill(stringRes(Res.string.relay_checkup_pill_empty), CheckStatus.BAD)
                        } else {
                            StatusPill(stringRes(Res.string.relay_checkup_pill_add, summary.toAdd), CheckStatus.WARN)
                        }
                    }
                    CardSubtitle(roleAdviceText(summary) ?: "")
                }
                if (summary.role.findable) {
                    TextButton(onClick = { actions.findRelay(summary.role) }) {
                        Text(stringRes(Res.string.relay_checkup_find_a_relay))
                    }
                }
            }
        }
    }
}
