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

import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip29RelayGroups.isGroupScoped
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/** A parsed `hex` / `note1` / `nevent1` / `naddr1` (optionally `nostr:`-prefixed) or `kind:pubkey:d` event reference. */
class EventRef(
    val input: String,
    val filter: Filter,
    val hints: Set<NormalizedRelayUrl>,
    val author: HexKey?,
) {
    companion object {
        /** Parses [input]; anything that does not name an event throws [IllegalArgumentException]. */
        fun parse(input: String): EventRef {
            val code = input.trim().removePrefix("nostr:")
            if (code.length == 64 && code.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }) {
                return EventRef(input, Filter(ids = listOf(code.lowercase()), limit = 1), emptySet(), null)
            }
            Address.parse(code)?.let { return ofAddress(input, it, emptySet()) }
            return when (val entity = Nip19Parser.uriToRoute(code)?.entity) {
                is NNote -> {
                    EventRef(input, Filter(ids = listOf(entity.hex), limit = 1), emptySet(), null)
                }

                is NEvent -> {
                    EventRef(input, Filter(ids = listOf(entity.hex), limit = 1), entity.relay.toSet(), entity.author)
                }

                is NAddress -> {
                    ofAddress(input, entity.address(), entity.relay.toSet())
                }

                else -> {
                    throw IllegalArgumentException("not an event reference: '$input' (expects a 64-hex id, note1…, nevent1…, naddr1… or kind:pubkey:d)")
                }
            }
        }

        /** The latest version at [address]. */
        fun ofAddress(
            input: String,
            address: Address,
            hints: Set<NormalizedRelayUrl>,
        ): EventRef = EventRef(input, filterOf(address), hints, address.pubKeyHex)

        /**
         * The event [address] names. A replaceable kind (0, 3, 10000-19999) has no `d` tag: its naddr
         * carries an empty one, and `#d: [""]` would match nothing. Same rule as FilterMissingAddressables.
         */
        fun filterOf(address: Address): Filter =
            Filter(
                kinds = listOf(address.kind),
                authors = listOf(address.pubKeyHex),
                tags = if (address.kind < 25000 && address.dTag.isBlank()) null else mapOf("d" to listOf(address.dTag)),
                limit = 1,
            )
    }
}

/** An event located through the store or relays, with the relays that served it. */
class LocatedEvent(
    val event: Event,
    val seenOn: Set<NormalizedRelayUrl>,
    /** `cache` when the store answered, `relays` otherwise. */
    val source: String,
)

/**
 * Outbox-model event lookup over a [OneShotRelayAccess]: the store first, then the
 * reference's hint relays, its author's NIP-65 outbox and the bootstrap set.
 */
object EventLocator {
    /**
     * Store-first lookup of [ref], skipping the store when [refresh] is set. Returns the
     * newest match — an `naddr` names a replaceable slot — or null when nobody has it or a
     * deletion in the store covers it. [LocatedEvent.seenOn] is where it came from: on a store
     * hit the reference's hints, or without any its author's write relays ([storedHints]; none for
     * NIP-29 group content), else the relays that served it. With [only], a store miss asks those
     * relays and no others.
     */
    suspend fun locate(
        access: OneShotRelayAccess,
        ref: EventRef,
        refresh: Boolean,
        timeoutMs: Long,
        only: Set<NormalizedRelayUrl> = emptySet(),
    ): LocatedEvent? {
        if (!refresh) {
            access.query(ref.filter).maxByOrNull { it.createdAt }?.let {
                // A group's content is on its host relay only: its author's outbox is no place to
                // look for it, nor to answer it, which would publish the group's talk.
                return LocatedEvent(it, ref.hints.ifEmpty { if (it.isGroupScoped()) emptySet() else storedHints(access, it) }, "cache")
            }
        }

        val outbox = if (only.isEmpty()) ref.author?.let { authorOutbox(access, it, timeoutMs) } else null
        val relays = only.ifEmpty { ref.hints + outbox?.relays.orEmpty() + access.bootstrapRelays() }
        var received = access.fetch(relays, ref.filter, timeoutMs).filter { (_, event) -> ref.filter.match(event) }
        if (received.isEmpty() && ref.author != null && outbox?.checkedNow == false) {
            // The author may have moved since their list was stored: ask where they write now.
            val moved = movedTo(access, ref.author, relays, timeoutMs)
            received = access.fetch(moved, ref.filter, timeoutMs).filter { (_, event) -> ref.filter.match(event) }
        }
        val live = access.withoutStoredDeletions(received.map { it.second }.distinctBy { it.id }).mapTo(HashSet()) { it.id }
        val matches = received.filter { it.second.id in live }
        val newest = matches.maxByOrNull { it.second.createdAt }?.second ?: return null
        val seenOn = matches.filter { it.second.id == newest.id }.mapTo(mutableSetOf()) { it.first }
        return LocatedEvent(newest, seenOn, "relays")
    }

    /**
     * Where a stored [event] most likely lives, for the relay slot of a tag pointing at it: its
     * author's NIP-65 write relays as the store holds them. The store does not keep which relay
     * served an event, and the app writes the relay it saw the note on, usually that outbox.
     * Only relays others can dial: callers fetch from and publish to [LocatedEvent.seenOn],
     * and a reader can't use a hint at someone's localhost or LAN (the app's `relayHints`
     * drop them the same way).
     */
    suspend fun storedHints(
        access: OneShotRelayAccess,
        event: Event,
    ): Set<NormalizedRelayUrl> =
        access
            .relayListOf(event.pubKey)
            ?.dialableWriteRelays()
            ?.toSet() ?: emptySet()

