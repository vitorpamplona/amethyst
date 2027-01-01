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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.relayClient.connectionlimit.ConnectionLimit
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckupPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.settings.RelayInUse
import com.vitorpamplona.amethyst.commons.relays.settings.RelayJob
import com.vitorpamplona.amethyst.commons.relays.settings.RelayJobGroup
import com.vitorpamplona.amethyst.commons.relays.settings.RelayJobStatus
import com.vitorpamplona.amethyst.commons.relays.settings.issueOf
import com.vitorpamplona.amethyst.commons.relays.settings.missingJobs
import com.vitorpamplona.amethyst.commons.relays.settings.relayJobStatus
import com.vitorpamplona.amethyst.commons.relays.settings.relaysInUse
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.default_relays
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_checking
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_not_checked
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_reach_blocked
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_row_all_healthy
import com.vitorpamplona.amethyst.commons.resources.relay_finder_replace
import com.vitorpamplona.amethyst.commons.resources.relay_settings_attention
import com.vitorpamplona.amethyst.commons.resources.relay_settings_by_job
import com.vitorpamplona.amethyst.commons.resources.relay_settings_by_relay
import com.vitorpamplona.amethyst.commons.resources.relay_settings_check_now
import com.vitorpamplona.amethyst.commons.resources.relay_settings_choose_relays
import com.vitorpamplona.amethyst.commons.resources.relay_settings_connected_count
import com.vitorpamplona.amethyst.commons.resources.relay_settings_connected_now
import com.vitorpamplona.amethyst.commons.resources.relay_settings_group_special
import com.vitorpamplona.amethyst.commons.resources.relay_settings_never_checked
import com.vitorpamplona.amethyst.commons.resources.relay_settings_no_relays
import com.vitorpamplona.amethyst.commons.resources.relay_settings_off
import com.vitorpamplona.amethyst.commons.resources.relay_settings_relay_count
import com.vitorpamplona.amethyst.commons.resources.relay_settings_status_working
import com.vitorpamplona.amethyst.commons.resources.relay_setup
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.ExportDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.CheckupSpinner
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.checkedAgo
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.color
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.labelRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.rememberRelayCheckupActions
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.ConnectionLimitCard
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.relayListCollection
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import kotlinx.coroutines.launch

/** Below this the screen is one column of jobs; from here on it is the relay x job table. */
private val WideLayoutMinWidth = 840.dp

/** How wide the single column grows. */
internal val SettingsColumnMaxWidth = 640.dp

/**
 * Relay settings: what each relay does for the user, and what is wrong with it. On a narrow window
 * the jobs (or the relays) are a list, on a wide one a table of both, picked by the room this screen
 * has: it can be a column of the dock on a large display.
 */
@Composable
fun RelaySettingsScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val editor = accountViewModel.relaySettings
    val state by rememberRelaySettingsState(accountViewModel)
    val actions = rememberRelaySettingsActions(accountViewModel, nav)
    val client = accountViewModel.account.client
    val connected by client.connectedRelaysFlow().collectAsStateWithLifecycle()
    val wanted by client.availableRelaysFlow().collectAsStateWithLifecycle()
    val connectionLimit by accountViewModel.host.connectionLimit.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopBarWithBackButton(caption = stringRes(Res.string.relay_setup), nav = nav) {
                ExportDropdownMenu { relayListCollection(editor.lists.value) }
            }
        },
        snackbarHost = { RelayEditSnackbarHost(editor) },
    ) { pad ->
        RelaySettingsContent(
            state = state,
            connected = connected.size,
            wanted = wanted.size,
            actions = actions,
            modifier = Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad),
            connectionLimit = connectionLimit,
        ) { relay, close -> RelayInspector(relay, state, actions, accountViewModel, close) }
    }
}

@Composable
internal fun rememberRelaySettingsState(accountViewModel: AccountViewModel): State<RelaySettingsUiState> {
    val lists = accountViewModel.relaySettings.lists.collectAsStateWithLifecycle()
    val defaults = accountViewModel.relaySettings.assumedDefaults.collectAsStateWithLifecycle()
    val checkup = accountViewModel.relayCheckup.state.collectAsStateWithLifecycle()
    return remember(accountViewModel) {
        derivedStateOf { RelaySettingsUiState(lists.value, defaults.value, checkup.value) }
    }
}

