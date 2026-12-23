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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.finder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.finder.FinderFilter
import com.vitorpamplona.amethyst.commons.relays.finder.RelayFinderState
import com.vitorpamplona.amethyst.commons.relays.finder.RelayFinderViewModel
import com.vitorpamplona.amethyst.commons.relays.finder.RoleFit
import com.vitorpamplona.amethyst.commons.relays.finder.hasFollowSource
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_finder_add_another
import com.vitorpamplona.amethyst.commons.resources.relay_finder_aim_for
import com.vitorpamplona.amethyst.commons.resources.relay_finder_copy_events
import com.vitorpamplona.amethyst.commons.resources.relay_finder_discovering
import com.vitorpamplona.amethyst.commons.resources.relay_finder_done
import com.vitorpamplona.amethyst.commons.resources.relay_finder_empty_body
import com.vitorpamplona.amethyst.commons.resources.relay_finder_empty_body_follows
import com.vitorpamplona.amethyst.commons.resources.relay_finder_empty_filtered
import com.vitorpamplona.amethyst.commons.resources.relay_finder_empty_title
import com.vitorpamplona.amethyst.commons.resources.relay_finder_replacing
import com.vitorpamplona.amethyst.commons.resources.relay_finder_saved_body
import com.vitorpamplona.amethyst.commons.resources.relay_finder_saved_copy_body
import com.vitorpamplona.amethyst.commons.resources.relay_finder_saved_title
import com.vitorpamplona.amethyst.commons.resources.relay_finder_show_all
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.layouts.FeedContentMaxWidth
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalScreenLayout
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.icon
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.shortRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.TabRowHeight
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.launch

/**
 * The Relay Finder (plan §5, mockup D): candidates for [role] from the follows' lists, the relays
 * the app knows and NIP-66 monitors, rated against what the role needs, best fit first; the relays
 * already in the role come last, with their latest Checkup verdict. [replacing] is the relay a
 * Checkup problem wants gone; null when the user is adding.
 */
@Composable
fun RelayFinderScreen(
    role: RelayRole,
    replacing: String?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    var current by rememberSaveable { mutableStateOf(role) }
    // The relay being replaced belongs to the role the screen opened on.
    val replacingNow = if (current == role) replacing?.let { RelayUrlNormalizer.normalizeOrNull(it) } else null

    val viewModel =
        rememberViewModel(key = "RelayFinder-${current.name}-${replacingNow?.url}") {
            RelayFinderViewModel(current, replacingNow, accountViewModel.relayToolsDeps, accountViewModel.relayCheckup)
        }
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The account's last Checkup, read only: it tells how the relays already in the list are doing.
    val checkup by accountViewModel.relayCheckup.state.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<NormalizedRelayUrl?>(null) }
    var failed by remember { mutableStateOf<NormalizedRelayUrl?>(null) }

    Scaffold(
        topBar = { TopBarWithBackButton(stringRes(current.finderTitle()), nav) },
    ) { padding ->
        RelayFinderContent(
            state = state,
            padding = padding,
            roles = remember(role) { if (role in FinderRoleOrder) FinderRoleOrder else FinderRoleOrder + role },
            saveFailed = failed,
            checkupResults = checkup.relays,
            onRole = { current = it },
            onToggle = viewModel::toggle,
            onTest = viewModel::test,
            onShown = viewModel::shown,
            onAtTop = viewModel::onAtTop,
            onUse = { relay ->
                failed = null
                scope.launch {
                    if (viewModel.use(relay)) saved = relay else failed = relay
                }
            },
            onDetails = { nav.nav(Route.RelayInfo(it.url)) },
            accountViewModel = accountViewModel,
            nav = nav,
        )
    }

    saved?.let { relay ->
        SavedDialog(
            relay = relay,
            role = current,
            replacing = replacingNow,
            onCopy = {
                saved = null
                nav.popBack()
                nav.nav(Route.RelayMove(to = relay.url, from = replacingNow?.url, roles = listOf(current)))
            },
            onAddAnother = { saved = null },
            onDone = {
                saved = null
                nav.popBack()
            },
        )
    }
}

/** Whether Relay Move can copy the user's events to a new relay of [role]. */
private fun RelayRole.canCopyEvents() = holdsUserData && this != RelayRole.LOCAL

@Composable
private fun SavedDialog(
    relay: NormalizedRelayUrl,
    role: RelayRole,
    replacing: NormalizedRelayUrl?,
    onCopy: () -> Unit,
    onAddAnother: () -> Unit,
    onDone: () -> Unit,
) {
    val copy = role.canCopyEvents()
    AlertDialog(
        onDismissRequest = onAddAnother,
        title = { Text(stringRes(Res.string.relay_finder_saved_title)) },
        text = {
            Text(stringRes(if (copy) Res.string.relay_finder_saved_copy_body else Res.string.relay_finder_saved_body, relay.displayUrl()))
        },
        confirmButton = {
            if (copy) {
                Button(onClick = onCopy) { Text(stringRes(Res.string.relay_finder_copy_events)) }
            } else {
                Button(onClick = onDone) { Text(stringRes(Res.string.relay_finder_done)) }
            }
        },
        dismissButton = {
            Row {
                if (replacing == null) {
                    TextButton(onClick = onAddAnother) { Text(stringRes(Res.string.relay_finder_add_another)) }
                }
                if (copy) {
                    TextButton(onClick = onDone) { Text(stringRes(Res.string.relay_finder_done)) }
                }
            }
        },
    )
}

