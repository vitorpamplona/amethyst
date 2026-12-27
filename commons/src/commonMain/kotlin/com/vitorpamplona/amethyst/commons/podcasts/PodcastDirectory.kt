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
package com.vitorpamplona.amethyst.commons.podcasts

import com.vitorpamplona.amethyst.commons.actions.notes.EventIdPrefix
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.withoutStoredDeletions
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nipF4Podcasts.authored.AuthoredPodcastsEvent
import com.vitorpamplona.quartz.nipF4Podcasts.episode.PodcastEpisodeEvent
import com.vitorpamplona.quartz.nipF4Podcasts.metadata.PodcastMetadataEvent

/** Someone to look podcasts up for, with the relays their code or NIP-05 address suggested. */
data class PodcastPerson(
    val pubKey: HexKey,
    val hints: Set<NormalizedRelayUrl> = emptySet(),
)

/** An author a show names. [verified] when that author's own podcast list names the show back. */
data class PodcastAuthorClaim(
    val pubKey: HexKey,
    val role: String?,
    val verified: Boolean,
)

/** One NIP-F4 show: the key it publishes with, what it says of itself, and its newest episodes, newest first. */
class PodcastListing(
    val pubKey: HexKey,
    val show: PodcastMetadataEvent?,
    val authors: List<PodcastAuthorClaim>,
    val episodes: List<PodcastEpisodeEvent>,
) {
    /** One of the "Mock Podcast" flood. Left out where shows are discovered, returned when asked for by key. */
    val isMockSpam: Boolean get() = show?.isMockSpam() == true
}

/**
 * NIP-F4 shows by who makes them. A show is its own key, so a person's shows are their key's own, plus
 * those their podcast list names whose metadata names them back. The NIP text gives that list kind
 * 10164 and its example 10064, so both are read.
 *
 * Every show is read from its own NIP-65 write relays and the hints it came with, and from
 * [alsoRelays]; [onlyRelays], when given, replaces all of that.
 */
