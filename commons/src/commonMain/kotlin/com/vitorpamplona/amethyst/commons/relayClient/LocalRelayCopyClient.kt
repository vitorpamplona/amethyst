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
package com.vitorpamplona.amethyst.commons.relayClient

import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.ExplainedFilter
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Where the EOSE managers find the local relays (a relay on this device or network, like Citrine)
 * to add to every subscription they build (see
 * [com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.withLocalRelays]).
 */
interface LocalRelaySource {
    fun localRelays(): Set<NormalizedRelayUrl>
}

/**
 * Makes the active account's local relays a copy of everything the app writes and sees:
 *
 *  - [publish]: every event the app sends also goes to the local relays.
 *  - [forwardReceived]: [CacheClientConnector] hands over every event new to the cache, which is
 *    copied to the local relays too, so they hold everything the app has seen.
 *
 * Reads are not here: the EOSE managers add the local relays to the filters they build, as one
 * more relay with its own cursors and EOSEs ([LocalRelaySource]). A REQ sent straight to the
 * client goes only where its caller sends it.
 *
 * Ephemeral events (kinds 20000-29999) are never copied: relays do not store them.
 *
 * Install it outside [BlockedRelayFilteringClient], so a blocked local relay stays blocked.
 *
 * [provider] is read on every call, so the currently active account's list always applies.
 *
 * With a [scope], the user info a local relay missed while it was not connected
 * ([LocalRelayUserInfoKinds]) is sent to it as soon as it connects. Without one it is only held.
 */
