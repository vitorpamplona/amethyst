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
package com.vitorpamplona.amethyst.commons.clink

import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.taggedWith
import com.vitorpamplona.amethyst.commons.tor.MoneyOpRelayRouting
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The app's [ClinkTransport]: the account's [client], with the pointer's relays registered as
 * money-operation relays for the round-trip.
 *
 * A pointer's relays are an ad-hoc payment endpoint, not a saved wallet. Registered, they follow
 * the money-operations Tor preference; otherwise the client would treat them as generic new
 * relays and route them per `newRelaysViaTor`, pushing the payment through Tor (and failing on
 * services that block Tor exits) even when the user turned Tor off for money. Saved debit wallets
 * are registered by `AccountsTorStateConnector` already; registering here covers a wallet paid
 * before that propagates and any pointer that is not saved.
 */
class NostrClientClinkTransport(
    private val client: INostrClient,
    private val moneyOpRelays: MoneyOpRelayRouting,
) : ClinkTransport {
    override suspend fun roundTrip(
        request: Event,
        relays: Set<NormalizedRelayUrl>,
        responseFilter: Filter,
        timeoutMs: Long,
    ): Event? {
        val reply = CompletableDeferred<Event>()
        // A random short id: relays cap subscription ids at 64 chars (NIP-01) and reject an
        // over-long REQ. The reply is matched by the filter in the listener, not by subId.
        val subId = newSubId()
        val filters: Map<NormalizedRelayUrl, List<Filter>> = relays.associateWith { listOf(responseFilter.taggedWith(SubPurpose.WALLET, "CLINK")) }

        val listener =
            object : SubscriptionListener {
                override suspend fun onEvent(
                    event: Event,
                    isLive: Boolean,
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) {
                    // A relay can send anything, and anyone who sees a request can answer it:
                    // only the service's reply to this request, to us, may.
                    if (!reply.isCompleted && responseFilter.match(event)) reply.complete(event)
                }
            }

        moneyOpRelays.registerMoneyOpRelays(relays)
        client.subscribe(subId, filters, listener)
        return try {
            client.publish(request, relays)
            withTimeoutOrNull(timeoutMs) { reply.await() }
        } finally {
            client.unsubscribe(subId)
            moneyOpRelays.unregisterMoneyOpRelays(relays)
        }
    }
}
