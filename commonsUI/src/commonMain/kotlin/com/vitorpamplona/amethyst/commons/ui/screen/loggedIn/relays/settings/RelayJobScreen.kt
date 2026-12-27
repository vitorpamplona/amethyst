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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip11RelayInfo.loadRelayInfo
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.settings.RelayJob
import com.vitorpamplona.amethyst.commons.relays.settings.RelaySuggestion
import com.vitorpamplona.amethyst.commons.relays.settings.isKept
import com.vitorpamplona.amethyst.commons.relays.settings.issueOf
import com.vitorpamplona.amethyst.commons.relays.settings.relaySuggestions
import com.vitorpamplona.amethyst.commons.relays.settings.verdictOf
import com.vitorpamplona.amethyst.commons.relays.ui.RelayCountResult
import com.vitorpamplona.amethyst.commons.relays.ui.RelayDragState
import com.vitorpamplona.amethyst.commons.relays.ui.RelayEventCountRow
import com.vitorpamplona.amethyst.commons.relays.ui.draggableRelayItem
import com.vitorpamplona.amethyst.commons.relays.ui.relayDragHandle
import com.vitorpamplona.amethyst.commons.relays.ui.rememberRelayDragState
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add
import com.vitorpamplona.amethyst.commons.resources.local_relay_everything_explainer
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_list
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_kept
import com.vitorpamplona.amethyst.commons.resources.relay_reorder
import com.vitorpamplona.amethyst.commons.resources.relay_settings_add_named
import com.vitorpamplona.amethyst.commons.resources.relay_settings_count_of_ideal
import com.vitorpamplona.amethyst.commons.resources.relay_settings_find_more
import com.vitorpamplona.amethyst.commons.resources.relay_settings_no_relays
import com.vitorpamplona.amethyst.commons.resources.relay_settings_reason_default
import com.vitorpamplona.amethyst.commons.resources.relay_settings_reason_yours
import com.vitorpamplona.amethyst.commons.resources.relay_settings_relay_count
import com.vitorpamplona.amethyst.commons.resources.relay_settings_remove_named
import com.vitorpamplona.amethyst.commons.resources.relay_settings_suggested
import com.vitorpamplona.amethyst.commons.resources.relay_settings_use_defaults
import com.vitorpamplona.amethyst.commons.resources.relay_settings_using_defaults
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.PaidRelayIcon
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.color
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.labelRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.DefaultRelaysDialog
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.RelayLatencyLine
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.RelayUrlEditField
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.TorRelayBadge
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.local.LocalRelaySyncEntry
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl

/** One job and the relays that do it: take one out, put one in, change their order. */
@Composable
fun RelayJobScreen(
    job: RelayJob,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val editor = accountViewModel.relaySettings
    val state by rememberRelaySettingsState(accountViewModel)
    val actions = rememberRelaySettingsActions(accountViewModel, nav)
    val relays = state.relays(job)
    val counts = rememberRelayJobCounts(job, relays, accountViewModel)
    val itemCount by rememberUpdatedState(relays.size)
    val drag =
        rememberRelayDragState(
            onMove = remember(job, actions) { { from, to -> actions.move(job, from, to) } },
            itemCount = remember { { itemCount } },
        )
    val role = job.role
    LaunchedEffect(job, drag.isDragging) { actions.drag(job, drag.isDragging) }

    Scaffold(
        topBar = {
            TopBarWithBackButton(caption = stringRes(job.nameRes()), nav = nav) {
                if (role != null && role != RelayRole.TRUSTED && relays.isNotEmpty()) {
                    TextButton(onClick = { actions.check(listOf(job)) }) { Text(stringRes(Res.string.relay_checkup_check_list)) }
                }
            }
        },
        snackbarHost = { RelayEditSnackbarHost(editor) },
    ) { pad ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .consumeWindowInsets(pad)
                .imePaddingSafe(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier
                    .widthIn(max = SettingsColumnMaxWidth)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState(), enabled = !drag.isDragging)
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            ) {
                JobHeading(job, relays.size)
                RowGroup {
                    relays.forEachIndexed { index, relay ->
                        key(relay) {
                            MemberRow(job, relay, index, drag, relays.size > 1, counts[relay], state, actions, accountViewModel)
                        }
                    }
                }
                if (relays.isEmpty()) NobodyDoesIt(job, state)
                if (job == RelayJob.LOCAL && relays.isNotEmpty()) {
                    Text(
                        text = stringRes(Res.string.local_relay_everything_explainer),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.grayText,
                    )
                    LocalRelaySyncEntry(sync = accountViewModel.account.localRelaySync, onOpen = { nav.nav(Route.LocalRelaySync) })
                }
                Suggestions(job, state, actions)
                RelayUrlEditField(
                    onNewRelay = { actions.add(job, it) },
                    modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                    accountViewModel = accountViewModel,
                    nav = nav,
                )
                JobButtons(job, actions)
            }
        }
    }
}

@Composable
private fun JobHeading(
    job: RelayJob,
    count: Int,
) {
    Text(
        text = stringRes(job.explanationRes()),
        modifier = Modifier.padding(horizontal = 4.dp),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.grayText,
    )
    val ideal = job.idealCount
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            // "8 of 3" would read as a mistake.
            text = if (ideal != null && count <= ideal) stringRes(Res.string.relay_settings_count_of_ideal, count, ideal) else pluralStringRes(Res.plurals.relay_settings_relay_count, count, count),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        job.nostrNameRes()?.let { Text(stringRes(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.grayText) }
    }
}