class LocalRelayCopyClient(
    private val delegate: INostrClient,
    private val provider: () -> Set<NormalizedRelayUrl>,
    scope: CoroutineScope? = null,
) : INostrClient by delegate,
    LocalRelaySource {
    override fun localRelays(): Set<NormalizedRelayUrl> = provider()

    private val pendingUserInfo = PendingUserInfo()

    /** How many user-info events wait for a local relay to connect. */
    val pendingUserInfoCount: Int get() = pendingUserInfo.size

    init {
        scope?.launch {
            delegate.connectedRelaysFlow().collect { connected ->
                if (!pendingUserInfo.isEmpty()) sendPendingUserInfo(connected)
            }
        }
    }

    override fun publish(
        event: Event,
        relayList: Set<NormalizedRelayUrl>,
    ) {
        delegate.publish(event, withLocalRelays(event, relayList, localRelays()))
    }

    // Overridden, not delegated: `by delegate` would skip the local relays.
    override fun publishRaw(
        event: Event,
        eventJson: String,
        relayList: Set<NormalizedRelayUrl>,
    ) {
        delegate.publishRaw(event, eventJson, withLocalRelays(event, relayList, localRelays()))
    }

    /**
     * Copies [event], just received from [from] and new to the cache, to the connected local
     * relays. Skips events that came from a local relay and ephemeral ones.
     *
     * A local relay that is not connected is skipped too: the outbox would keep every received
     * event waiting for it, and the local relay sync catches the account's own data up later.
     * User info ([LocalRelayUserInfoKinds]) is the exception: bounded, and what the app needs
     * first, it waits for that relay to connect.
     */
    fun forwardReceived(
        event: Event,
        from: NormalizedRelayUrl,
    ) {
        if (isEphemeral(event.kind)) return
        val local = localRelays()
        if (local.isEmpty() || from in local) return
        val connected = delegate.connectedRelaysFlow().value
        // Runs for every new event: no allocation when every local relay is connected, the usual case.
        if (connected.containsAll(local)) {
            // The delegate, not this client: publish() here would add the disconnected ones back.
            delegate.publish(event, local)
            return
        }
        val targets = local.filterTo(HashSet()) { it in connected }
        if (targets.isNotEmpty()) delegate.publish(event, targets)
        if (event.kind in LocalRelayUserInfoKinds) holdUserInfo(event, local - targets)
    }

    /**
     * Copies [events], user info the app already holds ([LocalRelayUserInfoKinds]), to [relays]:
     * now to those connected, as soon as they connect to the others. For a local relay just added,
     * which starts without the users the app already knows.
     */
    fun copyUserInfo(
        events: Iterable<Event>,
        relays: Set<NormalizedRelayUrl>,
    ) {
        val local = relays.filterTo(HashSet()) { it in localRelays() }
        if (local.isEmpty()) return
        val connected = delegate.connectedRelaysFlow().value
        val now = local.filterTo(HashSet()) { it in connected }
        val later = local - now
        events.forEach { event ->
            if (event.kind !in LocalRelayUserInfoKinds) return@forEach
            if (now.isNotEmpty()) delegate.publish(event, now)
            if (later.isNotEmpty()) pendingUserInfo.hold(event, later)
        }
        if (later.isNotEmpty()) sendPendingUserInfo(delegate.connectedRelaysFlow().value)
    }

    private fun holdUserInfo(
        event: Event,
        relays: Set<NormalizedRelayUrl>,
    ) {
        pendingUserInfo.hold(event, relays)
        // A relay that connected between the check and the hold emits nothing more: send now.
        val connected = delegate.connectedRelaysFlow().value
        if (relays.any { it in connected }) sendPendingUserInfo(connected)
    }

    private fun sendPendingUserInfo(connected: Set<NormalizedRelayUrl>) {
        val local = localRelays()
        pendingUserInfo.retainOnly(local)
        local.forEach { relay ->
            if (relay !in connected) return@forEach
            pendingUserInfo.takeFor(relay).forEach { delegate.publish(it, setOf(relay)) }
        }
    }

    companion object {
        /**
         * Purposes the local relay must not answer: the wallet and signer talk to one relay and
         * use ephemeral kinds, a NIP-29 group's state is whatever its host relay says, and a
         * relay's own feed shows only what that relay holds.
         */
        val EXCLUDED_PURPOSES =
            setOf(
                SubPurpose.NWC,
                SubPurpose.SIGNER,
                SubPurpose.RELAY_GROUPS,
                SubPurpose.RELAY_INFO,
            )

        /** Upper bound for the summed `limit` of merged filters. */
        const val MAX_MERGED_LIMIT = 5000

        fun isEphemeral(kind: Int) = kind in 20000..29999

        fun withLocalRelays(
            event: Event,
            relayList: Set<NormalizedRelayUrl>,
            local: Set<NormalizedRelayUrl>,
        ): Set<NormalizedRelayUrl> {
            if (local.isEmpty() || isEphemeral(event.kind) || relayList.containsAll(local)) return relayList
            return relayList + local
        }

        /**
         * Whether the local relay is asked [filter]. NIP-50 searches are: the local relay holds
         * everything the app has seen, which makes it a good place to search when it supports it.
         */
        fun canAskLocalRelay(filter: Filter): Boolean = !(filter is ExplainedFilter && filter.purpose in EXCLUDED_PURPOSES)

        /**
         * Merges the filters every other relay received into the smallest set that asks the local
         * relay for all of them.
         *
         * The per-relay filters are mostly the same request split by relay: the authors that
         * publish there, each with that relay's own `since` cursor. Filters that differ only in
         * `authors`, `ids` and `since` become one, with the union of authors and ids, the oldest
         * `since` (none if any had none) and the summed `limit`, capped at [MAX_MERGED_LIMIT].
         * That can ask for a little more than the parts did, never less, which is what a cache
         * read wants: the feeds filter what arrives.
         *
         * The first filter of each group is the template, so an [ExplainedFilter] keeps its
         * purpose.
         *
         * [alreadyAsked] are the filters the local relay gets anyway (a builder that targets it on
         * its own). What they ask is left out: a shape they cover is dropped, and the authors or
         * ids of the same shape they name are taken out of the merged one.
         */
        fun mergeForLocalRelay(
            filters: List<Filter>,
            alreadyAsked: List<Filter> = emptyList(),
        ): List<Filter> {
            val groups = LinkedHashMap<MergeKey, MergeGroup>()
            for (filter in filters) {
                if (!canAskLocalRelay(filter)) continue
                val key = MergeKey.of(filter)
                val group = groups[key]
                if (group == null) {
                    groups[key] = MergeGroup(filter)
                } else {
                    group.add(filter)
                }
            }
            if (alreadyAsked.isEmpty()) return groups.values.map { it.build() }

            val asked = HashMap<MergeKey, Asked>()
            alreadyAsked.forEach { asked.getOrPut(MergeKey.of(it)) { Asked() }.add(it) }
            return groups.mapNotNull { (key, group) -> group.build(asked[key]) }
        }
    }

    /** What the local relay's own filters of one shape already ask for. */
    private class Asked {
        val ids = HashSet<String>()
        val authors = HashSet<String>()

        // A filter of this shape that names neither: it asks for everything the shape matches.
        var all = false

        fun add(filter: Filter) {
            val filterIds = filter.ids
            val filterAuthors = filter.authors
            when {
                // Both: too narrow for either list to cover anything on its own.
                filterIds != null && filterAuthors != null -> {}

                filterIds != null -> {
                    ids.addAll(filterIds)
                }

                filterAuthors != null -> {
                    authors.addAll(filterAuthors)
                }

                else -> {
                    all = true
                }
            }
        }
    }

    /** Everything about a filter except the parts [mergeForLocalRelay] unions. */
    private data class MergeKey(
        val hasIds: Boolean,
        val hasAuthors: Boolean,
        val kinds: Set<Int>?,
        val tags: Map<String, Set<String>>?,
        val tagsAll: Map<String, Set<String>>?,
        val until: Long?,
        val hasLimit: Boolean,
        // Searches for different terms are different requests: never merged into one.
        val search: String?,
        val purpose: SubPurpose?,
    ) {
        companion object {
            fun of(filter: Filter) =
                MergeKey(
                    hasIds = filter.ids != null,
                    hasAuthors = filter.authors != null,
                    kinds = filter.kinds?.toSet(),
                    tags = filter.tags?.mapValues { it.value.toSet() },
                    tagsAll = filter.tagsAll?.mapValues { it.value.toSet() },
                    until = filter.until,
                    hasLimit = filter.limit != null,
                    search = filter.search,
                    purpose = (filter as? ExplainedFilter)?.purpose,
                )
        }
    }

    private class MergeGroup(
        val template: Filter,
    ) {
        private var count = 1
        private val ids = template.ids?.let { LinkedHashSet(it) }
        private val authors = template.authors?.let { LinkedHashSet(it) }
        private var since: Long? = template.since
        private var limit: Int? = template.limit

        fun add(filter: Filter) {
            count++
            filter.ids?.let { ids?.addAll(it) }
            filter.authors?.let { authors?.addAll(it) }
            val s = since
            val other = filter.since
            since = if (s == null || other == null) null else minOf(s, other)
            val l = limit
            val otherLimit = filter.limit
            if (l != null && otherLimit != null) limit = minOf(MAX_MERGED_LIMIT, l + otherLimit)
        }

        fun build(): Filter =
            if (count == 1) {
                template
            } else {
                template.copy(
                    ids = ids?.toList(),
                    authors = authors?.toList(),
                    since = since,
                    limit = limit,
                )
            }

        /**
         * [build] without what [asked] covers: null when it covers all of it. A filter with both
         * `ids` and `authors` is kept whole, since one list alone does not cover it.
         */
        fun build(asked: Asked?): Filter? {
            if (asked == null) return build()
            if (asked.all) return null
            val ids = ids
            val authors = authors
            return when {
                ids != null && authors != null -> {
                    build()
                }

                ids != null -> {
                    val lacking = ids.filter { it !in asked.ids }
                    when {
                        lacking.isEmpty() -> null
                        lacking.size == ids.size -> build()
                        else -> template.copy(ids = lacking, since = since, limit = limit)
                    }
                }

                authors != null -> {
                    val lacking = authors.filter { it !in asked.authors }
                    when {
                        lacking.isEmpty() -> null
                        lacking.size == authors.size -> build()
                        else -> template.copy(authors = lacking, since = since, limit = limit)
                    }
                }

                // Neither, and none of the local relay's own filters of this shape: ask it.
                else -> {
                    build()
                }
            }
        }
    }
}
