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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckupPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_metered_confirm
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_metered_warning
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_run_again
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_stop
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_title
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalScreenLayout
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.MobileDataConfirmDialog
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/** The narrowest the phone layout grows to on a large screen while there is no matrix to show. */
private val SingleColumnMaxWidth = 640.dp

/**
 * The Relay Checkup (plan §4): every relay in every list, tested for the job the list gives it.
 * Phone windows get the report grouped by role (A1), large ones the relay x role matrix (A2), and
 * both the running view (B) while a check goes.
 */
@Composable
fun RelayCheckupScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val checkup = accountViewModel.relayCheckup
    val state by checkup.state.collectAsStateWithLifecycle()
    val isMetered by accountViewModel.settings.isMobileOrMeteredConnection.collectAsStateWithLifecycle()
    val actions = rememberRelayCheckupActions(checkup, nav)
    val healthStore = accountViewModel.host.relayHealth
    val nip11Cache = LocalCache.appHost.nip11Cache

    RelayCheckupScaffold(
        state = state,
        isMetered = isMetered,
        actions = actions,
        nav = nav,
        iconOf = { nip11Cache.getFromCache(it).icon },
        latency = { RelayLatencySection(it, healthStore) },
    )
}

@Composable
internal fun RelayCheckupScaffold(
    state: RelayCheckupState,
    isMetered: Boolean,
    actions: RelayCheckupActions,
    nav: INav,
    iconOf: RelayIconUrl,
    latency: @Composable (NormalizedRelayUrl) -> Unit = {},
) {
    var askMobileData by remember { mutableStateOf(false) }
    val start = { if (isMetered) askMobileData = true else actions.start() }
    val isLargeScreen = LocalScreenLayout.current.isLargeScreen
    val running = state.phase == CheckupPhase.RUNNING
    val hasReport = state.relays.isNotEmpty()

    Scaffold(
        topBar = {
            TopBarWithBackButton(caption = stringRes(Res.string.relay_checkup_title), nav = nav) {
                if (isLargeScreen && hasReport && !running) AttentionPill(state)
                if (running) {
                    TextButton(onClick = actions.stop) { Text(stringRes(Res.string.relay_checkup_stop)) }
                } else if (hasReport || state.failure != null) {
                    TextButton(onClick = start) { Text(stringRes(Res.string.relay_checkup_run_again)) }
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            when {
                running -> {
                    Box(Modifier.widthIn(max = SingleColumnMaxWidth)) {
                        CheckupRunningList(state, actions, iconOf, CheckupScreenPadding)
                    }
                }

                !hasReport && state.failure == null -> {
                    Box(Modifier.widthIn(max = SingleColumnMaxWidth)) {
                        LazyColumn(contentPadding = CheckupScreenPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            item(key = "intro") { CheckupIntro(start) }
                            advancedItems(actions)
                        }
                    }
                }

                isLargeScreen && hasReport -> {
                    CheckupWide(state, actions, iconOf, latency, start, CheckupScreenPadding)
                }

                else -> {
                    Box(Modifier.widthIn(max = SingleColumnMaxWidth)) {
                        CheckupReportList(state, actions, iconOf, start, CheckupScreenPadding)
                    }
                }
            }
        }
    }

    if (askMobileData) {
        MobileDataConfirmDialog(
            onConfirm = {
                askMobileData = false
                actions.start()
            },
            onDismiss = { askMobileData = false },
            message = Res.string.relay_checkup_metered_warning,
            confirmLabel = Res.string.relay_checkup_metered_confirm,
        )
    }
}