/** The Finder's body for a [state]; stateless so it renders the same in the app and in tests. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RelayFinderContent(
    state: RelayFinderState,
    padding: PaddingValues,
    roles: List<RelayRole>,
    saveFailed: NormalizedRelayUrl?,
    checkupResults: ImmutableMap<NormalizedRelayUrl, RelayResult> = persistentMapOf(),
    onRole: (RelayRole) -> Unit,
    onToggle: (FinderFilter) -> Unit,
    onTest: (NormalizedRelayUrl) -> Unit,
    onShown: (NormalizedRelayUrl) -> Unit,
    onAtTop: (Boolean) -> Unit,
    onUse: (NormalizedRelayUrl) -> Unit,
    onDetails: (NormalizedRelayUrl) -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val wide = LocalScreenLayout.current.isLargeScreen
    val sidePadding = if (wide) 24.dp else 12.dp
    val fresh = state.candidates.filter { !it.inMyList }
    val mine = state.candidates.filter { it.inMyList }

    Column(Modifier.fillMaxSize().padding(padding)) {
        // Replacing a relay fixes the role: the tabs would only offer a way out of the task.
        if (state.replacing == null && roles.size > 1) {
            RoleTabs(roles, state.role, onRole)
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val listState = rememberLazyListState()
            LaunchedEffect(listState, onAtTop) {
                // The explainer and the filters are the first two items.
                snapshotFlow { listState.firstVisibleItemIndex < 2 && !listState.isScrollInProgress }.collect { onAtTop(it) }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.widthIn(max = FeedContentMaxWidth).fillMaxSize(),
                contentPadding = PaddingValues(start = sidePadding, end = sidePadding, top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "explainer") { Explainer(state) }

                item(key = "filters") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FinderFilter.entries.forEach { filter ->
                            val selected = filter in state.filters
                            FilterChip(
                                selected = selected,
                                onClick = { onToggle(filter) },
                                label = { Text(stringRes(filter.label())) },
                                leadingIcon =
                                    if (selected) {
                                        { Icon(symbol = MaterialSymbols.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                    } else {
                                        null
                                    },
                            )
                        }
                    }
                }

                if (state.loading && state.candidates.isEmpty()) {
                    item(key = "loading") {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }

                // The list is ranked: the first good fit is the one we would pick, once its check says so too.
                val best = if (state.settled) fresh.firstOrNull { it.result != null && (it.fit == RoleFit.GREAT || it.fit == RoleFit.GOOD) }?.relay else null
                items(fresh, key = { it.relay.url }) { candidate ->
                    LaunchedEffect(candidate.relay) { onShown(candidate.relay) }
                    RelayCandidateCard(
                        bestMatch = candidate.relay == best,
                        candidate = candidate,
                        role = state.role,
                        replacing = state.replacing != null,
                        saveFailed = saveFailed == candidate.relay,
                        onUse = { onUse(candidate.relay) },
                        onTest = { onTest(candidate.relay) },
                        onDetails = { onDetails(candidate.relay) },
                        accountViewModel = accountViewModel,
                        nav = nav,
                    )
                }

                if (state.discovering) {
                    item(key = "discovering") {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
                            // The track keeps a full ring on screen while the arc is short.
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                stringRes(Res.string.relay_finder_discovering),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.grayText,
                            )
                        }
                    }
                }

                if (!state.loading && !state.discovering && fresh.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(filtered = state.totalCandidates > mine.size, fromFollowsOnly = state.role.hasFollowSource(), onShowAll = { state.filters.forEach(onToggle) })
                    }
                }

                if (mine.isNotEmpty()) {
                    item(key = "in-your-list") {
                        InYourListSection(
                            relays = mine,
                            role = state.role,
                            checkupResults = checkupResults,
                            onTest = onTest,
                            onDetails = onDetails,
                        )
                    }
                }
            }
        }
    }
}

/** The roles as tabs: picking one swaps the whole list, unlike the filters, which narrow it. */
@Composable
private fun RoleTabs(
    roles: List<RelayRole>,
    selected: RelayRole,
    onRole: (RelayRole) -> Unit,
) {
    SecondaryScrollableTabRow(
        selectedTabIndex = roles.indexOf(selected).coerceAtLeast(0),
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        modifier = TabRowHeight,
        edgePadding = 8.dp,
    ) {
        roles.forEach { role ->
            Tab(
                selected = role == selected,
                onClick = { if (role != selected) onRole(role) },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(role.icon(), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringRes(role.shortRes()))
                    }
                },
            )
        }
    }
}

@Composable
private fun Explainer(state: RelayFinderState) {
    val replacing = state.replacing
    val good = stringRes(state.role.finderGoodRelay())
    val rest =
        if (replacing != null) {
            stringRes(Res.string.relay_finder_replacing, replacing.displayUrl())
        } else {
            val ideal = state.role.idealCount
            if (ideal != null) {
                pluralStringRes(Res.plurals.relay_finder_aim_for, state.inRole, state.inRole, ideal)
            } else {
                stringRes(state.role.finderPick())
            }
        }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(good, style = MaterialTheme.typography.bodyMedium)
            Text(
                rest,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun EmptyState(
    filtered: Boolean,
    fromFollowsOnly: Boolean,
    onShowAll: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (filtered) {
            Text(stringRes(Res.string.relay_finder_empty_filtered), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            TextButton(onClick = onShowAll) { Text(stringRes(Res.string.relay_finder_show_all)) }
        } else {
            Text(stringRes(Res.string.relay_finder_empty_title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.size(6.dp))
            Text(
                // A list the follows publish is recommended from their lists alone: no monitors to blame.
                stringRes(if (fromFollowsOnly) Res.string.relay_finder_empty_body_follows else Res.string.relay_finder_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.grayText,
                textAlign = TextAlign.Center,
            )
        }
    }
}