@Composable
internal fun rememberRelaySettingsActions(
    accountViewModel: AccountViewModel,
    nav: INav,
): RelaySettingsActions {
    val editor = accountViewModel.relaySettings
    val checkup = rememberRelayCheckupActions(accountViewModel.relayCheckup, nav)
    val scope = rememberCoroutineScope()
    return remember(editor, checkup, nav, scope) {
        RelaySettingsActions(
            add = editor::add,
            remove = editor::remove,
            replace = editor::replace,
            move = editor::move,
            drag = editor::drag,
            useDefaults = editor::useDefaults,
            block = editor::block,
            openJob = { nav.nav(Route.RelayJobSettings(it)) },
            openRelay = { nav.nav(Route.RelayDetails(it.url)) },
            openConnected = { nav.nav(Route.ConnectedRelays) },
            openDiagnostics = { nav.nav(Route.RelayDiagnostics(it.url)) },
            check = { jobs ->
                // The Checkup reads the account's lists: what is still waiting goes out first.
                scope.launch {
                    editor.flushAndWait()
                    nav.nav(Route.RelayCheckup(jobs.mapNotNull { it.role }.ifEmpty { RelayRole.CHECKUP_ORDER }))
                }
            },
            openCheckup = { nav.nav(Route.RelayCheckup()) },
            moveData = { relay ->
                scope.launch {
                    editor.flushAndWait()
                    nav.nav(Route.RelayMove(to = null, from = relay.url, roles = emptyList()))
                }
            },
            checkup = checkup,
        )
    }
}

@Composable
internal fun RelaySettingsContent(
    state: RelaySettingsUiState,
    connected: Int,
    wanted: Int,
    actions: RelaySettingsActions,
    modifier: Modifier = Modifier,
    connectionLimit: ConnectionLimit? = null,
    inspector: @Composable (relay: NormalizedRelayUrl, close: () -> Unit) -> Unit,
) {
    val relays = remember(state) { relaysInUse(state.lists, state.checkup) }
    BoxWithConstraints(modifier, contentAlignment = Alignment.TopCenter) {
        if (maxWidth >= WideLayoutMinWidth) {
            RelaySwitchboard(state, relays, connected, wanted, actions, connectionLimit, hasSidePane = maxWidth >= SidePaneMinWidth, inspector = inspector)
        } else {
            RelaySettingsColumn(state, relays, connected, wanted, actions, connectionLimit)
        }
    }
}

