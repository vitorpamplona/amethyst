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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.relayClient.connectionlimit.ConnectionLimit
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.settings.RelayInUse
import com.vitorpamplona.amethyst.commons.relays.settings.RelayIssue
import com.vitorpamplona.amethyst.commons.relays.settings.RelayJob
import com.vitorpamplona.amethyst.commons.relays.settings.RelayJobStatus
import com.vitorpamplona.amethyst.commons.relays.settings.issueOf
import com.vitorpamplona.amethyst.commons.relays.settings.missingJobs
import com.vitorpamplona.amethyst.commons.relays.settings.relayJobStatus
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.default_relays
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_find_a_relay
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_reach_blocked
import com.vitorpamplona.amethyst.commons.resources.relay_settings_board_hint
import com.vitorpamplona.amethyst.commons.resources.relay_settings_board_relay
import com.vitorpamplona.amethyst.commons.resources.relay_settings_optional
import com.vitorpamplona.amethyst.commons.resources.relay_settings_reason_default
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.color
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.labelRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.ConnectionLimitCard
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl

/** From here on the table has room beside it for the selected relay; below, a relay opens its own screen. */
internal val SidePaneMinWidth = 1040.dp

private val SidePaneWidth = 300.dp

/**
 * Every relay against every job, each cell a switch: the wide layout of the relay settings. The
 * special rules, which few people use, stay out of the table.
 */
@Composable
internal fun RelaySwitchboard(
    state: RelaySettingsUiState,
    relays: List<RelayInUse>,
    connected: Int,
    wanted: Int,
    actions: RelaySettingsActions,
    connectionLimit: ConnectionLimit?,
    hasSidePane: Boolean,
    inspector: @Composable (relay: NormalizedRelayUrl, close: () -> Unit) -> Unit,
) {
    var selectedUrl by rememberSaveable { mutableStateOf<String?>(null) }
    val rows = rememberBoardRows(state, relays)
    val selected = rows.firstOrNull { it.url == selectedUrl } ?: relays.firstOrNull { it.issues.isNotEmpty() }?.relay ?: rows.firstOrNull()

    // The first pick stays until the user picks another or it is gone: it must not change relay under a click.
    LaunchedEffect(selected) { selectedUrl = selected?.url }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 96.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RelaysHeadline(state, relays, actions, Modifier.weight(1f))
            OutlinedButton(onClick = { actions.checkup.findRelay(RelayRole.OUTBOX) }) { Text(stringRes(Res.string.relay_checkup_find_a_relay)) }
            CheckNowButton(state, actions)
        }
        Spacer(Modifier.height(20.dp))
        ConnectionLimitCard(connectionLimit, Modifier.padding(bottom = 20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.weight(1f)) {
                Board(state, rows, if (hasSidePane) selected else null, actions) { relay ->
                    if (hasSidePane) selectedUrl = relay.url else actions.openRelay(relay)
                }
                Text(
                    text = stringRes(Res.string.relay_settings_board_hint),
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.grayText,
                )
                if (!hasSidePane) Extras(state, connected, wanted, actions)
            }
            if (hasSidePane) {
                Column(Modifier.width(SidePaneWidth)) {
                    if (selected != null) key(selected) { inspector(selected) { selectedUrl = null } }
                    Extras(state, connected, wanted, actions)
                }
            }
        }
    }
}

@Composable
private fun Extras(
    state: RelaySettingsUiState,
    connected: Int,
    wanted: Int,
    actions: RelaySettingsActions,
) {
    SpecialRules(state, actions)
    Spacer(Modifier.height(24.dp))
    ConnectedRow(connected, wanted, actions)
}

/**
 * The table's relays: those with a main job, then the app's defaults in use. A relay that loses its
 * last job, or is replaced, keeps its row until the screen closes: the cell under the cursor must
 * not jump away, and a second click has to give the job back.
 */
@Composable
private fun rememberBoardRows(
    state: RelaySettingsUiState,
    relays: List<RelayInUse>,
): List<NormalizedRelayUrl> {
    val rows = remember { mutableStateListOf<NormalizedRelayUrl>() }
    val current = remember(state) { relays.filter { relay -> relay.jobs.any { it in RelayJob.MAIN } }.map { it.relay } + RelayJob.MAIN.flatMap { state.defaults(it) } }
    LaunchedEffect(current) { rows.addAll(current.distinct().filter { it !in rows }) }
    // A blocked relay goes, unless a list still names it (blocked in another app): that has to show.
    val gone = state.relays(RelayJob.BLOCKED).toSet() - relays.map { it.relay }.toSet()
    return (rows + current).distinct().filter { it !in gone }
}

