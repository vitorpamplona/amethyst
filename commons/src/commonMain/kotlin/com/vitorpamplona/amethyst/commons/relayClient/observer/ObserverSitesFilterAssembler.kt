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
package com.vitorpamplona.amethyst.commons.relayClient.observer

import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.relayClient.AccountScopedQuery
import com.vitorpamplona.amethyst.commons.relayClient.composeSubscriptionManagers.ComposeSubscriptionManager
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.KeyHeldCursors
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.PerUniqueIdEoseManager
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.RelayCursors
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.ExplainedFilter
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip5aStaticWebsites.NamedSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.observer.ObserverSite
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * One consumer of the reader's two Observer sites (their own, and the one [runner] publishes
 * for them): the Observer screen, or a card for the paper warming it up. Only the consumer that
 * made the key holds what it waits for, so the cursors live with the key.
 */
class ObserverSitesQueryState(
    override val account: Account,
    /** The runner the reader's schedule names, or null when it names none. */
    val runner: HexKey?,
) : AccountScopedQuery,
    KeyHeldCursors {
    override val relayCursors = RelayCursors()

    private val progress = MutableStateFlow(SiteLoad())

    /**
     * True once every relay asked has answered (EOSE, or a live event after it): what the
     * relays hold is in the cache. Relays that never answer keep it false: the screen caps its
     * wait on its own.
     */
    val loaded: StateFlow<Boolean> get() = _loaded.asStateFlow()

    private val _loaded = MutableStateFlow(false)

    /** The relays the subscription asks now. None to ask is as good as all answered. */
    fun asking(relays: Set<NormalizedRelayUrl>) = record { it.copy(asked = relays) }

    /** [relay] answered. */
    fun answered(relay: NormalizedRelayUrl) = record { it.copy(answered = it.answered + relay) }

    private fun record(change: (SiteLoad) -> SiteLoad) {
        progress.update(change)
        if (progress.value.done) _loaded.value = true
    }
}

/** Which relays a [ObserverSitesQueryState] asked, and which answered. */
internal data class SiteLoad(
    val asked: Set<NormalizedRelayUrl>? = null,
    val answered: Set<NormalizedRelayUrl> = emptySet(),
) {
    val done: Boolean get() = asked != null && answered.containsAll(asked)
}

/**
 * The reader's Observer site (kind 35128 `d=observer` by them) on their outbox relays, and the
 * site [runner] publishes for them ([ObserverSite.runnerSiteFilter]) there and on the runner's
 * own outbox relays: the same relays the one-shot reads before a publish or a scheduled print ask.
 */
fun filterObserverSites(
    reader: HexKey,
    readerOutbox: Set<NormalizedRelayUrl>,
    runner: HexKey?,
    runnerOutbox: Set<NormalizedRelayUrl>,
    since: SincePerRelayMap?,
): List<RelayBasedFilter> {
    val own =
        readerOutbox.map { relay ->
            RelayBasedFilter(relay, explained(ownSiteFilter(reader), since?.get(relay)?.time))
        }
    val byRunner =
        if (runner == null) {
            emptyList()
        } else {
            (readerOutbox + runnerOutbox).map { relay ->
                RelayBasedFilter(relay, explained(ObserverSite.runnerSiteFilter(runner, reader), since?.get(relay)?.time))
            }
        }
    return own + byRunner
}

private fun explained(
    filter: Filter,
    since: Long?,
) = ExplainedFilter(
    authors = filter.authors,
    kinds = filter.kinds,
    tags = filter.tags,
    since = since,
    purpose = SubPurpose.ADD_ONS,
    purposeDetail = "observer-sites",
)

/** [author]'s own Observer site. */
private fun ownSiteFilter(author: HexKey) = Filter(kinds = listOf(NamedSiteEvent.KIND), authors = listOf(author), tags = mapOf("d" to listOf(ObserverSite.D_TAG)))

/** One REQ per consumer, so each learns when its relays have answered. */
class ObserverSitesSubAssembler(
    client: INostrClient,
    allKeys: () -> Set<ObserverSitesQueryState>,
) : PerUniqueIdEoseManager<ObserverSitesQueryState, ObserverSitesQueryState>(client, allKeys) {
    override fun id(key: ObserverSitesQueryState) = key

    override fun updateFilter(
        key: ObserverSitesQueryState,
        since: SincePerRelayMap?,
    ): List<RelayBasedFilter> {
        val account = key.account
        val runnerOutbox =
            key.runner
                ?.let { account.cache.getUserIfExists(it) }
                ?.outboxRelays()
                .orEmpty()
                .toSet()
        val filters = filterObserverSites(account.signer.pubKey, account.outboxRelays.flow.value, key.runner, runnerOutbox, since)
        key.asking(filters.map { it.relay }.toSet())
        return filters
    }

    override fun newEose(
        key: ObserverSitesQueryState,
        relayUrl: NormalizedRelayUrl,
        time: Long,
        filters: List<Filter>?,
    ) {
        super.newEose(key, relayUrl, time, filters)
        key.answered(relayUrl)
    }
}

/** Live subscriptions for the reader's Observer sites while the Observer screen, or a card for its paper, shows. */
@Stable
class ObserverSitesFilterAssembler(
    client: INostrClient,
) : ComposeSubscriptionManager<ObserverSitesQueryState>() {
    val group = listOf(ObserverSitesSubAssembler(client, ::allKeys))

    override fun invalidateKeys() = invalidateFilters()

    override fun invalidateFilters() = group.forEach { it.invalidateFilters() }

    override fun destroy() = group.forEach { it.destroy() }
}
