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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.BasicRelaySetupInfo
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.relaySetupInfoBuilder
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

abstract class BasicRelaySetupInfoModel : ViewModel() {
    lateinit var accountViewModel: AccountViewModel
    lateinit var account: Account

    private val _relays = MutableStateFlow<List<BasicRelaySetupInfo>>(emptyList())
    val relays = _relays.asStateFlow()

    var hasModified = false

    fun init(accountViewModel: AccountViewModel) {
        this.accountViewModel = accountViewModel
        this.account = accountViewModel.account
    }

    fun load() {
        clear()
        loadRelayDocuments()
    }

    abstract fun getRelayList(): List<NormalizedRelayUrl>?

    abstract suspend fun saveRelayList(urlList: List<NormalizedRelayUrl>)

    fun create() {
        if (hasModified) {
            accountViewModel.launchSigner {
                saveRelayList(_relays.value.map { it.relay })
                clear()
            }
        }
    }

    private fun markModified() {
        hasModified = true
    }

    fun loadRelayDocuments(of: List<BasicRelaySetupInfo> = _relays.value) {
        viewModelScope.launch(Dispatchers.IO) {
            of.forEach { item ->
                LocalCache.appHost.nip11Cache.loadRelayInfo(
                    relay = item.relay,
                    onInfo = {
                        togglePaidRelay(item, it.limitation?.payment_required ?: false)
                    },
                    onError = { _, _, _ -> },
                )
            }
        }
    }

    open fun relayListBuilder(): List<BasicRelaySetupInfo> {
        val relayList = getRelayList() ?: emptyList()

        return relayList
            .map {
                relaySetupInfoBuilder(
                    normalized = it,
                    forcesTor =
                        accountViewModel.host.torRelayEvaluation.value
                            .useTor(it),
                )
            }.distinctBy { it.relay }
    }

    fun clear() {
        _relays.update { relayListBuilder() }
    }

    /** Brings the list up to [fresh] where it stands: known rows keep their place, new ones go last. */
    protected fun merge(fresh: List<BasicRelaySetupInfo>) {
        val freshByUrl = fresh.associateBy { it.relay }
        val known = _relays.value.mapTo(mutableSetOf()) { it.relay }
        val added = fresh.filter { it.relay !in known }
        _relays.update { list -> list.mapNotNull { old -> freshByUrl[old.relay]?.copy(paidRelay = old.paidRelay) } + added }
        loadRelayDocuments(added)
    }

    fun addRelay(relay: BasicRelaySetupInfo) {
        if (relays.value.any { it.relay == relay.relay }) return

        _relays.update { it.plus(relay) }
        markModified()
    }

    fun deleteRelay(relay: BasicRelaySetupInfo) {
        _relays.update { it.minus(relay) }
        markModified()
    }

    fun moveRelay(
        from: Int,
        to: Int,
    ) {
        _relays.update { list ->
            list.toMutableList().apply {
                add(to, removeAt(from))
            }
        }
        markModified()
    }

    /** Replaces the list with [defaults], what a "Default" button does. */
    fun resetTo(defaults: Collection<NormalizedRelayUrl>) {
        val torEvaluation = accountViewModel.host.torRelayEvaluation.value
        _relays.value =
            defaults
                .map { relaySetupInfoBuilder(it, forcesTor = torEvaluation.useTor(it)) }
                .distinctBy { it.relay }
        markModified()
        loadRelayDocuments()
    }

    fun togglePaidRelay(
        relay: BasicRelaySetupInfo,
        paid: Boolean,
    ) {
        _relays.update { list -> list.map { if (it.relay == relay.relay) it.copy(paidRelay = paid) else it } }
    }
}
