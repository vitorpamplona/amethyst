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
package com.vitorpamplona.amethyst.commons.relays.eventsync

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.relays.AccountCrawler
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModelHost
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The one Relay Sync of each account, on the account's scope.
 *
 * Several view models show an account at once (a screen's, and the one Android's system assistant
 * drives without any screen), and Android clears a screen's as soon as it needs the memory. With a
 * sync each, one could not see or stop the other's, both wrote the same checkpoint, and a sync died
 * with the screen that started it.
 */
object AccountEventSyncs {
    private val lock = KmpLock()

    // By identity: a new Account object for the same key (a log out and back in) gets a new one.
    private val syncs = HashMap<Account, EventSync>()

    /** [account]'s sync. The first [host] to ask for it serves it from then on. */
    fun of(
        account: Account,
        host: AccountViewModelHost,
    ): EventSync {
        var isNew = false
        val sync = lock.withLock { syncs.getOrPut(account) { create(account, host).also { isNew = true } } }
        if (isNew) {
            account.scope.launch {
                sync.syncState
                    .map { it is EventSync.SyncState.Running }
                    .distinctUntilChanged()
                    .collect { running -> if (running) host.keepRelaySyncAlive(sync) }
            }
            // A logout. Runs right here when the account was gone already.
            account.scope.coroutineContext[Job]?.invokeOnCompletion { lock.withLock { syncs.remove(account) } }
        }
        return sync
    }

    private fun create(
        account: Account,
        host: AccountViewModelHost,
    ): EventSync {
        val crawler = AccountCrawler(account, host, account.scope)
        return EventSync(
            accountPubKey = account.signer.pubKey,
            relayDb = crawler::relays,
            outboxTargets = { account.nip65RelayList.outboxFlow.value },
            inboxTargets = { account.nip65RelayList.inboxFlow.value },
            dmTargets = { account.dmRelayList.flow.value },
            // creates a new client to make sure these events don't end up polluting the local cache.
            clientBuilder = crawler::copyClient,
            copier = EventCopier(crawler::copyClient, relaysAtOnce = crawler::relaysAtOnce),
            scope = account.scope,
            checkpoints = host.relaySyncCheckpoints(account.signer.pubKey),
        )
    }
}
