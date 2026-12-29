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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.amethyst.commons.relays.supportsNip
import com.vitorpamplona.amethyst.commons.search.SearchQuery
import com.vitorpamplona.amethyst.commons.search.SearchResultSorter
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Puts what search relays returned in order, best first. Rank everything before cutting it to a
 * limit: a relay answers newest first or in an order of its own, so a cut taken there drops the
 * very person who was looked for.
 */
object SearchRanking {
    /**
     * The newest profile of each person in [received], those whose name is [query] first, then names
     * that start with it, that have a word that does, that contain it, then NIP-05 and lightning
     * addresses, and last the ones that matched on something else (their bio). Anyone can take a
     * name, so people who match equally well are told apart by the relays: who more of them returned,
     * and nearer the top, comes first. [received] keeps each relay's own order.
     */
    fun profiles(
        received: List<Pair<NormalizedRelayUrl, Event>>,
        query: String,
    ): List<MetadataEvent> {
        val wanted = query.trim().removePrefix("@").lowercase()
        val newest = LinkedHashMap<HexKey, MetadataEvent>()
        received.forEach { (_, event) ->
            if (event is MetadataEvent && event.createdAt > (newest[event.pubKey]?.createdAt ?: Long.MIN_VALUE)) newest[event.pubKey] = event
        }
        val standing = standingOf(received)
        // Reading a profile parses its JSON, and a sort compares each one many times.
        val tiers = newest.mapValues { (_, profile) -> tierOf(profile, wanted) }
        return newest.values.sortedWith(compareBy<MetadataEvent> { tiers.getValue(it.pubKey) }.thenByDescending { standing[it.pubKey] ?: 0.0 })
    }

    /** Reciprocal rank fusion: every relay's list adds a little for each person in it, more the higher they stand. */
    private fun standingOf(received: List<Pair<NormalizedRelayUrl, Event>>): Map<HexKey, Double> {
        val standing = HashMap<HexKey, Double>()
        received.groupBy({ it.first }, { it.second.pubKey }).values.forEach { people ->
            people.distinct().forEachIndexed { place, person -> standing[person] = (standing[person] ?: 0.0) + 1.0 / (FUSION + place) }
        }
        return standing
    }

    private fun tierOf(
        profile: MetadataEvent,
        wanted: String,
    ): Int {
        val metadata = profile.contactMetaData() ?: return LAST
        val names = listOfNotNull(metadata.name, metadata.displayName).map { it.trim().lowercase() }
        // `_@domain` is how a domain names its one person, so the domain is their address.
        val addresses = listOfNotNull(metadata.nip05, metadata.lud16).map { it.trim().lowercase().removePrefix("_@") }
        return when {
            names.any { it == wanted } || addresses.any { it == wanted } -> 0
            names.any { it.startsWith(wanted) } -> 1
            names.any { name -> name.split(NOT_WORD).any { it.startsWith(wanted) } } -> 2
            names.any { wanted in it } -> 3
            addresses.any { it.startsWith(wanted) } -> 4
            addresses.any { wanted in it } -> 5
            else -> LAST
        }
    }

    /** [events] by how well they match the free text of [query], the newer first among equals. Without any text, newest first. */
    fun notes(
        events: List<Event>,
        query: SearchQuery,
    ): List<Event> {
        val newestFirst = events.sortedByDescending { it.createdAt }
        if (query.text.isBlank()) return newestFirst
        val scores = newestFirst.associate { it.id to SearchResultSorter.scoreEvent(it, query.text) }
        return newestFirst.sortedByDescending { scores.getValue(it.id) }
    }

    /**
     * Where to search for the posts of [authors] (the `from:` of a query): their own write relays
     * that say they support NIP-50, which hold everything these people wrote, unlike a public
     * search relay. [writeRelaysOf] looks all of them up at once; [infoOf] gives a relay's NIP-11
     * document, null when there is none.
     */
    suspend fun relaysOfAuthors(
        authors: Collection<HexKey>,
        writeRelaysOf: suspend (List<HexKey>) -> Map<HexKey, Collection<NormalizedRelayUrl>>,
        infoOf: suspend (NormalizedRelayUrl) -> Nip11RelayInformation?,
        infoTimeoutMs: Long = 3_000,
    ): AuthorSearchRelays =
        coroutineScope {
            val people = authors.distinct()
            val asked = people.take(MAX_AUTHORS)
            val relaysOf = writeRelaysOf(asked).mapValues { it.value.take(RELAYS_PER_AUTHOR) }
            val searchable =
                relaysOf.values
                    .flatten()
                    .distinct()
                    .map { relay -> async { relay.takeIf { withTimeoutOrNull(infoTimeoutMs) { infoOf(relay) }?.supportsNip(50) == true } } }
                    .awaitAll()
                    .filterNotNull()
                    .toSet()
            AuthorSearchRelays(searchable, coverAll = asked.size == people.size && asked.all { author -> relaysOf[author].orEmpty().any { it in searchable } })
        }

    private const val LAST = 6

    /** The usual constant of the method: large enough that being in two lists beats the top of one. */
    private const val FUSION = 60
    private const val MAX_AUTHORS = 10
    private const val RELAYS_PER_AUTHOR = 5
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")
}

/** The relays to search for what some people wrote. */
class AuthorSearchRelays(
    val relays: Set<NormalizedRelayUrl>,
    /** Whether each of them writes to one of [relays]. If not, the usual search relays are needed too. */
    val coverAll: Boolean,
)
