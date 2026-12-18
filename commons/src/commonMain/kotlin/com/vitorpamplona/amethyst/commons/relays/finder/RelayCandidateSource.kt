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
package com.vitorpamplona.amethyst.commons.relays.finder

import com.vitorpamplona.amethyst.commons.defaults.DefaultIndexerRelayList
import com.vitorpamplona.amethyst.commons.defaults.DefaultSearchRelayList
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.dialableReadRelays
import com.vitorpamplona.amethyst.commons.relays.dialableRelays
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageRelayListEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.isDialableFromOthers
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip50Search.SearchRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.IndexerRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet

/*
 * Where the Relay Finder's candidates come from (plan §5) and how they merge. A role the follows
 * publish a list for is recommended only from that same list kind (a DM inbox from the follows'
 * 10050s, an outbox from their 10002 write relays, ...), plus the app's own defaults for it. The
 * other roles, private everywhere, fall back to the relays the app talks to and NIP-66 discovery.
 */

/** The kind of the follows' lists that recommend relays for [role], or null when no one publishes it. */
fun RelayRole.followListKind(): Int? =
    when (this) {
        RelayRole.OUTBOX, RelayRole.INBOX -> AdvertisedRelayListEvent.KIND
        RelayRole.DM_INBOX -> DmRelayListEvent.KIND
        RelayRole.KEY_PACKAGE -> KeyPackageRelayListEvent.KIND
        RelayRole.SEARCH -> SearchRelayListEvent.KIND
        RelayRole.INDEXER -> IndexerRelayListEvent.KIND
        else -> null
    }

/** Whether the follows publish a list for [role] the Finder can count. */
fun RelayRole.hasFollowSource(): Boolean = followListKind() != null

/**
 * [role]'s relays in someone else's list [event] (of [followListKind]), only relays others may
 * dial; null when the event is not that list. Search and indexer lists count their public relays.
 */
fun RelayRole.relaysOf(event: Event): List<NormalizedRelayUrl>? =
    when {
        this == RelayRole.OUTBOX && event is AdvertisedRelayListEvent -> event.dialableWriteRelays()
        this == RelayRole.INBOX && event is AdvertisedRelayListEvent -> event.dialableReadRelays()
        this == RelayRole.DM_INBOX && event is DmRelayListEvent -> event.dialableRelays()
        this == RelayRole.KEY_PACKAGE && event is KeyPackageRelayListEvent -> event.dialableRelays()
        this == RelayRole.SEARCH && event is SearchRelayListEvent -> event.publicRelays().filter { it.isDialableFromOthers() }
        this == RelayRole.INDEXER && event is IndexerRelayListEvent -> event.publicRelays().filter { it.isDialableFromOthers() }
        else -> null
    }

/** The lists that keep the user's own events, where a profile-and-lists indexer has no place. */
fun RelayRole.holdsUserData(): Boolean = this == RelayRole.OUTBOX || this == RelayRole.INBOX || this == RelayRole.DM_INBOX || this == RelayRole.KEY_PACKAGE || this == RelayRole.PRIVATE_HOME

/** Fewer candidates than this used by follows, and "used by follows" starts off: it would hide too much. */
const val MIN_FOLLOW_CANDIDATES = 3

/**
 * The filters the Finder opens with: "used by follows" when the follows use at least
 * [MIN_FOLLOW_CANDIDATES] relays the user doesn't already have, nothing otherwise.
 */
fun defaultFilters(
    role: RelayRole,
    candidates: List<RelayCandidate>,
): Set<FinderFilter> {
    if (!role.hasFollowSource()) return emptySet()
    val byFollows = candidates.count { !it.inMyList && it.followsUsing > 0 }
    return if (byFollows >= MIN_FOLLOW_CANDIDATES) setOf(FinderFilter.USED_BY_FOLLOWS) else emptySet()
}

/** The relays the app ships as defaults for [role], used where the follows' lists are private. */
fun RelayRole.defaultRelays(): Set<NormalizedRelayUrl> =
    when (this) {
        RelayRole.SEARCH -> DefaultSearchRelayList
        RelayRole.INDEXER -> DefaultIndexerRelayList
        else -> emptySet()
    }

/**
 * For each relay, the follows who declare it for [role], most-used relay first. [relaysOf] returns
 * one follow's relays for the role, or null when the app has not seen their list.
 */
fun followsPerRelay(
    follows: Collection<HexKey>,
    relaysOf: (HexKey) -> Collection<NormalizedRelayUrl>?,
): Map<NormalizedRelayUrl, List<HexKey>> {
    val map = HashMap<NormalizedRelayUrl, MutableList<HexKey>>()
    follows.forEach { pubkey ->
        relaysOf(pubkey)?.toSet()?.forEach { relay -> map.getOrPut(relay) { mutableListOf() }.add(pubkey) }
    }
    return map.entries
        .sortedWith(compareByDescending<Map.Entry<NormalizedRelayUrl, MutableList<HexKey>>> { it.value.size }.thenBy { it.key.url })
        .associateTo(LinkedHashMap()) { it.key to it.value }
}