    /**
     * Where [author] writes that was not [asked] yet, by their relay list as it is now: for a lookup
     * that found nothing through a stored one. Empty where lists are kept current some other way.
     */
    suspend fun movedTo(
        access: OneShotRelayAccess,
        author: HexKey,
        asked: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): Set<NormalizedRelayUrl> = if (access.relayListTrust == null) emptySet() else authorOutboxRelays(access, author, timeoutMs, refresh = true) - asked

    /** [author]'s NIP-65 write relays: [authorOutbox] for a caller that only wants those. */
    suspend fun authorOutboxRelays(
        access: OneShotRelayAccess,
        author: HexKey,
        timeoutMs: Long,
        refresh: Boolean = false,
        hints: Set<NormalizedRelayUrl> = emptySet(),
    ): Set<NormalizedRelayUrl> = authorOutbox(access, author, timeoutMs, refresh, hints).relays

    /**
     * [author]'s NIP-65 write relays. The stored list answers while it is trusted
     * ([OneShotRelayAccess.relayListTrust]); on a miss, once it is older than that, or with [refresh],
     * the bootstrap and index relays, the ones the old list names and the [hints] that came with the
     * author's name are asked. When none of them
     * has a list, the stored one still counts.
     */
    suspend fun authorOutbox(
        access: OneShotRelayAccess,
        author: HexKey,
        timeoutMs: Long,
        refresh: Boolean = false,
        hints: Set<NormalizedRelayUrl> = emptySet(),
    ): AuthorOutbox = authorOutboxes(access, listOf(author), timeoutMs, refresh, hints).getValue(author)

    /** [authorOutbox] of each of [authors], those that have to be looked up all in one request per relay. */
    suspend fun authorOutboxes(
        access: OneShotRelayAccess,
        authors: Collection<HexKey>,
        timeoutMs: Long,
        refresh: Boolean = false,
        hints: Set<NormalizedRelayUrl> = emptySet(),
    ): Map<HexKey, AuthorOutbox> {
        val known = LinkedHashMap<HexKey, AuthorOutbox>()
        val toAsk = LinkedHashMap<HexKey, Set<NormalizedRelayUrl>>()
        authors.distinct().forEach { author ->
            val stored = access.relayListOf(author)
            if (stored != null && !refresh && isTrusted(access, author)) {
                known[author] = AuthorOutbox(stored.dialableOutbox(), checkedNow = false)
            } else {
                toAsk[author] = stored.dialableOutbox()
            }
        }
        if (toAsk.isEmpty()) return known

        val everywhere = hints + access.bootstrapRelays() + access.indexRelays()
        val asked = HashMap<NormalizedRelayUrl, MutableList<HexKey>>()
        toAsk.forEach { (author, oldOutbox) -> (everywhere + oldOutbox).forEach { asked.getOrPut(it) { mutableListOf() }.add(author) } }
        val filters = asked.mapValues { (_, people) -> people.chunked(AUTHORS_PER_FILTER) { Filter(authors = it.toList(), kinds = listOf(AdvertisedRelayListEvent.KIND), limit = it.size) } }
        val answered = if (filters.isEmpty()) emptySet() else access.fetch(filters, timeoutMs).mapTo(HashSet()) { it.second.pubKey }
        toAsk.keys.forEach { known[it] = checked(access, it, answered = it in answered) }
        return known
    }

    /**
     * [author]'s write relays right after relays were asked for their list, and [answered] with one or did
     * not. Remembers that the stored list is current.
     */
    internal suspend fun checked(
        access: OneShotRelayAccess,
        author: HexKey,
        answered: Boolean,
    ): AuthorOutbox {
        val current = access.relayListOf(author)
        if (current != null) {
            access.relayListTrust?.trust(author, TimeUtils.now() + if (answered) RELAY_LIST_TRUST_SECS else RELAY_LIST_RETRY_SECS)
        }
        return AuthorOutbox(current.dialableOutbox(), checkedNow = true)
    }

    private suspend fun isTrusted(
        access: OneShotRelayAccess,
        author: HexKey,
    ): Boolean {
        val trust = access.relayListTrust ?: return true
        return (trust.trustedUntil(author) ?: 0) > TimeUtils.now()
    }

    private fun AdvertisedRelayListEvent?.dialableOutbox(): Set<NormalizedRelayUrl> = this?.dialableWriteRelays()?.toSet().orEmpty()

    /** People change relays rarely, and a lookup that comes back empty asks again anyway. */
    private const val RELAY_LIST_TRUST_SECS = 3 * 24 * 60 * 60L

    /** After a check no relay answered with a list: offline, or the list is gone from all of them. */
    private const val RELAY_LIST_RETRY_SECS = 60 * 60L

    /** How many authors one filter names: relays cap them. */
    private const val AUTHORS_PER_FILTER = 100
}

/** An author's write relays, and whether the network was asked for them in this very call. */
class AuthorOutbox(
    val relays: Set<NormalizedRelayUrl>,
    val checkedNow: Boolean,
)