@Composable
private fun RelaySettingsColumn(
    state: RelaySettingsUiState,
    relays: List<RelayInUse>,
    connected: Int,
    wanted: Int,
    actions: RelaySettingsActions,
    connectionLimit: ConnectionLimit?,
) {
    var byRelay by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier
            .widthIn(max = SettingsColumnMaxWidth)
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
    ) {
        ConnectionLimitCard(connectionLimit, Modifier.padding(bottom = 16.dp))
        AttentionCard(state, relays, actions)
        Spacer(Modifier.height(16.dp))
        ByJobOrRelay(byRelay) { byRelay = it }
        if (byRelay) {
            Spacer(Modifier.height(16.dp))
            RowGroup { relays.forEach { key(it.relay) { RelayInUseRow(it, actions) } } }
        } else {
            RelayJobGroup.entries.filter { it != RelayJobGroup.SPECIAL }.forEach { group ->
                GroupTitle(stringRes(group.titleRes()))
                RowGroup { RelayJob.entries.filter { it.group == group }.forEach { JobRow(it, state, actions) } }
            }
            SpecialRules(state, actions)
            Spacer(Modifier.height(24.dp))
            ConnectedRow(connected, wanted, actions)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// What needs attention
// ---------------------------------------------------------------------------------------------

/** How the relays do: the headline of both layouts. Opens the last report, once there is one. */
@Composable
internal fun RelaysHeadline(
    state: RelaySettingsUiState,
    relays: List<RelayInUse>,
    actions: RelaySettingsActions,
    modifier: Modifier = Modifier,
) {
    val missing = remember(state) { missingJobs(state.lists, state.assumedDefaults) }
    val attention = relays.count { it.issues.isNotEmpty() } + missing.size
    val unchecked = relays.count { relay -> !relay.checked && relay.jobs.any { it.role in RelayRole.CHECKUP_ORDER } }
    val running = state.checkup.phase == CheckupPhase.RUNNING
    val headline =
        when {
            running -> pluralStringRes(Res.plurals.relay_checkup_checking, state.checkup.relays.size, state.checkup.relays.size)
            attention > 0 -> pluralStringRes(Res.plurals.relay_settings_attention, attention, attention)
            state.checkup.relays.isEmpty() -> stringRes(Res.string.relay_settings_never_checked)
            unchecked > 0 -> pluralStringRes(Res.plurals.relay_checkup_not_checked, unchecked, unchecked)
            else -> stringRes(Res.string.relay_checkup_row_all_healthy)
        }
    val count = pluralStringRes(Res.plurals.relay_settings_relay_count, relays.size, relays.size)
    val ago = checkedAgo(state.checkup.finishedAt)

    val hasReport = state.checkup.relays.isNotEmpty()
    Column(modifier.then(if (hasReport) Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = actions.openCheckup) else Modifier)) {
        Text(headline, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        // Without a relay of the user's own there is nothing to count: the jobs say they use the defaults.
        if (relays.isNotEmpty()) {
            Text(
                text = if (ago != null) "$count · $ago" else count,
                modifier = Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.grayText,
            )
        }
    }
}

@Composable
internal fun CheckNowButton(
    state: RelaySettingsUiState,
    actions: RelaySettingsActions,
) {
    if (state.checkup.phase == CheckupPhase.RUNNING) {
        FilledTonalButton(onClick = actions.openCheckup) { CheckupSpinner() }
    } else {
        FilledTonalButton(onClick = { actions.check(emptyList()) }) { Text(stringRes(Res.string.relay_settings_check_now)) }
    }
}

@Composable
private fun AttentionCard(
    state: RelaySettingsUiState,
    relays: List<RelayInUse>,
    actions: RelaySettingsActions,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(28.dp))
            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // A narrow phone, or large text: beside the button the headline would break inside its words.
            if (maxWidth < 320.dp * LocalDensity.current.fontScale) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    RelaysHeadline(state, relays, actions)
                    CheckNowButton(state, actions)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RelaysHeadline(state, relays, actions, Modifier.weight(1f))
                    CheckNowButton(state, actions)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        AttentionRows(state, relays, actions)
    }
}

/** One row per relay with a problem, and per job nobody does. */
@Composable
internal fun AttentionRows(
    state: RelaySettingsUiState,
    relays: List<RelayInUse>,
    actions: RelaySettingsActions,
) {
    relays.filter { it.issues.isNotEmpty() }.forEach { relay ->
        // The rows come and go while a check runs: an open menu must stay with its relay.
        key(relay.relay) {
            val worst = relay.issues.maxBy { it.verdict.status.severity }
            val jobs = relay.issues.map { stringRes(it.job.nameRes()) }.joinToString()
            AttentionRow(relay.relay.displayUrl(), stringRes(worst.verdict.labelRes()) + " · " + jobs, worst.verdict.status, { actions.openRelay(relay.relay) }) {
                val only = relay.issues.singleOrNull()
                if (only != null) {
                    ReplaceMenuButton(only, state, actions)
                } else {
                    OutlinedButton(onClick = { actions.openRelay(relay.relay) }) { Text(stringRes(Res.string.relay_finder_replace)) }
                }
            }
        }
    }
    missingJobs(state.lists, state.assumedDefaults).forEach { job ->
        key(job) {
            AttentionRow(stringRes(job.nameRes()), stringRes(Res.string.relay_settings_no_relays), CheckStatus.BAD, { actions.openJob(job) }) {
                OutlinedButton(onClick = { actions.openJob(job) }) { Text(stringRes(Res.string.relay_settings_choose_relays)) }
            }
        }
    }
}

@Composable
private fun AttentionRow(
    title: String,
    line: String,
    status: CheckStatus,
    onClick: () -> Unit,
    button: @Composable () -> Unit,
) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RowText(
            title,
            line,
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onClick)
                .padding(vertical = 4.dp),
            status.color(),
        )
        button()
    }
}