/** One follow's list for [role] in the cache, or null when the app has not seen it. */
fun Account.cachedFollowList(
    role: RelayRole,
    pubkey: HexKey,
): Event? =
    when (role) {
        RelayRole.OUTBOX, RelayRole.INBOX -> cache.getUserIfExists(pubkey)?.authorRelayList()
        RelayRole.DM_INBOX -> cache.getUserIfExists(pubkey)?.dmInboxRelayList()
        RelayRole.KEY_PACKAGE -> cache.getAddressableNoteIfExists(KeyPackageRelayListEvent.createAddress(pubkey))?.event
        RelayRole.SEARCH -> cache.getAddressableNoteIfExists(SearchRelayListEvent.createAddress(pubkey))?.event
        RelayRole.INDEXER -> cache.getAddressableNoteIfExists(IndexerRelayListEvent.createAddress(pubkey))?.event
        else -> null
    }

/**
 * [followsPerRelay] for the account's follows, each follow's list being the newest of the cached
 * one and the one in [fetched] (by pubkey, read from relays by the Finder).
 */
fun Account.followsPerRelayFor(
    role: RelayRole,
    fetched: Map<HexKey, Event> = emptyMap(),
): Map<NormalizedRelayUrl, List<HexKey>> {
    if (!role.hasFollowSource()) return emptyMap()
    return followsPerRelay(kind3FollowList.flow.value.authors) { pubkey ->
        val cached = cachedFollowList(role, pubkey)
        val newest = listOfNotNull(cached, fetched[pubkey]).maxByOrNull { it.createdAt }
        newest?.let { role.relaysOf(it) }
    }
}

/** Everything the Finder has gathered so far for one role. Each field fills in as its source answers. */
data class FinderInputs(
    val role: RelayRole,
    /** The relays already in the role, in the user's order. */
    val myRelays: List<NormalizedRelayUrl> = emptyList(),
    val blocked: Set<NormalizedRelayUrl> = emptySet(),
    /** The relay being replaced: never offered as its own replacement. */
    val replacing: NormalizedRelayUrl? = null,
    /** Ordered most-used first; see [followsPerRelay]. */
    val follows: Map<NormalizedRelayUrl, List<HexKey>> = emptyMap(),
    /** The relays the app knows, busiest first. */
    val known: List<NormalizedRelayUrl> = emptyList(),
    val nip66: Map<NormalizedRelayUrl, Nip66RelayReport> = emptyMap(),
    val info: Map<NormalizedRelayUrl, Nip11RelayInformation> = emptyMap(),
    /** Everyone the user follows, to recognize a relay run by one of them. */
    val following: Set<HexKey> = emptySet(),
    val results: Map<NormalizedRelayUrl, RelayResult> = emptyMap(),
    val testing: Set<NormalizedRelayUrl> = emptySet(),
)

object CandidateLimits {
    const val FOLLOWS = 60
    const val KNOWN = 30
    const val NIP66 = 40
    const val FOLLOW_SAMPLE = 5
}

/**
 * Merges the sources into one list: the follows' relays (most-used first), the known ones
 * (busiest first) and NIP-66's (fastest first), each relay once with every source it came from,
 * then the relays already in the role, last. Blocked relays are dropped, and so are local relays
 * where the role is published to others (NIP-65). Relays known to fall short sort last; among the
 * rest, the ones run by someone the user follows come first, then the checked ones, then by fit,
 * keeping the source order within each.
 */
