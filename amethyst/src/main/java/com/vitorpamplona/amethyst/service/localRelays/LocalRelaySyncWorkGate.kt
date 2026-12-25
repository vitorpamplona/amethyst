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
package com.vitorpamplona.amethyst.service.localRelays

import com.vitorpamplona.amethyst.commons.account.AccountInfo
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps [LocalRelaySyncWorker]'s periodic chain enqueued exactly while some saved account that
 * can sign has a local relay server, like
 * [com.vitorpamplona.amethyst.commons.scheduledposts.ScheduledPostWorkGate] does for scheduled
 * posts. Scheduling it unconditionally woke (and usually cold-started) the whole app every six
 * hours for the many users who have no local relay, only for the worker to find nothing to do.
 *
 * It re-checks whenever the saved accounts change or a loaded account's local relay list
 * changes. Accounts that are saved but not loaded are read through [hasLocalRelayServers], which
 * reads only the account's identity group, not the whole account.
 */
class LocalRelaySyncWorkGate(
    private val savedAccounts: StateFlow<List<AccountInfo>?>,
    private val allSavedAccounts: suspend () -> List<AccountInfo>,
    private val loadedAccounts: StateFlow<Map<HexKey, Account>>,
    private val hasLocalRelayServers: suspend (npub: String) -> Boolean,
    private val scope: CoroutineScope,
    private val onLocalRelays: () -> Unit,
    private val onNoLocalRelays: () -> Unit,
) {
    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    fun start(): Job =
        scope.launch {
            combine(savedAccounts, loadedLocalRelays()) { saved, _ -> saved }
                // Logins and settings loads arrive in bursts at startup; check once they settle.
                .debounce(DEBOUNCE_MS)
                .map { anyAccountHasLocalRelays() }
                .distinctUntilChanged()
                .collect { hasLocalRelays ->
                    Log.d(TAG) { "Some account has local relays: $hasLocalRelays" }
                    if (hasLocalRelays) onLocalRelays() else onNoLocalRelays()
                }
        }

    /** Emits whenever any loaded account's local relay list changes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun loadedLocalRelays(): Flow<List<Set<String>>> =
        loadedAccounts.flatMapLatest { accounts ->
            if (accounts.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(accounts.values.map { it.settings.localRelayServers }) { it.toList() }
            }
        }

    private suspend fun anyAccountHasLocalRelays(): Boolean {
        val loaded = loadedAccounts.value
        return allSavedAccounts().any { saved ->
            if (!saved.canSign()) return@any false
            try {
                val hex = decodePublicKeyAsHexOrNull(saved.npub)
                val account = hex?.let { loaded[it] }
                account
                    ?.settings
                    ?.localRelayServers
                    ?.value
                    ?.isNotEmpty() ?: hasLocalRelayServers(saved.npub)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not read the local relays of ${saved.npub}", e)
                false
            }
        }
    }

    companion object {
        private const val TAG = "LocalRelaySyncWorkGate"
        private const val DEBOUNCE_MS = 2_000L
    }
}
