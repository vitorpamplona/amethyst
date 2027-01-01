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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.devtools.RelayDiagnosticsViewModel
import com.vitorpamplona.amethyst.commons.devtools.RelayTrafficLog
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.devtools_console_clear
import com.vitorpamplona.amethyst.commons.resources.pause
import com.vitorpamplona.amethyst.commons.resources.relay_active_subscriptions
import com.vitorpamplona.amethyst.commons.resources.relay_count_subscriptions
import com.vitorpamplona.amethyst.commons.resources.relay_diagnostics_no_log
import com.vitorpamplona.amethyst.commons.resources.relay_diagnostics_no_subscriptions
import com.vitorpamplona.amethyst.commons.resources.relay_diagnostics_open_console
import com.vitorpamplona.amethyst.commons.resources.relay_diagnostics_tab_overview
import com.vitorpamplona.amethyst.commons.resources.relay_diagnostics_tab_traffic
import com.vitorpamplona.amethyst.commons.resources.relay_diagnostics_title
import com.vitorpamplona.amethyst.commons.resources.relay_diagnostics_traffic_empty
import com.vitorpamplona.amethyst.commons.resources.relay_diagnostics_traffic_paused
import com.vitorpamplona.amethyst.commons.resources.relay_error_messages
import com.vitorpamplona.amethyst.commons.resources.relay_latency_title
import com.vitorpamplona.amethyst.commons.resources.relay_outbox_events
import com.vitorpamplona.amethyst.commons.resources.relay_req_subscriptions
import com.vitorpamplona.amethyst.commons.resources.resume
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.keyboardScrollable
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.devtools.FrameRow
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.SectionHeader
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.RelayLatencyCard
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.IRelayDebugMessage
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource

/** How often the screen reads the client again: subscriptions open and close by the second. */
private const val REFRESH_MS = 2_000L

/**
 * What the app holds open with one relay at one moment. A data class so a read that finds nothing
 * new equals the last one and the screen skips the redraw. [messages] pairs each message with a
 * list key unique within the read.
 */
@Immutable
private data class RelayActivity(
    val reqs: List<Pair<String, List<Filter>>>,
    val counts: List<Pair<String, List<Filter>>>,
    val outbox: Set<HexKey>,
    val messages: List<Pair<String, IRelayDebugMessage>>,
)

/**
 * What the app is doing with one relay right now: how fast it answers, the subscriptions and
 * unsent events it holds there, and what the relay said back. For people chasing a problem; the
 * relay's page and its settings stay free of it. Overview reads the client again every
 * [REFRESH_MS]; Traffic shows every frame exchanged with the relay while the page is open.
 */
