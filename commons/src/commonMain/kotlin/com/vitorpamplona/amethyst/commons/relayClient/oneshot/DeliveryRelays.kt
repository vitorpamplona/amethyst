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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.amethyst.commons.relays.dialableReadRelays
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.isValid
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent

/** More read relays than this in one person's list are a mistake or a trap: the rest are left out. */
const val MAX_INBOX_RELAYS_PER_PERSON = 15

/**
 * Where NIP-65 sends [event], signed by anyone: the author's write relays and the read relays of each person
 * in its `p` and `P` tags. Unlike `BroadcastRelayPlanner`, which routes what the logged-in account posts,
 * this needs no account. A list the store lacks is looked up first, at the bootstrap relays and at the
 * hints in the tags. Someone without a list adds nothing.
 */
suspend fun OneShotRelayAccess.deliveryRelaysOf(
    event: Event,
    timeoutMs: Long = 8_000,
): Set<NormalizedRelayUrl> {
    val personTags = event.tags.filter { it.size > 1 && (it[0] == "p" || it[0] == "P") && it[1].isValid() }
    val tagged = personTags.mapTo(LinkedHashSet()) { it[1] }
    val hints = personTags.mapNotNull { tag -> tag.getOrNull(2)?.let(RelayUrlNormalizer::normalizeOrNull) }
    val lists = relayListsOf(tagged + event.pubKey, hints, timeoutMs)

    val relays = LinkedHashSet<NormalizedRelayUrl>()
    lists[event.pubKey]?.dialableWriteRelays()?.let(relays::addAll)
    tagged.forEach { person -> lists[person]?.dialableReadRelays()?.take(MAX_INBOX_RELAYS_PER_PERSON)?.let(relays::addAll) }
    return relays
}

private suspend fun OneShotRelayAccess.relayListsOf(
    people: Set<HexKey>,
    alsoAsk: List<NormalizedRelayUrl>,
    timeoutMs: Long,
): Map<HexKey, AdvertisedRelayListEvent> {
    val known = storedRelayListsOf(people)
    val missing = people - known.keys
    if (missing.isEmpty()) return known
    val filters = missing.chunked(MAX_FILTER_VALUES) { Filter(authors = it.toList(), kinds = listOf(AdvertisedRelayListEvent.KIND)) }
    fetch((bootstrapRelays() + alsoAsk).associateWith { filters }, timeoutMs)
    // From the store, not the response: it keeps only the newest list per author.
    return known + storedRelayListsOf(missing)
}

private suspend fun OneShotRelayAccess.storedRelayListsOf(people: Set<HexKey>): Map<HexKey, AdvertisedRelayListEvent> =
    people
        .chunked(MAX_FILTER_VALUES)
        .flatMap { query(Filter(authors = it, kinds = listOf(AdvertisedRelayListEvent.KIND))) }
        .filterIsInstance<AdvertisedRelayListEvent>()
        .groupBy { it.pubKey }
        .mapValues { (_, lists) -> lists.maxBy { it.createdAt } }
