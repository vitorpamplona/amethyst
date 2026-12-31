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
package com.vitorpamplona.amethyst.commons.devtools

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

enum class KindSamplerPhase {
    IDLE,
    SAMPLING,
    DONE,
}

@Immutable
data class KindSamplerState(
    val kind: Int? = null,
    val phase: KindSamplerPhase = KindSamplerPhase.IDLE,
    val relaysTotal: Int = 0,
    val relaysAnswered: Int = 0,
    val relaysWithEvents: Int = 0,
    val events: Int = 0,
    val byClient: ImmutableList<KindVariant> = persistentListOf(),
    val byShape: ImmutableList<KindVariant> = persistentListOf(),
)

/**
 * Kind Lookup's state: samples recent events of one kind from the account's relays with
 * [KindSampler].
 *
 * [relays] is read on every [start] (the connected pool plus the search relays), so a lookup asks
 * the relays the app is using right now, never a list of strangers.
 *
 * Runs on a throwaway crawl client (events stay out of LocalCache) and skips relays the socket
 * builder will not dial yet (Tor-routed while Tor is down).
 */
class KindSamplerViewModel(
    private val relays: () -> Set<NormalizedRelayUrl>,
    private val clientBuilder: () -> INostrClient,
    private val canDial: (NormalizedRelayUrl) -> Boolean,
    private val relaysAtOnce: (Int) -> Int = { it },
) : ViewModel() {
    private val _state = MutableStateFlow(KindSamplerState())
    val state: StateFlow<KindSamplerState> = _state

    private var job: Job? = null

    /**
     * The run allowed to write [state]. Cancelling a run does not stop an update it is already
     * inside, so without this a stopped sample could flip back to running, or a re-run of the same
     * kind could show the old run's counts.
     */
    @Volatile
    private var currentRun: Any? = null

    /** Samples [kind], cancelling any sample still running: one crawl per screen, never a pile of them. */
    fun start(kind: Int) {
        job?.cancel()
        // Before the reset below: a stale publish retrying its update then sees it is stale.
        val run = Any()
        currentRun = run
        val targets = relays().filter(canDial)
        // Reset now, not when the new crawl starts, so the old kind's groups never show under the new number.
        _state.value = KindSamplerState(kind = kind, phase = KindSamplerPhase.SAMPLING, relaysTotal = targets.size)
        job =
            viewModelScope.launch(Dispatchers.IO) {
                val client = clientBuilder()
                try {
                    KindSampler.sample(kind, client, targets, relaysAtOnce(RelayProbeViewModel.PARALLEL_RELAYS)) { next -> _state.update { if (currentRun === run) next else it } }
                } finally {
                    client.close()
                }
            }
    }

    fun cancel() {
        job?.cancel()
        currentRun = null
        _state.update { it.copy(phase = KindSamplerPhase.DONE) }
    }

    override fun onCleared() {
        job?.cancel()
        super.onCleared()
    }
}
