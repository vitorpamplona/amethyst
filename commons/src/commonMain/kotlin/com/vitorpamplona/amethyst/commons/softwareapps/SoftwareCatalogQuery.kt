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
package com.vitorpamplona.amethyst.commons.softwareapps

import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.fetch
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.withoutStoredDeletions
import com.vitorpamplona.amethyst.commons.relayClient.softwareapps.ZAPSTORE_APP_RELAY
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.SoftwareApplicationEvent
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.SoftwareAssetEvent
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.catalogRelays.AppCatalogRelayListEvent
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.release.assets
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip51Lists.releaseArtifactSet.ReleaseArtifactSetEvent

/** One release of an app with its download files. */
class SoftwareRelease(
    val event: ReleaseArtifactSetEvent,
    val assets: List<SoftwareAssetEvent>,
    /** Files the release names that no relay had. */
    val missingAssets: List<HexKey>,
)

/** Which app a bare id or an address means. */
sealed interface SoftwareAppMatch {
    class Found(
        val app: SoftwareApplicationEvent,
        /** Where it came from, to look for its releases too. */
        val relays: Set<NormalizedRelayUrl>,
    ) : SoftwareAppMatch

    /** Anyone can publish any app id: several did, and only a person can say whose is meant. */
    class Ambiguous(
        val apps: List<SoftwareApplicationEvent>,
    ) : SoftwareAppMatch

    data object NotFound : SoftwareAppMatch
}

/**
 * NIP-82 catalogs read once from relays: an author's apps, a relay's apps, and an app's releases with
 * their files. An author's software is looked up on their NIP-65 write relays, the read relays of
 * their app catalog list (kind 10067), Zapstore's relay and [extraRelays].
 */
class SoftwareCatalogQuery(
    private val access: OneShotRelayAccess,
    private val timeoutMs: Long,
    private val extraRelays: Set<NormalizedRelayUrl> = emptySet(),
) {
    private val found = HashMap<HexKey, Set<NormalizedRelayUrl>>()

    suspend fun relaysOf(author: HexKey): Set<NormalizedRelayUrl> = relaysOf(listOf(author))

    /** The relays of all of [authors], with two requests for however many they are; none for those looked up before. */
    private suspend fun relaysOf(authors: List<HexKey>): Set<NormalizedRelayUrl> {
        val unknown = authors.distinct().filterNot { it in found }
        if (unknown.isNotEmpty()) {
            val outboxes = EventLocator.authorOutboxes(access, unknown, timeoutMs).mapValues { it.value.relays }
            val asked = outboxes.values.flatMapTo(LinkedHashSet()) { it } + access.bootstrapRelays()
            val catalogs =
                access
                    .fetch(asked, Filter(kinds = listOf(AppCatalogRelayListEvent.KIND), authors = unknown, limit = unknown.size), timeoutMs)
                    .map { it.second }
                    .filterIsInstance<AppCatalogRelayListEvent>()
                    .groupBy { it.pubKey }
            unknown.forEach { author ->
                val catalog = catalogs[author]?.maxByOrNull { it.createdAt }
                found[author] = outboxes.getValue(author) + catalog?.publicReadRelays().orEmpty().take(MAX_CATALOG_RELAYS)
            }
        }
        return authors.flatMapTo(LinkedHashSet()) { found.getValue(it) } + ZAPSTORE_APP_RELAY + extraRelays
    }

    /** Apps on [relays], [author]'s alone when given, newest first. */
    suspend fun apps(
        relays: Set<NormalizedRelayUrl>,
        author: HexKey?,
        limit: Int,
    ): List<SoftwareApplicationEvent> = current<SoftwareApplicationEvent>(relays, Filter(kinds = listOf(SoftwareApplicationEvent.KIND), authors = author?.let { listOf(it) }, limit = limit)).take(limit)

    /** The app of an `naddr1` code (with or without `nostr:`), or the only one published under a bare app id. */
    suspend fun resolveApp(target: String): SoftwareAppMatch {
        val address = NAddress.parse(target.trim())
        if (address != null) {
            if (address.kind != SoftwareApplicationEvent.KIND) return SoftwareAppMatch.NotFound
            val relays = address.relay.toSet() + relaysOf(address.author)
            val app = current<SoftwareApplicationEvent>(relays, Filter(kinds = listOf(address.kind), authors = listOf(address.author), tags = mapOf("d" to listOf(address.dTag)), limit = 1)).firstOrNull()
            return if (app == null) SoftwareAppMatch.NotFound else SoftwareAppMatch.Found(app, relays)
        }
        val relays = setOf(ZAPSTORE_APP_RELAY) + extraRelays
        val apps = current<SoftwareApplicationEvent>(relays, Filter(kinds = listOf(SoftwareApplicationEvent.KIND), tags = mapOf("d" to listOf(target.trim())), limit = MAX_SAME_ID))
        return when (apps.size) {
            0 -> SoftwareAppMatch.NotFound
            1 -> SoftwareAppMatch.Found(apps.first(), relays)
            else -> SoftwareAppMatch.Ambiguous(apps)
        }
    }

    /** [app]'s releases by its trusted signers, highest version first, each with its files. */
    suspend fun releases(
        app: SoftwareApplicationEvent,
        relays: Set<NormalizedRelayUrl>,
        limit: Int,
    ): List<SoftwareRelease> {
        // A co-publisher's releases are on that person's relays, not the app publisher's.
        val everywhere = relays + relaysOf(SoftwareReleases.trustedSigners(app).take(MAX_SIGNERS))
        val matcher = SoftwareReleases.ReleaseMatcher(app)
        val releases = SoftwareReleases.sorted(current<ReleaseArtifactSetEvent>(everywhere, SoftwareReleases.filter(app)).filter { matcher.matches(it) }).take(limit)

        val named = releases.flatMap { it.tags.assets() }
        val from = everywhere + named.mapNotNull { it.relay }.distinct().take(MAX_HINTS)
        val assets =
            named
                .map { it.eventId }
                .distinct()
                .chunked(IDS_PER_FILTER) { Filter(ids = it.toList(), kinds = listOf(SoftwareAssetEvent.KIND)) }
                .chunked(FILTERS_PER_REQUEST)
                .flatMap { filters -> access.fetch(from.associateWith { filters }, timeoutMs) }
                .map { it.second }
                .filterIsInstance<SoftwareAssetEvent>()
                .associateBy { it.id }
        return releases.map { release ->
            val ids =
                release.tags
                    .assets()
                    .map { it.eventId }
                    .distinct()
            SoftwareRelease(release, ids.mapNotNull { assets[it] }, ids.filter { it !in assets })
        }
    }

    /** The newest version of each address matching [filter] that its author has not deleted, newest first. */
    private suspend inline fun <reified T : Event> current(
        relays: Set<NormalizedRelayUrl>,
        filter: Filter,
    ): List<T> =
        access
            .withoutStoredDeletions(
                access
                    .fetch(relays, filter, timeoutMs)
                    .map { it.second }
                    .filterIsInstance<T>()
                    .filter { filter.match(it) },
            ).sortedByDescending { it.createdAt }
            .distinctBy { it.pubKey to it.tags.firstOrNull { tag -> tag.size > 1 && tag[0] == "d" }?.get(1) }

    companion object {
        private const val IDS_PER_FILTER = 100
        private const val FILTERS_PER_REQUEST = 10
        private const val MAX_SAME_ID = 20
        private const val MAX_SIGNERS = 10
        private const val MAX_HINTS = 10
        private const val MAX_CATALOG_RELAYS = 10
    }
}
