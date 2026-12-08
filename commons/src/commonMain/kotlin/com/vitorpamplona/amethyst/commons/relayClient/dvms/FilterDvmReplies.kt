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
package com.vitorpamplona.amethyst.commons.relayClient.dvms

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.ExplainedFilter
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryRequest.DvmContentDiscoveryRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryResponse.DvmContentDiscoveryResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.status.DvmStatusEvent

/**
 * The DVM's reply to one content-discovery [request]: its result (6300) and its status (7000).
 *
 * Asked on [sentTo], the relays the request was published to, which is where the DVM read it and
 * usually the only place it answers, plus the request's own `relays` tag, where NIP-90 tells it to
 * answer. Not on [Note.relayUrlsForReactions]: that is our inbox plus the relays that have OK'd the
 * request, so a request that was just signed is missing the DVM's relay until its OK arrives.
 *
 * One small filter per relay, in a REQ of its own: riding the shared reply watcher put it in a REQ
 * of dozens of filters that strict relays refuse as a whole.
 *
 * [since] is ignored: a reply is a handful of events, and asking again from scratch can never skip
 * one.
 */
fun filterDvmReplies(
    request: Note,
    dvmPubKey: HexKey,
    sentTo: Set<NormalizedRelayUrl>,
    @Suppress("UNUSED_PARAMETER") since: SincePerRelayMap?,
): List<RelayBasedFilter> {
    val relays = sentTo + (request.event as? DvmContentDiscoveryRequestEvent)?.relays()?.relays.orEmpty()
    val requestIds = listOf(request.idHex)

    return relays.map { relay ->
        dvmReplyListenFilter(relay, requestIds, SubPurpose.DISCOVER_FEED, "DVM reply", authors = listOf(dvmPubKey))
    }
}

/**
 * One filter for the DVM replies (6300 result, 7000 status) to [requestIds] on [relay]. Shared by
 * the DVM screen and the favourite-feed listener, so both ask the same way.
 *
 * [authors] pins the DVM when the caller knows which one answers; null asks for anyone's reply.
 */
fun dvmReplyListenFilter(
    relay: NormalizedRelayUrl,
    requestIds: List<HexKey>,
    purpose: SubPurpose,
    purposeDetail: String? = null,
    authors: List<HexKey>? = null,
) = RelayBasedFilter(
    relay = relay,
    filter =
        ExplainedFilter(
            purpose = purpose,
            purposeDetail = purposeDetail,
            authors = authors,
            kinds =
                listOf(
                    DvmContentDiscoveryResponseEvent.KIND,
                    DvmStatusEvent.KIND,
                ),
            tags = mapOf("e" to requestIds),
            limit = 10 * requestIds.size,
        ),
)
