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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.active_subs_title
import com.vitorpamplona.amethyst.commons.resources.relay_settings_connected_count
import com.vitorpamplona.amethyst.commons.resources.relay_settings_connected_explainer
import com.vitorpamplona.amethyst.commons.resources.relay_settings_connected_now
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.BasicRelaySetupInfoDialog
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.ConnectionLimitCard
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.connected.ConnectedRelayListViewModel
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.HorzHalfVertPadding
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/** Every relay the app uses now, the user's own or not, busiest first, with the people it asks each for. */
@Composable
fun ConnectedRelaysScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val viewModel: ConnectedRelayListViewModel = rememberViewModel { ConnectedRelayListViewModel() }
    viewModel.init(accountViewModel)
    val wanted by accountViewModel.account.client
        .availableRelaysFlow()
        .collectAsStateWithLifecycle()
    LaunchedEffect(accountViewModel) { viewModel.keepLoaded() }

    val relays by viewModel.relays.collectAsStateWithLifecycle()
    val connected by accountViewModel.account.client
        .connectedRelaysFlow()
        .collectAsStateWithLifecycle()

    val connectionLimit by accountViewModel.host.connectionLimit.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { TopBarWithBackButton(caption = stringRes(Res.string.relay_settings_connected_now), nav = nav) },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                Column(Modifier.padding(horizontal = 8.dp)) {
                    ConnectionLimitCard(connectionLimit, Modifier.padding(bottom = 16.dp))
                    Column(Modifier.padding(horizontal = 12.dp)) {
                        Text(
                            text = pluralStringRes(Res.plurals.relay_settings_connected_count, wanted.size, connected.size, wanted.size),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = stringRes(Res.string.relay_settings_connected_explainer),
                            modifier = Modifier.padding(top = 4.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.grayText,
                        )
                    }
                    TextButton(onClick = { nav.nav(Route.ActiveSubscriptions) }) { Text(stringRes(Res.string.active_subs_title)) }
                }
            }
            items(relays, key = { it.relay.url }) { item ->
                BasicRelaySetupInfoDialog(
                    item,
                    onDelete = null,
                    nip11CachedRetriever = LocalCache.appHost.nip11Cache,
                    modifier = HorzHalfVertPadding,
                    accountViewModel = accountViewModel,
                    nav = nav,
                )
            }
        }
    }
}
