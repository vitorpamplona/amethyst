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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.entries
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_select_relay
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/*
 * Screen A2: the same report on a large screen. The sections the phone shows sit on the left; the
 * relay a row opens shows beside them instead of on its own screen, or under them when the pane
 * is too narrow for both.
 */

private val ReportPaneWidth = 400.dp
private val SectionsMaxWidth = 640.dp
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
    // The most urgent relay until the user picks one.
    val selected =
        selectedUrl?.let { NormalizedRelayUrl(it) }?.takeIf { it in state.relays }
            ?: remember(state) { state.entries().firstOrNull()?.relay }
    // A row opens its relay in the side pane, not a new screen.
    val paneActions = remember(actions) { actions.withOpenReport { selectedUrl = it.url } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= SideBySideMinWidth) {
            Row(Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.weight(1f).widthIn(max = SectionsMaxWidth).fillMaxHeight(),
                    contentPadding = contentPadding,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    sectionItems(state, paneActions, iconOf, onStart, selected)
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
                sectionItems(state, paneActions, iconOf, onStart, selected)
                reportPaneItems(state, selected, actions, iconOf, latency)
            }
        }
    }
}

private fun LazyListScope.sectionItems(
    state: RelayCheckupState,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
    onStart: () -> Unit,
    selected: NormalizedRelayUrl?,
) {
    state.failure?.let { failure -> item(key = "failure") { CheckupFailureCard(failure, actions, onStart) } }
    if (state.relays.isNotEmpty()) reportSections(state, actions, iconOf, selected)
    advancedItems(actions)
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
        relayReportItems(selected, state.relays[selected], actions, iconOf, latency, showHero = true, isSnoozed = { state.isSnoozed(selected, it) }, sent = state.sent[selected])
    }
}
