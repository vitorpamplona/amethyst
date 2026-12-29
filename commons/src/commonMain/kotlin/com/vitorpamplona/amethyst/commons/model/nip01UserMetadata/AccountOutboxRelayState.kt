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
package com.vitorpamplona.amethyst.commons.model.nip01UserMetadata

import com.vitorpamplona.amethyst.commons.model.edits.PrivateStorageRelayListState
import com.vitorpamplona.amethyst.commons.model.localRelays.LocalRelayListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.broadcastRelays.BroadcastRelayListState
import com.vitorpamplona.amethyst.commons.model.nip65RelayList.Nip65RelayListState
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

class AccountOutboxRelayState(
    private val nip65: Nip65RelayListState,
    private val privateStorage: PrivateStorageRelayListState,
    private val local: LocalRelayListState,
    private val broadcast: BroadcastRelayListState,
    scope: CoroutineScope,
) {
    val flow =
        combine(
            nip65.outboxFlow,
            privateStorage.flow,
            local.flow,
            broadcast.flow,
        ) { nip65Outbox, privateOutBox, localRelays, broadcastRelays ->
            nip65Outbox + privateOutBox + localRelays + broadcastRelays
        }.flowOn(Dispatchers.IO)
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                nip65.outboxFlow.value +
                    privateStorage.flow.value +
                    local.flow.value +
                    broadcast.flow.value,
            )

    /**
     * The outbox as of now, with the NIP-65 part read from the relay list note itself: [flow]
     * follows it on IO, so right after a relay list lands in the cache it can still hold the set
     * from before.
     */
    fun current(): Set<NormalizedRelayUrl> =
        nip65.normalizeNIP65WriteRelayListWithBackup(nip65.nip65ListNote) +
            privateStorage.flow.value +
            local.flow.value +
            broadcast.flow.value
}
