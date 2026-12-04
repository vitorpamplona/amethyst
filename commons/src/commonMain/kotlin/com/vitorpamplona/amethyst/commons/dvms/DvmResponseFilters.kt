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
package com.vitorpamplona.amethyst.commons.dvms

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.tags.events.isTaggedEvent
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryResponse.DvmContentDiscoveryResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.status.DvmStatusEvent

/**
 * Filters for the answers to a NIP-90 job request.
 *
 * Anyone can publish a kind 6300 / 7000 that `e`-tags a public request, so an answer only counts
 * when the DVM the request was sent to signed it: every filter here pins `authors` to that DVM.
 */
object DvmResponseFilters {
    fun latestContentDiscoveryResponse(
        requestId: HexKey,
        dvmPubKey: HexKey,
    ) = Filter(
        kinds = listOf(DvmContentDiscoveryResponseEvent.KIND),
        authors = listOf(dvmPubKey),
        tags = mapOf("e" to listOf(requestId)),
        limit = 1,
    )

    fun latestStatus(
        requestId: HexKey,
        dvmPubKey: HexKey,
    ) = Filter(
        kinds = listOf(DvmStatusEvent.KIND),
        authors = listOf(dvmPubKey),
        tags = mapOf("e" to listOf(requestId)),
        limit = 1,
    )

    /** True when [event] is an answer to [requestId] signed by the DVM it was sent to. */
    fun isAnswerFrom(
        event: Event,
        requestId: HexKey,
        dvmPubKey: HexKey,
    ) = event.pubKey == dvmPubKey && event.isTaggedEvent(requestId)
}
