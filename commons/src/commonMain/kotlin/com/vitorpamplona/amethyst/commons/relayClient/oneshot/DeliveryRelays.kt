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

import com.vitorpamplona.amethyst.commons.model.BroadcastRelayPlanner
import com.vitorpamplona.amethyst.commons.relays.dialableReadRelays
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.fastForEach
import com.vitorpamplona.quartz.nip01Core.core.isValid
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.isDialableFromOthers
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** More read relays than this in one person's list are a mistake or a trap: the rest are left out. */
const val MAX_INBOX_RELAYS_PER_PERSON = 15

/** The relay hints of one event that are asked for relay lists: whoever wrote the event chose them, and amy dials each. */
const val MAX_HINT_RELAYS = 10

/** [DeliveryRelays] for a single [event]. */
suspend fun OneShotRelayAccess.deliveryRelaysOf(
    event: Event,
    timeoutMs: Long = DELIVERY_LOOKUP_MS,
): Set<NormalizedRelayUrl> = DeliveryRelays(this).of(event, timeoutMs)

/**
 * Where NIP-65 sends an event, signed by anyone: the author's write relays and the read relays of each person
 * in its `p` and `P` tags, unless the event is a list of people ([BroadcastRelayPlanner.isListOfPeople]).
 * Unlike the planner, which routes what the logged-in account posts, this needs no account. Someone
 * without a relay list adds nothing.
 *
 * One of these serves a whole run: a list the store lacks is looked up at the bootstrap relays and at the
 * hint in the person's tag, and nobody is looked up twice at the same relay.
 */
class DeliveryRelays(
    private val access: OneShotRelayAccess,
) {
    private val oneAtATime = Mutex()

    /** Where each person whose list was missing has been looked up. */
    private val askedAt = mutableMapOf<HexKey, MutableSet<NormalizedRelayUrl>>()

    suspend fun of(
        event: Event,
        timeoutMs: Long = DELIVERY_LOOKUP_MS,
    ): Set<NormalizedRelayUrl> {
        val tagged = if (BroadcastRelayPlanner.isListOfPeople(event)) emptyMap() else hintsByPerson(event)
        val lists = relayListsOf(tagged.keys + event.pubKey, tagged, timeoutMs)

        val relays = LinkedHashSet<NormalizedRelayUrl>()
        lists[event.pubKey]?.dialableWriteRelays()?.let(relays::addAll)
        tagged.keys.forEach { person -> lists[person]?.dialableReadRelays()?.take(MAX_INBOX_RELAYS_PER_PERSON)?.let(relays::addAll) }
        return relays
    }

    /** Everyone [event] tags, with the first usable relay hint for them. */
    private fun hintsByPerson(event: Event): Map<HexKey, NormalizedRelayUrl?> {
        val hints = LinkedHashMap<HexKey, NormalizedRelayUrl?>()
        val used = mutableSetOf<NormalizedRelayUrl>()
        event.tags.fastForEach { tag ->
            if (tag.size < 2 || (tag[0] != "p" && tag[0] != "P") || !tag[1].isValid() || hints[tag[1]] != null) return@fastForEach
            val hint = tag.getOrNull(2)?.let(RelayUrlNormalizer::normalizeOrNull)?.takeIf { it.isDialableFromOthers() }
            hints[tag[1]] = hint?.takeIf { it in used || (used.size < MAX_HINT_RELAYS && used.add(it)) }
        }
        return hints
    }

    private suspend fun relayListsOf(
        people: Set<HexKey>,
        hints: Map<HexKey, NormalizedRelayUrl?>,
        timeoutMs: Long,
    ): Map<HexKey, AdvertisedRelayListEvent> {
        val known = storedRelayListsOf(people)
        val missing = people - known.keys
        if (missing.isEmpty()) return known
        // Someone else's lookup may be the same people's: wait for it instead of asking again.
        oneAtATime.withLock {
            val asks = mutableMapOf<NormalizedRelayUrl, MutableList<HexKey>>()
            val bootstrap = access.bootstrapRelays()
            missing.forEach { person ->
                val before = askedAt.getOrPut(person) { mutableSetOf() }
                (bootstrap + listOfNotNull(hints[person])).forEach { if (before.add(it)) asks.getOrPut(it) { mutableListOf() }.add(person) }
            }
            if (asks.isNotEmpty()) access.fetch(asks.mapValues { (_, authors) -> authors.chunked(MAX_FILTER_VALUES, ::relayListFilter) }, timeoutMs)
        }
        // From the store, not the response: it keeps only the newest list per author.
        return known + storedRelayListsOf(missing)
    }

    private suspend fun storedRelayListsOf(people: Set<HexKey>): Map<HexKey, AdvertisedRelayListEvent> =
        people
            .chunked(MAX_FILTER_VALUES)
            .flatMap { access.query(relayListFilter(it)) }
            .filterIsInstance<AdvertisedRelayListEvent>()
            .groupBy { it.pubKey }
            .mapValues { (_, lists) -> lists.maxBy { it.createdAt } }

    private fun relayListFilter(authors: List<HexKey>) = Filter(authors = authors.toList(), kinds = listOf(AdvertisedRelayListEvent.KIND))
}

private const val DELIVERY_LOOKUP_MS = 8_000L