// ---------------------------------------------------------------------------------------------
// By job, by relay
// ---------------------------------------------------------------------------------------------

@Composable
private fun ByJobOrRelay(
    byRelay: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow, CircleShape)
            .padding(4.dp)
            .selectableGroup(),
    ) {
        listOf(false to Res.string.relay_settings_by_job, true to Res.string.relay_settings_by_relay).forEach { (value, label) ->
            val selected = byRelay == value
            Box(
                Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                    .selectable(selected, role = Role.Tab) { onChange(value) }
                    .heightIn(min = 44.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringRes(label),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** How many relays a row pictures; the job's screen shows the rest. */
private const val SLOTS = 3

@Composable
private fun JobRow(
    job: RelayJob,
    state: RelaySettingsUiState,
    actions: RelaySettingsActions,
) {
    val own = state.relays(job)
    val defaults = state.defaults(job)
    val status = remember(state, job) { relayJobStatus(job, own, defaults, state.checkup) }
    // The ones with a problem first, so a fourth relay can't hide one.
    val shown = remember(state, job) { own.ifEmpty { defaults.toList() }.sortedByDescending { state.checkup.issueOf(it, job) != null }.take(SLOTS) }

    GroupRow(onClick = { actions.openJob(job) }) {
        RowText(stringRes(job.nameRes()), status.text(), Modifier.weight(1f), status.color(), job.nostrNameRes()?.let { stringRes(it) })
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            shown.forEach { key(it) { RelaySlot(it, state.checkup.issueOf(it, job), isDefault = own.isEmpty()) } }
            repeat((job.idealCount ?: 1) - shown.size) { EmptySlot() }
        }
    }
}

@Composable
private fun RelayInUseRow(
    relay: RelayInUse,
    actions: RelaySettingsActions,
) {
    GroupRow(onClick = { actions.openRelay(relay.relay) }) {
        RelayFace(relay.relay, 40.dp)
        RowText(relay.relay.displayUrl(), relay.jobs.map { stringRes(it.nameRes()) }.joinToString(), Modifier.weight(1f))
        val worst = relay.issues.maxByOrNull { it.verdict.status.severity }
        if (worst != null) {
            Text(stringRes(worst.verdict.labelRes()), style = MaterialTheme.typography.labelLarge, color = worst.verdict.status.color())
        } else if (relay.blocked) {
            Text(stringRes(Res.string.relay_checkup_reach_blocked), style = MaterialTheme.typography.labelLarge, color = CheckStatus.BAD.color())
        } else if (relay.working) {
            Text(stringRes(Res.string.relay_settings_status_working), style = MaterialTheme.typography.labelLarge, color = CheckStatus.GOOD.color())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpecialRules(
    state: RelaySettingsUiState,
    actions: RelaySettingsActions,
) {
    GroupTitle(stringRes(Res.string.relay_settings_group_special))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RelayJob.SPECIAL.forEach { job ->
            val status = relayJobStatus(job, state.relays(job), state.defaults(job), state.checkup)
            Row(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .clickable { actions.openJob(job) }
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(stringRes(job.nameRes()), style = MaterialTheme.typography.bodyMedium)
                Text(
                    text =
                        when (status) {
                            RelayJobStatus.Off -> stringRes(Res.string.relay_settings_off)
                            RelayJobStatus.Defaults -> stringRes(Res.string.default_relays)
                            is RelayJobStatus.Problems -> status.text()
                            else -> state.relays(job).size.toString()
                        },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (status is RelayJobStatus.Problems) status.color() else MaterialTheme.colorScheme.grayText,
                )
            }
        }
    }
}

@Composable
internal fun ConnectedRow(
    connected: Int,
    wanted: Int,
    actions: RelaySettingsActions,
) {
    RowGroup {
        GroupRow(onClick = actions.openConnected) {
            RowText(
                title = stringRes(Res.string.relay_settings_connected_now),
                line = pluralStringRes(Res.plurals.relay_settings_connected_count, wanted, connected, wanted),
                modifier = Modifier.weight(1f),
            )
            Icon(MaterialSymbols.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.grayText)
        }
    }
}
