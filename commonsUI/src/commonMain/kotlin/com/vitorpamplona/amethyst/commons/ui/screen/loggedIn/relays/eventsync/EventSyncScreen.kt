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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.eventsync

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.event_sync_title
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.CheckupRelayIcon
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/** Finds the user's events on every relay the app has seen and sends them to the right ones. */
@Composable
fun EventSyncScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val sync = accountViewModel.eventSync
    val isMetered by accountViewModel.settings.isMobileOrMeteredConnection.collectAsStateWithLifecycle()
    val state by sync.syncState.collectAsStateWithLifecycle()
    val activity by sync.liveActivity.collectAsStateWithLifecycle()
    val checkpoint by sync.checkpoint.collectAsStateWithLifecycle()
    val since by sync.sinceSecs.collectAsStateWithLifecycle()
    val until by sync.untilSecs.collectAsStateWithLifecycle()
    val nip11Cache = LocalCache.appHost.nip11Cache

    LaunchedEffect(sync) { sync.loadCheckpoint() }

    val resumable = checkpoint != null
    val actions =
        remember(sync, resumable) {
            EventSyncActions(
                onStart = sync::start,
                onCancel = sync::cancel,
                onResume = if (resumable) sync::resume else null,
                onRangeChange = { newSince, newUntil ->
                    sync.sinceSecs.value = newSince
                    sync.untilSecs.value = newUntil
                },
            )
        }

    Scaffold(
        topBar = { TopBarWithBackButton(stringRes(Res.string.event_sync_title), nav) },
    ) { padding ->
        EventSyncContent(
            state = state,
            activity = activity,
            actions = actions,
            // Only the icons already known: hundreds of relays go by, and none is worth a request here.
            relayIcon = { CheckupRelayIcon(it, nip11Cache.getFromCache(it).icon) },
            modifier = Modifier.padding(padding),
            since = since,
            until = until,
            isMetered = isMetered,
        )
    }
}