@Composable
fun RelayDiagnosticsScreen(
    url: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val relay = remember(url) { RelayUrlNormalizer.normalizeOrNull(url) } ?: return

    // Every frame the app's pool exchanges with this relay. Recorded only while the Traffic tab is
    // on screen and not paused: listening takes the whole pool off its fast EVENT path, so the
    // Overview tab, a paused log and an app in the background cost nothing.
    // Kept with the back-stack entry, so a trip to the Relay Console or a tab switch keeps it all.
    val model: RelayDiagnosticsViewModel = rememberViewModel(key = "relayDiagnostics:${relay.url}") { RelayDiagnosticsViewModel(relay) }
    val traffic = model.traffic
    val overviewList = rememberLazyListState()
    val trafficList = rememberLazyListState()
    val client = accountViewModel.account.client
    val trafficPaused by traffic.paused.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableIntStateOf(DiagnosticsTab.OVERVIEW.ordinal) }

    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow
        .collectAsState()
    val recording = tab == DiagnosticsTab.TRAFFIC.ordinal && !trafficPaused && lifecycle.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(traffic, client, recording) {
        if (recording) traffic.record(client)
    }

    Scaffold(
        topBar = {
            TopBarWithBackButton(
                caption = stringRes(Res.string.relay_diagnostics_title, relay.displayUrl()),
                nav = nav,
                actions = {
                    if (tab == DiagnosticsTab.TRAFFIC.ordinal) {
                        IconButton(onClick = { traffic.setPaused(!trafficPaused) }) {
                            if (trafficPaused) {
                                Icon(MaterialSymbols.PlayArrow, contentDescription = stringRes(Res.string.resume))
                            } else {
                                Icon(MaterialSymbols.Pause, contentDescription = stringRes(Res.string.pause))
                            }
                        }
                        IconButton(onClick = traffic::clear) {
                            Icon(MaterialSymbols.DeleteSweep, contentDescription = stringRes(Res.string.devtools_console_clear))
                        }
                    }
                    IconButton(onClick = { nav.nav(Route.DevToolsRelayConsole(relay.url)) }) {
                        Icon(MaterialSymbols.Terminal, contentDescription = stringRes(Res.string.relay_diagnostics_open_console))
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).consumeWindowInsets(pad).fillMaxSize()) {
            SecondaryTabRow(
                selectedTabIndex = tab,
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onBackground,
            ) {
                DiagnosticsTab.entries.forEach { entry ->
                    Tab(
                        selected = tab == entry.ordinal,
                        onClick = { tab = entry.ordinal },
                        text = { Text(stringRes(entry.label)) },
                    )
                }
            }
            when (DiagnosticsTab.entries[tab]) {
                DiagnosticsTab.OVERVIEW -> OverviewTab(relay, model, overviewList, accountViewModel, nav)
                DiagnosticsTab.TRAFFIC -> TrafficTab(traffic, trafficPaused, trafficList)
            }
        }
    }
}

private enum class DiagnosticsTab(
    val label: StringResource,
) {
    OVERVIEW(Res.string.relay_diagnostics_tab_overview),
    TRAFFIC(Res.string.relay_diagnostics_tab_traffic),
}

/** Response times, what the app holds open there, and what the relay complained about. */
@Composable
private fun OverviewTab(
    relay: NormalizedRelayUrl,
    model: RelayDiagnosticsViewModel,
    listState: LazyListState,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    // Cards the user opened. While any is open the list holds still, so what they read and tap stays put.
    val openCards = model.openCards
    val activity by rememberRelayActivity(relay, accountViewModel, paused = openCards.isNotEmpty())

    val healthStore = accountViewModel.host.relayHealth
    val latency =
        healthStore
            ?.latencySnapshots
            ?.collectAsStateWithLifecycle()
            ?.value
            ?.get(relay)
            ?.takeIf { it.samples.isNotEmpty() }
    val slow =
        healthStore
            ?.slowRelays
            ?.collectAsStateWithLifecycle()
            ?.value
            ?.get(relay)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (latency != null) {
            item { SectionHeader(stringRes(Res.string.relay_latency_title)) }
            item { RelayLatencyCard(latency, slow) }
        }

        item { SectionHeader(stringRes(Res.string.relay_active_subscriptions)) }
        if (activity.reqs.isEmpty() && activity.counts.isEmpty() && activity.outbox.isEmpty()) {
            item { Quiet(stringRes(Res.string.relay_diagnostics_no_subscriptions)) }
        }
        if (activity.reqs.isNotEmpty()) {
            item { GroupLabel(stringRes(Res.string.relay_req_subscriptions, activity.reqs.size), MaterialTheme.colorScheme.primary) }
            items(activity.reqs, key = { "req_${it.first}" }) { (subId, filters) ->
                val key = "req_$subId"
                SubscriptionCard(
                    subId = subId,
                    filters = filters,
                    expanded = key in openCards,
                    onToggle = { model.toggleCard(key) },
                    accountViewModel = accountViewModel,
                    nav = nav,
                )
            }
        }
        if (activity.counts.isNotEmpty()) {
            item { GroupLabel(stringRes(Res.string.relay_count_subscriptions, activity.counts.size), MaterialTheme.colorScheme.secondary) }
            items(activity.counts, key = { "count_${it.first}" }) { (subId, filters) ->
                val key = "count_$subId"
                SubscriptionCard(
                    subId = subId,
                    filters = filters,
                    expanded = key in openCards,
                    onToggle = { model.toggleCard(key) },
                    accountViewModel = accountViewModel,
                    nav = nav,
                )
            }
        }
        if (activity.outbox.isNotEmpty()) {
            item { GroupLabel(stringRes(Res.string.relay_outbox_events, activity.outbox.size), MaterialTheme.colorScheme.tertiary) }
            item { OutboxEventsCard(activity.outbox) }
        }

        item { SectionHeader(stringRes(Res.string.relay_error_messages)) }
        if (activity.messages.isEmpty()) {
            item { Quiet(stringRes(Res.string.relay_diagnostics_no_log)) }
        }
        items(activity.messages, key = { it.first }) { RenderDebugMessage(it.second) }
    }
}

