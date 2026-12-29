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
package com.vitorpamplona.amethyst.commons.buzz

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzReport
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzReportAction
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

/**
 * Backing ViewModel of a Buzz workspace's **Reports** screen: the moderation queue the relay keeps
 * for its owners and admins (NIP-56 reports, read over NIP-98 HTTP), and the moderator's answer to
 * each (a kind-9044, with a 9005 first when the reported message is removed).
 *
 * The queue is HTTP, not a subscription, so [refresh] re-reads it; a resolution refreshes on its
 * own. [loader] is the platform's reader (`fetchBuzzReports`), passed in so this stays headless.
 */
class BuzzReportsViewModel : ViewModel() {
    sealed interface State {
        data object Loading : State

        data class Ready(
            val reports: List<BuzzReport>,
        ) : State

        /** The relay refused the read (not an owner or admin, or no queue) or could not be reached. */
        data class Error(
            val message: String,
        ) : State
    }

    @Volatile private var account: Account? = null
    private var relay: NormalizedRelayUrl? = null
    private var loader: (suspend (NormalizedRelayUrl, String?) -> List<BuzzReport>)? = null

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Only open reports (the default), or every report. */
    private val _openOnly = MutableStateFlow(true)
    val openOnly: StateFlow<Boolean> = _openOnly.asStateFlow()

    /** Report ids with a resolution on its way, so their buttons wait. */
    private val _working = MutableStateFlow<Set<String>>(emptySet())
    val working: StateFlow<Set<String>> = _working.asStateFlow()

    /** The relay's refusal of the last resolution, until the next one. */
    private val _lastRefusal = MutableStateFlow<String?>(null)
    val lastRefusal: StateFlow<String?> = _lastRefusal.asStateFlow()

    fun bind(
        account: Account,
        relayUrl: String,
        loader: suspend (NormalizedRelayUrl, String?) -> List<BuzzReport>,
    ) {
        if (this.account != null) return
        val normalized =
            RelayUrlNormalizer.normalizeOrNull(relayUrl) ?: run {
                _state.value = State.Error("Invalid relay URL")
                return
            }
        this.account = account
        this.relay = normalized
        this.loader = loader
        refresh()
    }

    fun setOpenOnly(value: Boolean) {
        if (_openOnly.value == value) return
        _openOnly.value = value
        refresh()
    }

    fun refresh() {
        val relay = relay ?: return
        val loader = loader ?: return
        viewModelScope.launch(Dispatchers.IO) {
            if (_state.value !is State.Ready) _state.value = State.Loading
            _state.value =
                try {
                    State.Ready(loader(relay, if (_openOnly.value) BuzzReport.STATUS_OPEN else null))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    State.Error(e.message ?: e.toString())
                }
        }
    }

    fun resolve(
        report: BuzzReport,
        action: BuzzReportAction,
    ) {
        val account = account ?: return
        val relay = relay ?: return
        if (report.id in _working.value) return
        _working.update { it + report.id }
        _lastRefusal.value = null
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _lastRefusal.value = account.relayGroups.resolveBuzzReport(relay, report, action)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _lastRefusal.value = e.message ?: e.toString()
            } finally {
                _working.update { it - report.id }
            }
            refresh()
        }
    }
}