/** An empty list: whether the app has its own relays for the job, and which. */
@Composable
private fun NobodyDoesIt(
    job: RelayJob,
    state: RelaySettingsUiState,
) {
    val defaults = state.defaults(job)
    RowGroup {
        GroupRow {
            RowText(
                title = stringRes(if (defaults.isEmpty()) Res.string.relay_settings_no_relays else Res.string.relay_settings_using_defaults),
                line = defaults.takeIf { it.isNotEmpty() }?.joinToString { it.displayUrl() },
            )
        }
    }
}

@Composable
private fun MemberRow(
    job: RelayJob,
    relay: NormalizedRelayUrl,
    index: Int,
    drag: RelayDragState,
    canDrag: Boolean,
    counts: RelayCountResult?,
    state: RelaySettingsUiState,
    actions: RelaySettingsActions,
    accountViewModel: AccountViewModel,
) {
    val issue = state.checkup.issueOf(relay, job)
    val verdict = state.checkup.verdictOf(relay, job)
    val info by loadRelayInfo(relay)

    Column(
        Modifier
            .fillMaxWidth()
            .draggableRelayItem(index, drag)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (canDrag) {
                Icon(
                    MaterialSymbols.DragIndicator,
                    contentDescription = stringRes(Res.string.relay_reorder),
                    modifier = Modifier.relayDragHandle(index, drag).padding(horizontal = 6.dp, vertical = 12.dp).size(20.dp),
                    tint = MaterialTheme.colorScheme.grayText,
                )
            } else {
                Spacer(Modifier.size(12.dp))
            }
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { actions.openRelay(relay) }
                    .heightIn(min = 52.dp)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RelayFace(relay, 40.dp)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = relay.displayUrl(),
                            modifier = Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (info.limitation?.payment_required == true) PaidRelayIcon()
                        // The app never connects to a blocked relay, over Tor or not.
                        if (job != RelayJob.BLOCKED &&
                            accountViewModel.host.torRelayEvaluation.value
                                .useTor(relay)
                        ) {
                            TorRelayBadge()
                        }
                    }
                    if (verdict != null) {
                        val kept = state.checkup.isKept(relay, job)
                        Text(
                            text = stringRes(verdict.labelRes()) + if (kept) " · " + stringRes(Res.string.relay_checkup_kept) else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (kept) MaterialTheme.colorScheme.grayText else verdict.status.color(),
                        )
                    }
                    RelayLatencyLine(relay, accountViewModel.host.relayHealth, showSlowChip = issue == null)
                    RelayEventCountRow(counts, Modifier.padding(top = 4.dp))
                }
            }
            val remove = stringRes(Res.string.relay_settings_remove_named, relay.displayUrl())
            IconButton(onClick = { actions.remove(job, relay) }) {
                Icon(MaterialSymbols.Close, contentDescription = remove, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.grayText)
            }
        }
        if (issue != null) RelayIssueFix(issue, state, actions, Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 6.dp))
    }
}

@Composable
private fun Suggestions(
    job: RelayJob,
    state: RelaySettingsUiState,
    actions: RelaySettingsActions,
) {
    val suggestions = remember(state, job) { relaySuggestions(job, state.lists, state.checkup) }
    // Enough is enough: a relay past the recommended count costs battery and data.
    if (suggestions.isEmpty() || state.relays(job).size >= (job.idealCount ?: Int.MAX_VALUE)) return
    GroupTitle(stringRes(Res.string.relay_settings_suggested))
    RowGroup { suggestions.forEach { key(it.relay) { SuggestionRow(job, it, actions) } } }
}

@Composable
private fun SuggestionRow(
    job: RelayJob,
    suggestion: RelaySuggestion,
    actions: RelaySettingsActions,
) {
    val relay = suggestion.relay
    GroupRow(onClick = { actions.openRelay(relay) }) {
        RelayFace(relay, 40.dp)
        RowText(
            title = relay.displayUrl(),
            line = stringRes(if (suggestion.alreadyYours) Res.string.relay_settings_reason_yours else Res.string.relay_settings_reason_default),
            modifier = Modifier.weight(1f),
        )
        val label = stringRes(Res.string.relay_settings_add_named, relay.displayUrl())
        OutlinedButton(onClick = { actions.add(job, relay) }, modifier = Modifier.semantics { contentDescription = label }) { Text(stringRes(Res.string.add)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JobButtons(
    job: RelayJob,
    actions: RelaySettingsActions,
) {
    var askDefaults by remember { mutableStateOf(false) }
    val role = job.role

    Spacer(Modifier.height(8.dp))
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        if (role != null && role.findable) {
            TextButton(onClick = { actions.checkup.findRelay(role) }) { Text(stringRes(Res.string.relay_settings_find_more)) }
        }
        if (job.defaults.isNotEmpty()) {
            TextButton(onClick = { askDefaults = true }) { Text(stringRes(Res.string.relay_settings_use_defaults)) }
        }
    }

    if (askDefaults) {
        DefaultRelaysDialog(
            defaults = job.defaults,
            onDismiss = { askDefaults = false },
            onConfirm = {
                askDefaults = false
                actions.useDefaults(job)
            },
        )
    }
}
