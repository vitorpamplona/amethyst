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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.health.LatencyMetric
import com.vitorpamplona.amethyst.commons.relays.move.RelayMove
import com.vitorpamplona.amethyst.commons.relays.settings.RelayJob
import com.vitorpamplona.amethyst.commons.relays.settings.isKept
import com.vitorpamplona.amethyst.commons.relays.settings.issueOf
import com.vitorpamplona.amethyst.commons.relays.settings.verdictOf
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_kept
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_reach_blocked
import com.vitorpamplona.amethyst.commons.resources.relay_latency_first_result
import com.vitorpamplona.amethyst.commons.resources.relay_latency_post
import com.vitorpamplona.amethyst.commons.resources.relay_latency_query
import com.vitorpamplona.amethyst.commons.resources.relay_monitor_ms
import com.vitorpamplona.amethyst.commons.resources.relay_page_diagnostics
import com.vitorpamplona.amethyst.commons.resources.relay_settings_block
import com.vitorpamplona.amethyst.commons.resources.relay_settings_copy_address
import com.vitorpamplona.amethyst.commons.resources.relay_settings_group_special
import com.vitorpamplona.amethyst.commons.resources.relay_settings_last_check
import com.vitorpamplona.amethyst.commons.resources.relay_settings_move_data
import com.vitorpamplona.amethyst.commons.resources.relay_settings_no_job
import com.vitorpamplona.amethyst.commons.resources.relay_settings_open_relay_page
import com.vitorpamplona.amethyst.commons.resources.relay_settings_reason_default
import com.vitorpamplona.amethyst.commons.resources.relay_settings_relay_jobs
import com.vitorpamplona.amethyst.commons.resources.relay_settings_since_open
import com.vitorpamplona.amethyst.commons.resources.relay_settings_stat_connections
import com.vitorpamplona.amethyst.commons.resources.relay_settings_stat_downloaded
import com.vitorpamplona.amethyst.commons.resources.relay_settings_stat_uploaded
import com.vitorpamplona.amethyst.commons.resources.relay_settings_state_not_connected
import com.vitorpamplona.amethyst.commons.resources.relay_settings_unblock
import com.vitorpamplona.amethyst.commons.resources.relay_status_connected
import com.vitorpamplona.amethyst.commons.resources.spam
import com.vitorpamplona.amethyst.commons.resources.tor_waiting
import com.vitorpamplona.amethyst.commons.ui.components.CopyIconButton
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.color
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.labelRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.util.countToHumanReadableBytes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl

/** One relay: what it does for the user, as switches, how it has been doing, and the ways out of it. */
@Composable
fun RelayDetailsScreen(
    url: String,
    accountViewModel: AccountViewModel,
    nav: INav,
    fromRelayPage: Boolean = false,
) {
    val relay = remember(url) { RelayUrlNormalizer.normalizeOrNull(url) } ?: return
    val state by rememberRelaySettingsState(accountViewModel)
    val actions = rememberRelaySettingsActions(accountViewModel, nav)

    Scaffold(
        topBar = { TopBarWithBackButton(caption = relay.displayUrl(), nav = nav) },
        snackbarHost = { RelayEditSnackbarHost(accountViewModel.relaySettings) },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = SettingsColumnMaxWidth)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            ) {
                RelayIdentity(relay, state, accountViewModel, large = true)
                RelayProblems(relay, state, actions)
                // Blocked, it can still be in lists (blocked in another app): show them, to take it out.
                val hasJob = RelayJob.entries.any { it != RelayJob.BLOCKED && relay in state.relays(it) }
                if (hasJob || relay !in state.relays(RelayJob.BLOCKED)) RelayJobSwitches(relay, state, actions)
                GroupTitle(stringRes(Res.string.relay_settings_since_open))
                Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, GroupShape).padding(horizontal = 20.dp, vertical = 18.dp)) {
                    RelayStats(relay, accountViewModel, columns = 3)
                }
                Spacer(Modifier.height(8.dp))
                // Opened from the relay's page: going back is going to it, not stacking another.
                RelayWaysOut(relay, state, actions, openRelayPage = if (fromRelayPage) nav::popBack else null)
            }
        }
    }
}

