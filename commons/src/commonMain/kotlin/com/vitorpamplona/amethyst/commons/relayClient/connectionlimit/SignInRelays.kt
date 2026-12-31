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
package com.vitorpamplona.amethyst.commons.relayClient.connectionlimit

import com.vitorpamplona.amethyst.commons.tor.SignerRelayRouting
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The relays of the sign-ins with a remote signer that run now. They need a connection until the signer
 * answered, which can take the user minutes: its answer is not kept by the relay, and there is no
 * account yet whose [RelayPriorities] would name them.
 */
class SignInRelays : SignerRelayRouting {
    // A list: two sign-ins may share a relay, and the first to end leaves it to the other.
    private val sets = MutableStateFlow<List<Set<NormalizedRelayUrl>>>(emptyList())

    val flow: StateFlow<List<Set<NormalizedRelayUrl>>> = sets.asStateFlow()

    override fun registerSignerRelays(relays: Set<NormalizedRelayUrl>) = sets.update { it + listOf(relays) }

    override fun unregisterSignerRelays(relays: Set<NormalizedRelayUrl>) = sets.update { it.minusElement(relays) }
}

/** These with the relays of [signIns] before all others. */
fun RelayPriorities.withSignIns(signIns: List<Set<NormalizedRelayUrl>>): RelayPriorities = if (signIns.isEmpty()) this else RelayPriorities(signIns.flatMapTo(LinkedHashSet()) { it }.apply { addAll(essential) }, coverage)
