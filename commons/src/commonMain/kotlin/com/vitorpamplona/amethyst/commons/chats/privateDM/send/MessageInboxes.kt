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
package com.vitorpamplona.amethyst.commons.chats.privateDM.send

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Asks [relays] which relays [people] read messages at. What they have goes to [consume] as it
 * arrives, so a relay that doesn't answer costs [timeoutMs] and nothing else.
 */
suspend fun INostrClient.fetchMessageInboxes(
    people: Set<HexKey>,
    relays: Set<NormalizedRelayUrl>,
    timeoutMs: Long = 6_000,
    consume: (Event, NormalizedRelayUrl) -> Unit,
) {
    if (people.isEmpty() || relays.isEmpty()) return
    val filters = listOf(Filter(kinds = listOf(DmRelayListEvent.KIND, AdvertisedRelayListEvent.KIND), authors = people.toList()))
    runCatchingCancellable {
        withTimeoutOrNull(timeoutMs) {
            fetchAllWithHooks(relays.associateWith { filters }, idleTimeoutMs = timeoutMs) { relay, event ->
                consume(event, relay)
                false
            }
        }
    }
}