/**
 * The app's frames with this relay as they happen, oldest on top like the Relay Console. Follows
 * new frames only while the reader is at the bottom, so scrolling up to read one holds still.
 */
@Composable
private fun TrafficTab(
    traffic: RelayTrafficLog,
    paused: Boolean,
    listState: LazyListState,
) {
    val frames by traffic.frames.collectAsStateWithLifecycle()
    val atBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - FOLLOW_SLACK
        }
    }
    LaunchedEffect(frames.lastOrNull()?.id) {
        if (frames.isNotEmpty() && atBottom) listState.scrollToItem(frames.lastIndex)
    }

    Column(Modifier.fillMaxSize()) {
        if (paused) {
            Quiet(stringRes(Res.string.relay_diagnostics_traffic_paused), Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        if (frames.isEmpty()) {
            Quiet(stringRes(Res.string.relay_diagnostics_traffic_empty), Modifier.padding(16.dp))
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp).keyboardScrollable(listState),
        ) {
            items(frames, key = { it.id }) { FrameRow(it) }
        }
    }
}

/** How many frames behind the end still counts as "at the bottom": a burst lands several at once. */
private const val FOLLOW_SLACK = 4

@Composable
private fun rememberRelayActivity(
    relay: NormalizedRelayUrl,
    accountViewModel: AccountViewModel,
    paused: Boolean,
): State<RelayActivity> {
    val client = accountViewModel.account.client
    val stats = accountViewModel.host.relayStats

    // The order each subscription first showed up in: a new one goes to the bottom instead of
    // pushing the others down under the user's finger.
    val firstSeen = remember(relay) { mutableMapOf<String, Int>() }

    fun <T> Map<String, T>.inSeenOrder(): List<Pair<String, T>> =
        entries
            .map { it.key to it.value }
            .sortedBy { (subId, _) -> firstSeen.getOrPut(subId) { firstSeen.size } }

    fun read(): RelayActivity {
        val keys = HashSet<String>()
        return RelayActivity(
            reqs = client.activeRequests(relay).inSeenOrder(),
            counts = client.activeCounts(relay).inSeenOrder(),
            outbox = client.activeOutboxCache(relay),
            messages =
                stats
                    .get(relay)
                    .messages
                    .snapshot()
                    .values
                    .sortedByDescending { it.time }
                    .map { msg ->
                        // The messages carry no id: time plus identity, made unique if two collide.
                        var key = "msg_${msg.time}_${msg.hashCode()}"
                        while (!keys.add(key)) key += "+"
                        key to msg
                    },
        )
    }

    // Reads run off the main thread; the state skips a read equal to the last, so an idle relay
    // doesn't redraw the list every tick.
    return produceState(initialValue = remember(relay) { read() }, relay, paused) {
        if (paused) return@produceState
        while (true) {
            value = withContext(Dispatchers.Default) { read() }
            delay(REFRESH_MS)
        }
    }
}

@Composable
private fun GroupLabel(
    text: String,
    color: Color,
) {
    Text(text = text, style = MaterialTheme.typography.labelMedium, color = color)
}

@Composable
private fun Quiet(
    text: String,
    modifier: Modifier = Modifier.padding(horizontal = 12.dp),
) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.grayText,
    )
}