/** The selected relay beside the wide layout's table, whose cells already are its switches. */
@Composable
internal fun RelayInspector(
    relay: NormalizedRelayUrl,
    state: RelaySettingsUiState,
    actions: RelaySettingsActions,
    accountViewModel: AccountViewModel,
    onClose: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(24.dp)).padding(20.dp)) {
        RelayIdentity(relay, state, accountViewModel, large = false)
        val jobs = RelayJob.entries.filter { it != RelayJob.BLOCKED && relay in state.relays(it) }
        Text(
            text = if (jobs.isEmpty()) stringRes(Res.string.relay_settings_no_job) else jobs.map { stringRes(it.nameRes()) }.joinToString(),
            modifier = Modifier.padding(top = 14.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
        RelayProblems(relay, state, actions)
        Spacer(Modifier.height(18.dp))
        RelayStats(relay, accountViewModel, columns = 2)
        Spacer(Modifier.height(8.dp))
        RelayWaysOut(relay, state, actions, onBlocked = onClose)
    }
}

@Composable
private fun RelayIdentity(
    relay: NormalizedRelayUrl,
    state: RelaySettingsUiState,
    accountViewModel: AccountViewModel,
    large: Boolean,
) {
    val (live, color) = rememberRelayLiveStatus(relay, state, accountViewModel)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        RelayFace(relay, if (large) 60.dp else 48.dp)
        Column(Modifier.weight(1f, fill = false)) {
            Text(
                text = relay.displayUrl(),
                modifier = Modifier.semantics { heading() },
                style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(live, style = MaterialTheme.typography.bodyMedium, color = color)
        }
        CopyIconButton(relay.url, stringRes(Res.string.relay_settings_copy_address))
    }
}

/** Whether the app is talking to [relay] now, in words and in the colour to draw them with. */
@Composable
internal fun rememberRelayLiveStatus(
    relay: NormalizedRelayUrl,
    state: RelaySettingsUiState,
    accountViewModel: AccountViewModel,
): Pair<String, Color> {
    val connected by accountViewModel.account.client
        .connectedRelaysFlow()
        .collectAsStateWithLifecycle()
    return when {
        relay in state.relays(RelayJob.BLOCKED) -> stringRes(Res.string.relay_checkup_reach_blocked) to CheckStatus.BAD.color()
        relay in connected -> stringRes(Res.string.relay_status_connected) to CheckStatus.GOOD.color()
        isWaitingForTor(relay, accountViewModel.host) -> stringRes(Res.string.tor_waiting) to MaterialTheme.colorScheme.grayText
        else -> stringRes(Res.string.relay_settings_state_not_connected) to MaterialTheme.colorScheme.grayText
    }
}

/** What the last Checkup found wrong with [relay], job by job. */
@Composable
private fun RelayProblems(
    relay: NormalizedRelayUrl,
    state: RelaySettingsUiState,
    actions: RelaySettingsActions,
) {
    RelayJob.entries.filter { relay in state.relays(it) }.mapNotNull { state.checkup.issueOf(relay, it) }.forEach { issue ->
        Column(Modifier.padding(top = 18.dp, start = 4.dp, end = 4.dp)) {
            Text(
                text = stringRes(issue.job.nameRes()) + " · " + stringRes(issue.verdict.labelRes()),
                modifier = Modifier.padding(bottom = 4.dp),
                style = MaterialTheme.typography.titleSmall,
                color = issue.verdict.status.color(),
            )
            RelayIssueFix(issue, state, actions)
        }
    }
}

@Composable
private fun RelayJobSwitches(
    relay: NormalizedRelayUrl,
    state: RelaySettingsUiState,
    actions: RelaySettingsActions,
) {
    val offered = RelayJob.entries.filter { it != RelayJob.BLOCKED && (it.offers(relay) || relay in state.relays(it)) }
    val (main, special) = offered.partition { it in RelayJob.MAIN }

    GroupTitle(stringRes(Res.string.relay_settings_relay_jobs))
    RowGroup { main.forEach { JobSwitch(relay, it, state, actions) } }
    GroupTitle(stringRes(Res.string.relay_settings_group_special))
    RowGroup { special.forEach { JobSwitch(relay, it, state, actions) } }
}

@Composable
private fun JobSwitch(
    relay: NormalizedRelayUrl,
    job: RelayJob,
    state: RelaySettingsUiState,
    actions: RelaySettingsActions,
) {
    val on = relay in state.relays(job)
    val verdict = state.checkup.verdictOf(relay, job)?.takeIf { on }
    val (line, color) =
        when {
            verdict != null && state.checkup.isKept(relay, job) -> stringRes(verdict.labelRes()) + " · " + stringRes(Res.string.relay_checkup_kept) to MaterialTheme.colorScheme.grayText
            verdict != null -> stringRes(verdict.labelRes()) to verdict.status.color()
            !on && relay in state.defaults(job) -> stringRes(Res.string.relay_settings_reason_default) to MaterialTheme.colorScheme.grayText
            else -> null to Color.Unspecified
        }
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .toggleable(on, role = Role.Switch) { give -> if (give) actions.add(job, relay) else actions.remove(job, relay) }
            .heightIn(min = 60.dp)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RowText(stringRes(job.nameRes()), line, Modifier.weight(1f), color, job.nostrNameRes()?.let { stringRes(it) })
        Switch(checked = on, onCheckedChange = null)
    }
}

