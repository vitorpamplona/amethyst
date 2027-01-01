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
package com.vitorpamplona.amethyst.commons.relayClient.user.watchers

import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.ICacheProvider
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.BaseEoseManager
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.FilterShape
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.RelayCursors
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderQueryState
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.RelayOfflineTracker
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.groupByRelay
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.utils.TimeUtils

class UserWatcherSubAssembler(
    client: INostrClient,
    val cache: ICacheProvider,
    val failureTracker: RelayOfflineTracker,
    /** Whether a relay may be dialed now: false while it waits for Tor (see [filterUserMetadataForKey]). */
    val canDial: (NormalizedRelayUrl) -> Boolean = { true },
    allKeys: () -> Set<UserFinderQueryState>,
) : BaseEoseManager<UserFinderQueryState>(client, allKeys) {
    /**
     * How far each relay has been asked for a user's metadata (and reports from trusted accounts)
     * is kept on that [User] ([User.relayCursors]), which holds what they load: a user the GC took
     * is built again with no cursor and is downloaded in full, and this manager keeps no user alive.
     */
    private fun since(
        user: User,
        relay: NormalizedRelayUrl,
    ): Long? = user.relayCursorsOrNull()?.since(relay, cursorSource)

    /**
     * One shape list per filter of the request a relay is answering, made once per request: the pool
     * reports the same filter list for every answer to it, so every EOSE and live event after the
     * first hands each user's cursor the same list and [RelayCursors.newEose] only moves its time.
     */
    private class Shapes(
        val filters: List<Filter>,
        val perFilter: List<List<FilterShape>?>,
    )

    private val shapesLock = KmpLock()
    private val shapesByRelay = mutableMapOf<NormalizedRelayUrl, Shapes>()

    private fun shapesFor(
        relay: NormalizedRelayUrl,
        filters: List<Filter>,
    ): Shapes =
        shapesLock.withLock {
            val known = shapesByRelay[relay]
            if (known != null && known.filters === filters) return@withLock known
            Shapes(filters, filters.map { if (it.until != null) null else listOf(FilterShape.of(it)) }).also { shapesByRelay[relay] = it }
        }

    /** Stamps [user]'s cursor on [relay] for [filter], unless it asked from later than that cursor; true when it stamped. */
    private fun stamp(
        user: User,
        relay: NormalizedRelayUrl,
        filter: Filter,
        shapes: List<FilterShape>,
        time: Long,
    ): Boolean {
        val asked = filter.since
        // A user asked from later than its own cursor has a gap this answer did not fill.
        val own = since(user, relay)
        if (asked == null || (own != null && own >= asked)) {
            user.relayCursors.newEose(relay, shapes, time, cursorSource)
            return own == null
        }
        return false
    }

    /** [relay] sent everything [filters] asked for up to [time]: every author they name is caught up there. */
    fun newEose(
        relay: NormalizedRelayUrl,
        time: Long,
        filters: List<Filter>? = null,
    ) {
        if (!filters.isNullOrEmpty()) {
            val shapes = shapesFor(relay, filters)
            filters.forEachIndexed { i, filter ->
                val shape = shapes.perFilter[i] ?: return@forEachIndexed
                filter.authors?.forEach {
                    cache.getUserIfExists(it)?.let { user -> stamp(user, relay, filter, shape, time) }
                }
            }
        }
        // Re-evaluate filters: filterUserMetadataForKey may widen to indexer
        // relays once a user's outbox is exhausted without yielding metadata.
        invalidateFilters()
    }

    /**
     * A live [event] after [relay]'s EOSE. Only its author's cursor moves: the others were stamped
     * at the EOSE, and an older cursor only makes the next REQ ask from a little earlier. The filters
     * are re-planned only when the event changes what [filterUserMetadataForKey] reads: the author's
     * metadata (first-timer or not, indexer widening) or relay list (where they are asked), or a cursor
     * that did not exist yet (the exhausted-outbox check). Re-planning on every live event rebuilt the
     * filters for every watched user twice a second while a relay streamed.
     */
    fun newLiveEvent(
        event: Event,
        relay: NormalizedRelayUrl,
        time: Long,
        filters: List<Filter>?,
    ) {
        var replan = event.kind == MetadataEvent.KIND || event.kind == AdvertisedRelayListEvent.KIND
        if (!filters.isNullOrEmpty()) {
            val user = cache.getUserIfExists(event.pubKey)
            if (user != null) {
                val shapes = shapesFor(relay, filters)
                filters.forEachIndexed { i, filter ->
                    val shape = shapes.perFilter[i] ?: return@forEachIndexed
                    if (filter.authors?.contains(event.pubKey) == true && stamp(user, relay, filter, shape, time)) replan = true
                }
            }
        }
        if (replan) invalidateFilters()
    }

    val sub =
        requestNewSubscription(
            object : SubscriptionListener {
                override fun onEose(
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) {
                    newEose(relay, TimeUtils.now(), forFilters)
                }

                override suspend fun onEvent(
                    event: Event,
                    isLive: Boolean,
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) {
                    if (isLive) {
                        newLiveEvent(event, relay, TimeUtils.now(), forFilters)
                    }
                }
            },
        )

    override fun updateSubscriptions(keys: Set<UserFinderQueryState>) {
        val users = keys.mapTo(mutableSetOf()) { it.user }
        if (users.isEmpty()) {
            sub.updateFilters(null)
            return
        }

        // assembles all index relays from all accounts
        // Attributed only when one account is looking: the index relays below are pooled across every
        // account and the users are whoever is on screen, so with several askers none of them owns it.
        val soleAccountPubKey =
            keys
                .mapTo(mutableSetOf()) { it.account.userFinderPubkeyHex }
                .singleOrNull()

        val indexRelays = mutableSetOf<NormalizedRelayUrl>()
        val ownRelays = mutableSetOf<NormalizedRelayUrl>()
        keys.mapTo(mutableSetOf()) { it.account }.forEach {
            indexRelays.addAll(it.indexRelays())
            ownRelays.addAll(it.outboxHomeRelays())
        }

        val newFilters =
            filterUserMetadataForKey(
                users,
                cache.relayHints,
                indexRelays,
                failureTracker.cannotConnectRelays,
                ::since,
                soleAccountPubKey,
                localRelays = localRelays(),
                ownRelays = ownRelays,
                canDial = canDial,
            ).ifEmpty { null }

        sub.updateFilters(newFilters?.groupByRelay())
    }
}
