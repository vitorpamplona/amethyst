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
package com.vitorpamplona.amethyst.commons.relayClient

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.event.EventFinderFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.event.LocalEventFinder
import com.vitorpamplona.amethyst.commons.relayClient.user.LocalUserFinder
import com.vitorpamplona.amethyst.commons.relayClient.user.LocalUserFinderAccount
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderFilterAssembler
import com.vitorpamplona.amethyst.commons.ui.screen.LocalHiddenWordsFlow
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.RelayOfflineTracker

/**
 * Provides the account's finders that shared composables reach for through the no-arg
 * `observeUser*` / `EventFinderFilterAssemblerSubscription(note)` overloads, which error() when
 * unprovided. [com.vitorpamplona.amethyst.commons.ui.app.AmethystApp] wraps the whole app in it;
 * anything that renders notes in a composition of its own (a consent window or sheet, a headless
 * watcher) must wrap itself.
 *
 * With [fetch] false the finders read only what [LocalCache] already holds and send no REQ: for
 * content another app wrote (a signer's consent preview), which must not make the account look up
 * the ids and pubkeys that app chose before the user has said yes. That covers the observers that
 * take an [AccountViewModel] too, which pick their finder through [eventFinderOf] / [userFinderOf].
 */
@Composable
fun ProvideAccountFinders(
    accountViewModel: AccountViewModel,
    fetch: Boolean = true,
    content: @Composable () -> Unit,
) {
    val sources = accountViewModel.dataSources()
    CompositionLocalProvider(
        LocalUserFinder provides if (fetch) sources.userFinder else CacheOnlyFinders.userFinder,
        LocalUserFinderAccount provides accountViewModel.account,
        LocalEventFinder provides if (fetch) sources.eventFinder else CacheOnlyFinders.eventFinder,
        LocalHiddenWordsFlow provides accountViewModel.account.hiddenUsers.flow,
        LocalCacheOnlyFinders provides !fetch,
        content = content,
    )
}

/** True inside a [ProvideAccountFinders] scope that must not fetch. */
private val LocalCacheOnlyFinders = staticCompositionLocalOf { false }

/** The event finder the observers taking [accountViewModel] use: the account's, or a cache-only one. */
@Composable
@ReadOnlyComposable
fun eventFinderOf(accountViewModel: BaseAccountViewModel): EventFinderFilterAssembler = if (LocalCacheOnlyFinders.current) CacheOnlyFinders.eventFinder else accountViewModel.dataSources().eventFinder

/** The user finder the observers taking [accountViewModel] use: the account's, or a cache-only one. */
@Composable
@ReadOnlyComposable
fun userFinderOf(accountViewModel: BaseAccountViewModel): UserFinderFilterAssembler = if (LocalCacheOnlyFinders.current) CacheOnlyFinders.userFinder else accountViewModel.dataSources().userFinder

/** Finders over a client with no relays: their subscriptions keep their state and never send. */
private object CacheOnlyFinders {
    private val client = EmptyNostrClient()
    val userFinder = UserFinderFilterAssembler(client, LocalCache, RelayOfflineTracker(client))
    val eventFinder = EventFinderFilterAssembler(client, LocalCache, userFinder)
}
