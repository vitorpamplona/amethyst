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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.nip65

import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip65ListOf
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.BasicRelaySetupInfo
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.relaySetupInfoBuilder
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.util.replace
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Stable
class Nip65RelayListViewModel : ViewModel() {
    private lateinit var accountViewModel: AccountViewModel
    private lateinit var account: Account

    private val _homeRelays = MutableStateFlow<List<BasicRelaySetupInfo>>(emptyList())
    val homeRelays = _homeRelays.asStateFlow()

    private val _notificationRelays = MutableStateFlow<List<BasicRelaySetupInfo>>(emptyList())
    val notificationRelays = _notificationRelays.asStateFlow()

    var hasModified = false

    fun init(accountViewModel: AccountViewModel) {
        this.accountViewModel = accountViewModel
        this.account = accountViewModel.account
    }

    fun load() {
        clear()
        loadRelayDocuments()
    }

    fun create() {
        if (hasModified) {
            val lists = snapshot()
            accountViewModel.launchSigner {
                publish(lists)
                clear()
            }
        }
    }

    private fun snapshot() = Pair(_homeRelays.value.map { it.relay }, _notificationRelays.value.map { it.relay })

    private fun markModified() {
        hasModified = true
    }

    private suspend fun publish(lists: Pair<List<NormalizedRelayUrl>, List<NormalizedRelayUrl>>) {
        val (writes, reads) = lists
        account.sendNip65RelayList(nip65ListOf(writes.toSet(), reads.toSet()))
    }

    fun loadRelayDocuments() {
        viewModelScope.launch(Dispatchers.IO) {
            _homeRelays.value.forEach { item ->
                LocalCache.appHost.nip11Cache.loadRelayInfo(
                    relay = item.relay,
                    onInfo = {
                        toggleHomePaidRelay(item, it.limitation?.payment_required ?: false)
                    },
                    onError = { _, _, _ -> },
                )
            }

            _notificationRelays.value.forEach { item ->
                LocalCache.appHost.nip11Cache.loadRelayInfo(
                    relay = item.relay,
                    onInfo = {
                        toggleNotifPaidRelay(item, it.limitation?.payment_required ?: false)
                    },
                    onError = { _, _, _ -> },
                )
            }
        }
    }

    fun clear() {
        hasModified = false
        // Marked like every other relay list, so the outbox shows when it waits for Tor.
        val torEvaluation = accountViewModel.host.torRelayEvaluation.value
        _homeRelays.update {
            // Every entry of the user's own list, local ones included, so saving round-trips it.
            val relayList = account.nip65RelayList.ownWriteRelays()

            relayList
                .map { relaySetupInfoBuilder(it, forcesTor = torEvaluation.useTor(it)) }
                .distinctBy { it.relay }
        }

        _notificationRelays.update {
            val relayList = account.nip65RelayList.ownReadRelays()

            relayList
                .map { relaySetupInfoBuilder(it, forcesTor = torEvaluation.useTor(it)) }
                .distinctBy { it.relay }
        }
    }

    fun addHomeRelay(relay: BasicRelaySetupInfo) {
        if (_homeRelays.value.any { it.relay == relay.relay }) return

        _homeRelays.update { it.plus(relay) }
        markModified()
    }

    fun deleteHomeRelay(relay: BasicRelaySetupInfo) {
        _homeRelays.update { it.minus(relay) }
        markModified()
    }

    fun toggleHomePaidRelay(
        relay: BasicRelaySetupInfo,
        paid: Boolean,
    ) {
        _homeRelays.update { it.replace(relay, relay.copy(paidRelay = paid)) }
    }

    fun moveHomeRelay(
        from: Int,
        to: Int,
    ) {
        _homeRelays.update { list ->
            list.toMutableList().apply {
                add(to, removeAt(from))
            }
        }
        markModified()
    }

    fun addNotifRelay(relay: BasicRelaySetupInfo) {
        if (_notificationRelays.value.any { it.relay == relay.relay }) return

        _notificationRelays.update { it.plus(relay) }
        markModified()
    }

    fun deleteNotifRelay(relay: BasicRelaySetupInfo) {
        _notificationRelays.update { it.minus(relay) }
        markModified()
    }

    fun moveNotifRelay(
        from: Int,
        to: Int,
    ) {
        _notificationRelays.update { list ->
            list.toMutableList().apply {
                add(to, removeAt(from))
            }
        }
        markModified()
    }

    fun toggleNotifPaidRelay(
        relay: BasicRelaySetupInfo,
        paid: Boolean,
    ) {
        _notificationRelays.update { it.replace(relay, relay.copy(paidRelay = paid)) }
    }
}