fun buildCandidates(inputs: FinderInputs): List<RelayCandidate> {
    val role = inputs.role

    fun allowed(relay: NormalizedRelayUrl) = relay != inputs.replacing && relay !in inputs.blocked && role.list?.accepts(relay) != false

    // An indexer only keeps profiles and lists: never a place for the user's posts, notifications or DMs.
    val skipIndexers = role.holdsUserData()

    val sources = LinkedHashMap<NormalizedRelayUrl, MutableSet<CandidateSource>>()

    fun add(
        relay: NormalizedRelayUrl,
        source: CandidateSource?,
    ) {
        if (!allowed(relay)) return
        // The user's own relays (source null) always show, as context.
        if (source != null && skipIndexers && relay in DefaultIndexerRelayList && relay !in inputs.myRelays) return
        val set = sources.getOrPut(relay) { mutableSetOf() }
        if (source != null) set.add(source)
    }

    inputs.myRelays.forEach { add(it, null) }
    inputs.follows.keys
        .take(CandidateLimits.FOLLOWS)
        .forEach { add(it, CandidateSource.FOLLOWS) }

    val defaults = role.defaultRelays()
    defaults.forEach { add(it, CandidateSource.KNOWN) }
    // A list the follows publish is recommended only from that list: a relay the app merely talks
    // to, or one NIP-66 lists, says nothing about how good it is for this job.
    val sameKindOnly = role.hasFollowSource()
    // Known relays matter for the roles anyone's relay can do; a search or indexer relay is special.
    val knownForRole =
        when (role) {
            RelayRole.SEARCH -> {
                inputs.known.filter { relay ->
                    inputs.nip66[relay]?.let { 50 in it.supportedNips } == true ||
                        inputs.info[relay]?.supported_nips?.any { it.trim() == "50" } == true
                }
            }

            else -> {
                inputs.known
            }
        }
    if (!sameKindOnly) {
        knownForRole
            // Stable: a relay run by someone the user follows makes the cut however quiet it is.
            .sortedBy { inputs.info[it]?.operatorKey() !in inputs.following }
            .take(CandidateLimits.KNOWN)
            .forEach { add(it, CandidateSource.KNOWN) }

        inputs.nip66.values
            .filter { RoleFitRules.nip66Suits(role, it) && allowed(it.relay) }
            .sortedBy { it.rttOpenMs ?: Long.MAX_VALUE }
            .take(CandidateLimits.NIP66)
            .forEach { add(it.relay, CandidateSource.NIP66) }
    }
    // A relay the user or their follows already use also gets NIP-66's word on it.
    sources.keys.forEach { relay -> if (relay in inputs.nip66) sources[relay]?.add(CandidateSource.NIP66) }

    val mine = inputs.myRelays.toSet()
    val candidates =
        sources.map { (relay, from) ->
            val users = inputs.follows[relay].orEmpty()
            val info = inputs.info[relay]
            val evidence =
                FitEvidence(
                    info = info,
                    nip66 = inputs.nip66[relay],
                    result = inputs.results[relay],
                    // A monitor that measured it reached it.
                    reachable = if (inputs.nip66[relay]?.rttOpenMs != null) true else null,
                    roleDefault = relay in defaults,
                )
            val ticks = evaluateFit(role, evidence)
            RelayCandidate(
                relay = relay,
                sources = from.toImmutableSet(),
                followsUsing = users.size,
                followSample = users.take(CandidateLimits.FOLLOW_SAMPLE).toImmutableList(),
                inMyList = relay in mine,
                paid = info?.limitation?.payment_required ?: inputs.nip66[relay]?.requiresPayment,
                fit = foldFit(ticks),
                result = inputs.results[relay],
                testing = relay in inputs.testing,
                info = info,
                operator = info?.operatorKey()?.takeIf { it in inputs.following },
                failing = ticks.filter { it.second == false }.map { it.first }.toImmutableList(),
            )
        }

    // Stable: within each band the merge order above (source priority) stays.
    return candidates.sortedWith(
        compareBy<RelayCandidate> { it.inMyList }
            .thenBy { it.fit == RoleFit.POOR }
            .thenBy { it.operator == null }
            .thenBy { it.result == null }
            .thenBy { it.fit.rank() },
    )
}

/**
 * Who the relay says runs it (NIP-11 `pubkey`), in hex. Only the relay's word: nothing in the
 * document proves the key's owner agrees.
 */
fun Nip11RelayInformation.operatorKey(): HexKey? {
    val key = pubkey?.trim()?.ifEmpty { null } ?: return null
    return if (key.length == 64 && key.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) key.lowercase() else decodePublicKeyAsHexOrNull(key)
}

/** Where a fit sorts: the best first, the untested before the ones known to fall short. */
private fun RoleFit.rank(): Int =
    when (this) {
        RoleFit.GREAT -> 0
        RoleFit.GOOD -> 1
        RoleFit.UNKNOWN -> 2
        RoleFit.POOR -> 3
    }

/**
 * The candidates [filters] keep. USED_BY_FOLLOWS keeps relays at least one follow uses or runs; FREE and
 * PAID keep either side of NIP-11's `payment_required` (a relay that says nothing counts as free),
 * and both together keep both. The user's own relays always stay, as context.
 */
fun applyFilters(
    candidates: List<RelayCandidate>,
    filters: Set<FinderFilter>,
): List<RelayCandidate> {
    val free = FinderFilter.FREE in filters
    val paid = FinderFilter.PAID in filters
    return candidates.filter { c ->
        if (c.inMyList) return@filter true
        if (FinderFilter.USED_BY_FOLLOWS in filters && c.followsUsing == 0 && c.operator == null) return@filter false
        if (free != paid) {
            val isPaid = c.paid == true
            if (free && isPaid) return@filter false
            if (paid && !isPaid) return@filter false
        }
        true
    }
}

/**
 * [candidates] in the order [order] gives them, so results that arrive later change a card in place
 * instead of moving it. One [order] does not name (just found) goes after the ones it does; the
 * user's own relays stay last.
 */
fun keepOrder(
    candidates: List<RelayCandidate>,
    order: List<NormalizedRelayUrl>,
): List<RelayCandidate> {
    val at = HashMap<NormalizedRelayUrl, Int>(order.size)
    order.forEachIndexed { index, relay -> at[relay] = index }
    return candidates.sortedWith(compareBy<RelayCandidate> { it.inMyList }.thenBy { at[it.relay] ?: Int.MAX_VALUE })
}
