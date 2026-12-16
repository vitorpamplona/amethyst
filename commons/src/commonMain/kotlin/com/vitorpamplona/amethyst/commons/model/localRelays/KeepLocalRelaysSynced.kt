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
package com.vitorpamplona.amethyst.commons.model.localRelays

import com.vitorpamplona.amethyst.commons.model.Account
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** How often an open app checks whether the active account's local relay sync is due. */
const val LOCAL_RELAY_SYNC_CHECK_INTERVAL_MS = 60 * 60 * 1000L

/**
 * Keeps the active account's local relays caught up while the app is open: a sync on login, then
 * one whenever the last finished more than [LocalRelaySync.STALE_AFTER_SECS] ago. It waits for
 * the account's local relay list, which is often still loading at login, and starts over when the
 * list goes from empty to not. Desktop and iOS run this; Android runs a periodic worker, which
 * also reaches the accounts that only receive push notifications.
 */
suspend fun keepLocalRelaysSynced(
    activeAccount: Flow<Account?>,
    checkIntervalMs: Long = LOCAL_RELAY_SYNC_CHECK_INTERVAL_MS,
) = keepSynced(
    active = activeAccount,
    localRelays = { it.localRelayList.flow },
    syncIfStale = { it.localRelaySync.syncIfStale() },
    checkIntervalMs = checkIntervalMs,
)

/** [keepLocalRelaysSynced] over any account type, so tests need no [Account]. */
internal suspend fun <T : Any> keepSynced(
    active: Flow<T?>,
    localRelays: (T) -> Flow<Set<*>>,
    syncIfStale: suspend (T) -> Unit,
    checkIntervalMs: Long,
) {
    active.distinctUntilChanged().collectLatest { account ->
        if (account == null) return@collectLatest
        localRelays(account)
            .map { it.isNotEmpty() }
            .distinctUntilChanged()
            .collectLatest { hasLocalRelay ->
                while (hasLocalRelay) {
                    syncIfStale(account)
                    delay(checkIntervalMs)
                }
            }
    }
}