private const val RELAY_COLUMN = 3f

@Composable
private fun Board(
    state: RelaySettingsUiState,
    rows: List<NormalizedRelayUrl>,
    selected: NormalizedRelayUrl?,
    actions: RelaySettingsActions,
    onSelect: (NormalizedRelayUrl) -> Unit,
) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
            Text(
                text = stringRes(Res.string.relay_settings_board_relay),
                modifier = Modifier.weight(RELAY_COLUMN).padding(start = 8.dp, bottom = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.grayText,
            )
            RelayJob.MAIN.forEach { JobHeader(it, state, Modifier.weight(1f)) { actions.openJob(it) } }
        }
        rows.forEach { relay ->
            key(relay) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                BoardRow(relay, state, relay == selected, actions, onSelect)
            }
        }
    }
}

@Composable
private fun JobHeader(
    job: RelayJob,
    state: RelaySettingsUiState,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val own = state.relays(job)
    val ideal = job.idealCount
    val status = relayJobStatus(job, own, state.defaults(job), state.checkup)
    val missing = remember(state) { job in missingJobs(state.lists, state.assumedDefaults) }
    Column(
        modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 4.dp, horizontal = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringRes(job.nameRes()),
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text =
                when {
                    status == RelayJobStatus.Defaults -> stringRes(Res.string.default_relays)
                    status == RelayJobStatus.Optional -> stringRes(Res.string.relay_settings_optional)
                    ideal != null -> "${own.size}/$ideal"
                    else -> own.size.toString()
                },
            modifier = Modifier.padding(top = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color =
                when {
                    missing -> MaterialTheme.colorScheme.error
                    status is RelayJobStatus.RoomFor -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.grayText
                },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BoardRow(
    relay: NormalizedRelayUrl,
    state: RelaySettingsUiState,
    isSelected: Boolean,
    actions: RelaySettingsActions,
    onSelect: (NormalizedRelayUrl) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (isSelected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(start = 8.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(RELAY_COLUMN)
                .clip(RoundedCornerShape(12.dp))
                .clickable { onSelect(relay) }
                .heightIn(min = 52.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RelayFace(relay, 32.dp)
            Column {
                Text(relay.displayUrl(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (relay in state.relays(RelayJob.BLOCKED)) {
                    Text(stringRes(Res.string.relay_checkup_reach_blocked), style = MaterialTheme.typography.labelSmall, color = CheckStatus.BAD.color())
                }
            }
        }
        RelayJob.MAIN.forEach { job ->
            val on = relay in state.relays(job)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (on || job.offers(relay)) {
                    JobCell(relay, job, on, relay in state.defaults(job), state.checkup.issueOf(relay, job).takeIf { on }) { give ->
                        if (give) actions.add(job, relay) else actions.remove(job, relay)
                    }
                }
            }
        }
    }
}

/** One relay in one job: filled when it has it, ringed when it is only a default in use, a dot when it doesn't. */
@Composable
private fun JobCell(
    relay: NormalizedRelayUrl,
    job: RelayJob,
    on: Boolean,
    isDefault: Boolean,
    issue: RelayIssue?,
    onChange: (Boolean) -> Unit,
) {
    val note =
        when {
            issue != null -> ", " + stringRes(issue.verdict.labelRes())
            isDefault && !on -> ", " + stringRes(Res.string.relay_settings_reason_default)
            else -> ""
        }
    val label = relay.displayUrl() + ", " + stringRes(job.nameRes()) + note
    val shape = RoundedCornerShape(9.dp)
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .toggleable(on, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        when {
            on -> {
                Box(Modifier.size(26.dp).background(issue?.verdict?.status?.color() ?: MaterialTheme.colorScheme.primary, shape), contentAlignment = Alignment.Center) {
                    if (issue != null) Text("!", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.surface)
                }
            }

            isDefault -> {
                Box(Modifier.size(26.dp).border(1.5.dp, MaterialTheme.colorScheme.outline, shape))
            }

            else -> {
                Box(Modifier.size(6.dp).background(MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), RoundedCornerShape(3.dp)))
            }
        }
    }
}
