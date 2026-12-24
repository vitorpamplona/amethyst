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
package com.vitorpamplona.amethyst.commons.appupdate

import com.vitorpamplona.amethyst.commons.account.startup.LocalOnlyNetwork
import com.vitorpamplona.amethyst.commons.defaults.DefaultIndexerRelayList
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.release.tags.AppIdTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.shared.PlatformTag
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip51Lists.releaseArtifactSet.ReleaseArtifactSetEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent

/** Somewhere the app learns about new versions. */
interface UpdateSource {
    /** The newest version above [currentVersion] for [target], or null when there is none. */
    suspend fun findUpdate(
        currentVersion: String,
        target: UpdateTarget,
    ): AvailableUpdate?
}

/**
 * The trusted source: NIP-82 releases and assets signed by [DesktopRelease.PUBLISHER], read from
 * the publisher's NIP-65 write relays plus [relays], through the app's own relay client (so they
 * take its Tor routing).
 *
 * The fixed [relays] get the publisher's kind:10002 and the release query in one REQ; [indexRelays]
 * are asked for the kind:10002 only when the fixed relays don't have it. Then only the outbox
 * relays not asked yet get the release query. Releases are asked for by app id and platform
 * (`#i`, `#f`), as Zapstore does; then only the chosen release's assets, by the ids it points to.
 * Throws [UpdateSourceUnreachableException] when no relay answered, so offline never reads as
 * "up to date".
 */
class Nip82UpdateSource(
    private val client: INostrClient,
    private val relays: List<String> = DesktopRelease.RELAYS,
    private val indexRelays: List<String> = DefaultIndexerRelayList.map { it.url },
    private val finder: Nip82UpdateFinder = Nip82UpdateFinder(),
    private val appId: String = DesktopRelease.APP_ID,
    private val publisher: String = DesktopRelease.PUBLISHER,
    private val idleTimeoutMs: Long = 15_000L,
) : UpdateSource {
    override suspend fun findUpdate(
        currentVersion: String,
        target: UpdateTarget,
    ): AvailableUpdate? {
        // A local-only run ([LocalOnlyNetwork]) asks no public relay, so it checks for no update.
        val known = relays.mapNotNull { RelayUrlNormalizer.normalizeOrNull(it) }.filter { LocalOnlyNetwork.allowsRelay(it) }.distinct()
        if (known.isEmpty()) return null

        val relayListFilter = Filter(kinds = listOf(AdvertisedRelayListEvent.KIND), authors = listOf(publisher), limit = 1)
        val releaseFilter =
            Filter(
                kinds = listOf(ReleaseArtifactSetEvent.KIND),
                authors = listOf(publisher),
                tags = mapOf(AppIdTag.TAG_NAME to listOf(appId), PlatformTag.TAG_NAME to listOf(target.platform)),
                limit = 20,
            )

        // One round trip to the fixed relays for both the relay list and the releases.
        val first = fetch(known.associateWith { listOf(relayListFilter, releaseFilter) })
        val rounds = mutableListOf(first)

        // The indexers only when the fixed relays don't carry the publisher's list.
        var relayList = newestRelayList(first.events)
        if (relayList == null) {
            val index = indexRelays.mapNotNull { RelayUrlNormalizer.normalizeOrNull(it) }.filter { it !in known && LocalOnlyNetwork.allowsRelay(it) }.distinct()
            if (index.isNotEmpty()) relayList = newestRelayList(fetch(index.associateWith { listOf(relayListFilter) }).events)
        }

        val outbox = relayList?.dialableWriteRelays().orEmpty()
        val unasked = outbox.filter { it !in known && LocalOnlyNetwork.allowsRelay(it) }.distinct()
        if (unasked.isNotEmpty()) rounds += fetch(unasked.associateWith { listOf(releaseFilter) })
        rounds.failIfNobodyServed()

        val releases = rounds.flatMap { round -> round.events.map { it.second }.filter { it.kind == ReleaseArtifactSetEvent.KIND } }
        val release = finder.newestRelease(currentVersion, target, releases) ?: return null

        // Only the chosen release's own assets, by the ids its signature fixes.
        val assetIds = release.assets().map { it.eventId }.distinct()
        if (assetIds.isEmpty()) return finder.update(release, target, emptyList())
        val targets = (outbox + known).distinct()
        val assets = fetch(targets.associateWith { listOf(Filter(ids = assetIds, authors = listOf(publisher))) })
        listOf(assets).failIfNobodyServed()
        return finder.update(release, target, assets.events.map { it.second })
    }

    /** The newest kind:10002 among [events]; the fetch hook already kept only the publisher's, verified. */
    private fun newestRelayList(events: List<Pair<NormalizedRelayUrl, Event>>): AdvertisedRelayListEvent? =
        events
            .map { it.second }
            .filterIsInstance<AdvertisedRelayListEvent>()
            .maxByOrNull { it.createdAt }

    /**
     * Keeps a kind:10002 only when the publisher signed it, so no relay can point the updater
     * elsewhere. Releases and assets are checked by [finder].
     */
    private suspend fun fetch(filters: Map<NormalizedRelayUrl, List<Filter>>): FetchAllResult =
        client.fetchAllWithHooks(filters = filters, idleTimeoutMs = idleTimeoutMs) { _, event ->
            event.kind != AdvertisedRelayListEvent.KIND || (event is AdvertisedRelayListEvent && event.pubKey == publisher && event.verify())
        }

    /** An empty answer is "nothing there" only when some relay served it. */
    private fun List<FetchAllResult>.failIfNobodyServed() {
        if (any { it.anyRelayServed }) return
        val why = flatMap { r -> r.doneReasons.map { (relay, reason) -> "${relay.url} $reason" } + r.stalled.map { "${it.url} silent" } }
        throw UpdateSourceUnreachableException("No relay answered: ${why.joinToString()}")
    }
}

/** A source that could not ask anyone, as opposed to one that was told there is nothing new. */
class UpdateSourceUnreachableException(
    message: String,
) : Exception(message)
