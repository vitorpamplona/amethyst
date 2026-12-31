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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_active_subscriptions
import com.vitorpamplona.amethyst.commons.resources.relay_count_subscriptions
import com.vitorpamplona.amethyst.commons.resources.relay_diagnostics_no_log
import com.vitorpamplona.amethyst.commons.resources.relay_diagnostics_no_subscriptions
import com.vitorpamplona.amethyst.commons.resources.relay_diagnostics_open_console
import com.vitorpamplona.amethyst.commons.resources.relay_diagnostics_title
import com.vitorpamplona.amethyst.commons.resources.relay_error_messages
import com.vitorpamplona.amethyst.commons.resources.relay_latency_title
import com.vitorpamplona.amethyst.commons.resources.relay_outbox_events
import com.vitorpamplona.amethyst.commons.resources.relay_req_subscriptions
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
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
import kotlinx.coroutines.delay

/** How often the screen reads the client again: subscriptions open and close by the second. */
private const val REFRESH_MS = 2_000L

/** What the app holds open with one relay at one moment. */
@Immutable
private class RelayActivity(
    val reqs: List<Pair<String, List<Filter>>>,
    val counts: List<Pair<String, List<Filter>>>,
    val outbox: Set<HexKey>,
    val messages: List<IRelayDebugMessage>,
)

/**
 * What the app is doing with one relay right now: how fast it answers, the subscriptions and
 * unsent events it holds there, and what the relay said back. For people chasing a problem; the
 * relay's page and its settings stay free of it. Reads the client again every [REFRESH_MS].
 */
@Composable
fun RelayDiagnosticsScreen(
    url: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val relay = remember(url) { RelayUrlNormalizer.normalizeOrNull(url) } ?: return
    // Cards the user opened. While any is open the list holds still, so what they read and tap stays put.
    val openCards = remember(relay) { mutableStateListOf<String>() }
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

    Scaffold(
        topBar = { TopBarWithBackButton(caption = stringRes(Res.string.relay_diagnostics_title, relay.displayUrl()), nav = nav) },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.padding(pad).consumeWindowInsets(pad).fillMaxSize(),
            contentPadding = PaddingValues(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                OutlinedButton(onClick = { nav.nav(Route.DevToolsRelayConsole(relay.url)) }) {
                    Icon(MaterialSymbols.Terminal, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringRes(Res.string.relay_diagnostics_open_console))
                }
            }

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
                        onToggle = { if (!openCards.remove(key)) openCards.add(key) },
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
                        onToggle = { if (!openCards.remove(key)) openCards.add(key) },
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
            items(activity.messages) { RenderDebugMessage(it) }
        }
    }
}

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

    fun read() =
        RelayActivity(
            reqs = client.activeRequests(relay).inSeenOrder(),
            counts = client.activeCounts(relay).inSeenOrder(),
            outbox = client.activeOutboxCache(relay),
            messages =
                stats
                    .get(relay)
                    .messages
                    .snapshot()
                    .values
                    .sortedByDescending { it.time },
        )
    return produceState(initialValue = remember(relay) { read() }, relay, paused) {
        if (paused) return@produceState
        value = read()
        while (true) {
            delay(REFRESH_MS)
            value = read()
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
private fun Quiet(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = 12.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.grayText,
    )
}