/** What the app measured since it opened. A number it doesn't have yet is left out, never shown as zero. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RelayStats(
    relay: NormalizedRelayUrl,
    accountViewModel: AccountViewModel,
    columns: Int,
) {
    val traffic by rememberRelayTraffic(relay, accountViewModel.host)
    val snapshots =
        accountViewModel.host.relayHealth
            ?.latencySnapshots
            ?.collectAsStateWithLifecycle()
    val latency = snapshots?.value?.get(relay)

    val stats =
        buildList {
            add(countToHumanReadableBytes(traffic.downloaded) to stringRes(Res.string.relay_settings_stat_downloaded))
            add(countToHumanReadableBytes(traffic.uploaded) to stringRes(Res.string.relay_settings_stat_uploaded))
            if (!isWaitingForTor(relay, accountViewModel.host)) {
                traffic.connectionRate?.let { add("$it%" to stringRes(Res.string.relay_settings_stat_connections)) }
            }
            latency?.p50Of(LatencyMetric.OK_ACK)?.let { add(stringRes(Res.string.relay_monitor_ms, it) to stringRes(Res.string.relay_latency_post)) }
            latency?.p50Of(LatencyMetric.EOSE)?.let { add(stringRes(Res.string.relay_monitor_ms, it) to stringRes(Res.string.relay_latency_query)) }
            latency?.p50Of(LatencyMetric.FIRST_RESULT)?.let { add(stringRes(Res.string.relay_monitor_ms, it) to stringRes(Res.string.relay_latency_first_result)) }
            add(traffic.spam.toString() to stringRes(Res.string.spam))
        }

    FlowRow(
        maxItemsInEachRow = columns,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        stats.forEach { (value, label) ->
            Column(Modifier.weight(1f)) {
                Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
            }
        }
        // Fill the last row, so its cells keep the columns' width.
        repeat((columns - stats.size % columns) % columns) { Spacer(Modifier.weight(1f)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RelayWaysOut(
    relay: NormalizedRelayUrl,
    state: RelaySettingsUiState,
    actions: RelaySettingsActions,
    onBlocked: () -> Unit = {},
    /** Replaces opening the relay's page, when it is already under this screen. */
    openRelayPage: (() -> Unit)? = null,
) {
    val blocked = relay in state.relays(RelayJob.BLOCKED)
    val hasMovableData = RelayJob.entries.any { it.role in RelayMove.MOVABLE_ROLES && relay in state.relays(it) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = { openRelayPage?.invoke() ?: actions.checkup.openInfo(relay) }) { Text(stringRes(Res.string.relay_settings_open_relay_page)) }
        TextButton(onClick = { actions.openDiagnostics(relay) }) { Text(stringRes(Res.string.relay_page_diagnostics)) }
        if (state.checkup.relays[relay] != null) {
            TextButton(onClick = { actions.checkup.openReport(relay) }) { Text(stringRes(Res.string.relay_settings_last_check)) }
        }
        if (hasMovableData) {
            TextButton(onClick = { actions.moveData(relay) }) { Text(stringRes(Res.string.relay_settings_move_data)) }
        }
        TextButton(
            onClick = {
                if (blocked) {
                    actions.remove(RelayJob.BLOCKED, relay)
                } else {
                    actions.block(relay)
                    onBlocked()
                }
            },
        ) {
            Text(
                text = stringRes(if (blocked) Res.string.relay_settings_unblock else Res.string.relay_settings_block),
                color = if (blocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
    }
}
