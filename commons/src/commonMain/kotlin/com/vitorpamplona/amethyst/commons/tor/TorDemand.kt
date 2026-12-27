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
package com.vitorpamplona.amethyst.commons.tor

import com.vitorpamplona.amethyst.commons.relayClient.RelayDialParking
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Whether the app is using Tor right now, for [TorManager]'s dormancy: true while
 * - a Tor-routed relay is connected,
 * - or the relay pool is running ([INostrClient.isActive]) and wants a Tor-routed relay, which
 *   covers one that is dialing or waiting out its backoff,
 * - or [keepAlive] says a background feature keeps the app working (Android's foreground services:
 *   always-on notifications, proxied playback, PoW, printing). If the app is running, Tor runs.
 *
 * [routing] is the live Tor routing of relays (`TorRelayState.flow`): each recompute asks the one
 * evaluation it holds, instead of building a fresh one per relay, since the available set can hold
 * hundreds of relays and changes on every connect and disconnect.
 */
fun torRelayDemand(
    client: INostrClient,
    routing: Flow<TorRelayEvaluation>,
    keepAlive: Flow<Boolean>? = null,
): Flow<Boolean> {
    val relays =
        combine(client.connectedRelaysFlow(), client.availableRelaysFlow(), routing) { connected, available, evaluation ->
            connected.any(evaluation::useTor) || (client.isActive() && available.any(evaluation::useTor))
        }
    val demand = if (keepAlive == null) relays else combine(relays, keepAlive) { relaysNeedTor, kept -> relaysNeedTor || kept }
    return demand.distinctUntilChanged()
}

/**
 * After [TorManager] rotated to fresh circuits: dials again, at once, the Tor-routed relays that
 * are down, since their backoff was earned on the dead circuits. Clearnet relays keep their wait,
 * and connected relays are left alone (their sockets ride circuits that still work, or they fail
 * and redial on their own).
 */
fun INostrClient.redialTorRelays(
    evaluation: TorRelayEvaluation,
    parking: RelayDialParking? = null,
) {
    // The parked Tor-routed relays that had worked failed on the same dead circuits.
    parking?.clearProven { evaluation.useTor(it) }
    val connected = connectedRelaysFlow().value
    var any = false
    availableRelaysFlow().value.forEach { url ->
        if (url !in connected && evaluation.useTor(url)) {
            resetBackoff(url)
            any = true
        }
    }
    if (any) reconnect(onlyIfChanged = true)
}