class PodcastDirectory(
    private val access: OneShotRelayAccess,
    private val timeoutMs: Long,
    private val onlyRelays: Set<NormalizedRelayUrl> = emptySet(),
    private val alsoRelays: Set<NormalizedRelayUrl> = emptySet(),
) {
    /** Where [person]'s events are: never the reader's own relays, unless nothing better is known. */
    suspend fun relaysOf(person: PodcastPerson): Set<NormalizedRelayUrl> {
        if (onlyRelays.isNotEmpty()) return onlyRelays
        val theirs = EventLocator.authorOutboxRelays(access, person.pubKey, timeoutMs) + person.hints
        return theirs.ifEmpty { access.bootstrapRelays() } + alsoRelays
    }

    /** The show [person]'s own key publishes, with its newest [episodes]; null when it has neither metadata nor episodes. */
    suspend fun ownShow(
        person: PodcastPerson,
        episodes: Int,
        verifyAuthors: Boolean = true,
    ): PodcastListing? {
        val key = listOf(person.pubKey)
        // Two filters: in one, `limit` counts episodes first and the older metadata never comes.
        val filters =
            listOfNotNull(
                Filter(kinds = listOf(PodcastMetadataEvent.KIND), authors = key, limit = 1),
                if (episodes > 0) Filter(kinds = listOf(PodcastEpisodeEvent.KIND), authors = key, limit = episodes) else null,
            )
        val events = read(relaysOf(person), filters)
        val show = events.filterIsInstance<PodcastMetadataEvent>().maxByOrNull { it.createdAt }
        val newest =
            events
                .filterIsInstance<PodcastEpisodeEvent>()
                .sortedByDescending { it.createdAt }
                .take(episodes)
        if (show == null && newest.isEmpty()) return null
        return PodcastListing(person.pubKey, show, authorsOf(show, verifyAuthors), newest)
    }

    /** The shows of others [person] makes: in their podcast list, and naming them as an author. */
    suspend fun showsBy(
        person: PodcastPerson,
        episodes: Int,
    ): List<PodcastListing> {
        val relays = relaysOf(person)
        return listedShows(listOf(person.pubKey), relays)[person.pubKey]
            .orEmpty()
            .filter { it != person.pubKey }
            .take(MAX_SHOWS)
            .mapNotNull { ownShow(PodcastPerson(it, relays), episodes) }
            .filter { listing -> !listing.isMockSpam && listing.show?.claimedAuthors()?.any { it.pubKey == person.pubKey } == true }
    }

    /** [person]'s own show first, then the ones they make. */
    suspend fun showsOf(
        person: PodcastPerson,
        episodes: Int,
    ): List<PodcastListing> = listOfNotNull(ownShow(person, episodes)) + showsBy(person, episodes)

    private suspend fun authorsOf(
        show: PodcastMetadataEvent?,
        verify: Boolean,
    ): List<PodcastAuthorClaim> {
        val claimed = show?.claimedAuthors().orEmpty().distinctBy { it.pubKey }
        if (claimed.isEmpty()) return emptyList()
        // Anyone can name anyone as an author: only the author's own list confirms it.
        val listed =
            if (verify) {
                val people = claimed.take(MAX_AUTHORS).map { it.pubKey }
                val relays = people.flatMapTo(LinkedHashSet()) { relaysOf(PodcastPerson(it)) }
                listedShows(people, relays)
            } else {
                emptyMap()
            }
        return claimed.map { PodcastAuthorClaim(it.pubKey, it.role, show?.pubKey in listed[it.pubKey].orEmpty()) }
    }

    /** The show keys each of [people] lists as theirs, in the newest version of either list kind. */
    private suspend fun listedShows(
        people: List<HexKey>,
        relays: Set<NormalizedRelayUrl>,
    ): Map<HexKey, Set<HexKey>> =
        read(relays, listOf(Filter(kinds = LIST_KINDS, authors = people, limit = people.size * LIST_KINDS.size)))
            .filter { it.kind in LIST_KINDS }
            .groupBy { it.pubKey to it.kind }
            .values
            .mapNotNull { versions -> versions.maxByOrNull { it.createdAt } }
            .groupBy({ it.pubKey }, { it.taggedUserIds() })
            .mapValues { (_, lists) -> lists.flatten().toSet() }

    private suspend fun read(
        relays: Set<NormalizedRelayUrl>,
        filters: List<Filter>,
    ): List<Event> {
        if (relays.isEmpty()) return emptyList()
        val fetched = access.fetch(relays.associateWith { filters }, timeoutMs).map { it.second }
        // A relay may send what was not asked for.
        return access.withoutStoredDeletions(fetched.filter { event -> filters.any { it.match(event) } }.distinctBy { it.id })
    }

    companion object {
        /** The author list's kind in the NIP's text; its example says [AuthoredPodcastsEvent.KIND]. */
        const val AUTHORED_KIND_IN_TEXT = 10164
        private val LIST_KINDS = listOf(AuthoredPodcastsEvent.KIND, AUTHORED_KIND_IN_TEXT)
        private const val MAX_SHOWS = 25
        private const val MAX_AUTHORS = 10
    }
}

/** Which episode "play this person's podcast" means. */
sealed interface PodcastEpisodeChoice {
    class Episode(
        val episode: PodcastEpisodeEvent,
        val listing: PodcastListing,
    ) : PodcastEpisodeChoice

    /** They make several shows and nothing said which. */
    class SeveralShows(
        val listings: List<PodcastListing>,
    ) : PodcastEpisodeChoice

    class SeveralEpisodes(
        val episodes: List<PodcastEpisodeEvent>,
    ) : PodcastEpisodeChoice

    data object None : PodcastEpisodeChoice

    companion object {
        /** The newest episode of the only show, or the one whose id starts with [idPrefix] in any of [listings]. */
        fun of(
            listings: List<PodcastListing>,
            idPrefix: String? = null,
        ): PodcastEpisodeChoice {
            val withEpisodes = listings.filter { it.episodes.isNotEmpty() }
            if (idPrefix != null) {
                val matches = withEpisodes.flatMap { listing -> EventIdPrefix.matches(listing.episodes, idPrefix).map { it to listing } }.distinctBy { it.first.id }
                return when (matches.size) {
                    0 -> None
                    1 -> Episode(matches[0].first, matches[0].second)
                    else -> SeveralEpisodes(matches.map { it.first })
                }
            }
            return when (withEpisodes.size) {
                0 -> None
                1 -> Episode(withEpisodes[0].episodes.first(), withEpisodes[0])
                else -> SeveralShows(withEpisodes)
            }
        }

        /** The first audio of [episode] a player may be handed: its url comes from a stranger, so http(s) only. */
        fun audioUrl(episode: PodcastEpisodeEvent): String? =
            episode.audios().map { it.url.trim() }.firstOrNull { url ->
                (url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)) && url.none { it.isWhitespace() || it.isISOControl() }
            }
    }
}
