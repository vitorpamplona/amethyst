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
package com.vitorpamplona.amethyst.commons.relayClient.observer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.vitorpamplona.amethyst.commons.frontpage.AssistantPaper
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.LifecycleAwareKeyDataSourceSubscription
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * Keeps the reader's two Observer sites (their own, and their runner's) coming from the relays
 * into the cache while the caller shows, where the front page printer picks them up. Returns the
 * subscription's state, whose [ObserverSitesQueryState.loaded] says when the relays have answered.
 */
@Composable
fun ObserverSitesSubscription(accountViewModel: AccountViewModel): ObserverSitesQueryState {
    val account = accountViewModel.account
    val synced by account.observerSchedule.flow.collectAsStateWithLifecycle()
    val runner = remember(synced) { AssistantPaper.runnerNamedBy(synced, account.observerSchedule) }
    // A new runner is a new subscription: the old one asked for another key's site.
    val state = remember(account, runner) { ObserverSitesQueryState(account, runner) }
    LifecycleAwareKeyDataSourceSubscription(state, accountViewModel.dataSources().observerSites)
    return state
}
