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
package com.vitorpamplona.amethyst.commons.relayClient.eoseManagers

import com.vitorpamplona.amethyst.commons.relayClient.LocalRelayCopyClient
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.ExplainedFilter
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relays.MutableTime
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The EOSE managers add the local relays to the filters they build ([withLocalRelays]), so the
 * local relay is one more relay: its own cursors, EOSEs and windows.
 */
class LocalRelayFiltersTest {
    private val local = "ws://localhost:4869".normalizeRelayUrl()
    private val relayA = "wss://a.example.com".normalizeRelayUrl()
    private val relayB = "wss://b.example.com".normalizeRelayUrl()

    private val alice = "a".repeat(64)
    private val bob = "b".repeat(64)
    private val carol = "c".repeat(64)

    private fun feed(
        authors: List<String>,
        since: Long?,
        limit: Int? = 100,
    ) = ExplainedFilter(authors = authors, kinds = listOf(1), since = since, limit = limit, purpose = SubPurpose.HOME_FEED)

    private fun List<RelayBasedFilter>?.on(relay: NormalizedRelayUrl) = orEmpty().filter { it.relay == relay }.map { it.filter }

    @Test
    fun theLocalRelayIsAskedForWhatEveryOtherRelayIsWithTheirFiltersMerged() {
        val filters =
            listOf(
                RelayBasedFilter(relayA, feed(listOf(alice, bob), since = 200)),
                RelayBasedFilter(relayB, feed(listOf(bob, carol), since = 100)),
            )

        val result = withLocalRelays(filters, setOf(local))

        assertEquals(filters, result?.filter { it.relay != local })
        val merged = result.on(local).single()
        assertEquals(listOf(alice, bob, carol), merged.authors)
        assertEquals(listOf(1), merged.kinds)
        // The oldest floor: the cursor planner windows it from the local relay's own cursors.
        assertEquals(100L, merged.since)
        assertEquals(200, merged.limit)
        // Keeps the purpose, so the subscription breakdown still explains the local relay.
        assertEquals(SubPurpose.HOME_FEED, (merged as ExplainedFilter).purpose)
    }

    @Test
    fun theLocalRelaysOwnCursorSetsItsSince() {
        val filters = listOf(RelayBasedFilter(relayA, feed(listOf(alice), since = null)))
        val since: SincePerRelayMap = mutableMapOf(local to MutableTime(500))

        assertEquals(500L, withLocalRelays(filters, setOf(local), since).on(local).single().since)
    }

    @Test
    fun filtersOfDifferentShapesStaySeparate() {
        val filters =
            listOf(
                RelayBasedFilter(relayA, feed(listOf(alice), since = null)),
                RelayBasedFilter(relayA, Filter(ids = listOf(bob))),
                RelayBasedFilter(relayB, Filter(tags = mapOf("p" to listOf(carol)), kinds = listOf(7))),
            )

        assertEquals(3, withLocalRelays(filters, setOf(local)).on(local).size)
    }

    @Test
    fun aBuilderThatAlreadyTargetsTheLocalRelayKeepsItsPlanAndGetsWhatItLacks() {
        // The account's own relay sets include the local relays: my posts are asked there, the
        // follows' are asked of their outboxes. The local relay still owes the follows.
        val own = RelayBasedFilter(local, feed(listOf(bob), since = 300))
        val filters =
            listOf(
                RelayBasedFilter(relayA, feed(listOf(alice, bob), since = 200)),
                own,
            )

        val onLocal = withLocalRelays(filters, setOf(local)).on(local)

        assertEquals(2, onLocal.size)
        assertSame(own.filter, onLocal[0], "the builder's own plan, cursor included")
        assertEquals(listOf(alice), onLocal[1].authors, "only who the builder did not ask there")
    }

    @Test
    fun whatTheBuilderAlreadyAsksTheLocalRelayIsNotAskedTwice() {
        val reactions = Filter(tags = mapOf("p" to listOf(carol)), kinds = listOf(7))
        val filters =
            listOf(
                RelayBasedFilter(relayA, feed(listOf(alice), since = 200)),
                RelayBasedFilter(relayB, reactions),
                RelayBasedFilter(local, feed(listOf(alice), since = 300)),
                RelayBasedFilter(local, reactions),
            )

        assertSame(filters, withLocalRelays(filters, setOf(local)))
    }

    @Test
    fun noLocalRelaysLeavesTheFiltersAlone() {
        val filters = listOf(RelayBasedFilter(relayA, feed(listOf(alice), since = 200)))

        assertSame(filters, withLocalRelays(filters, emptySet()))
    }

    @Test
    fun searchesReachTheLocalRelayEachTermOnItsOwn() {
        val filters =
            listOf(
                RelayBasedFilter(relayA, Filter(kinds = listOf(1), search = "nostr", limit = 50)),
                RelayBasedFilter(relayB, Filter(kinds = listOf(1), search = "nostr", limit = 50)),
                RelayBasedFilter(relayB, Filter(kinds = listOf(1), search = "bitcoin", limit = 50)),
            )

        val searches = withLocalRelays(filters, setOf(local)).on(local)

        assertEquals(listOf("nostr", "bitcoin"), searches.map { it.search })
    }

    @Test
    fun singleRelayPurposesNeverReachTheLocalRelay() {
        val filters =
            listOf(
                ExplainedFilter(kinds = listOf(23194), purpose = SubPurpose.NWC),
                ExplainedFilter(kinds = listOf(24133), purpose = SubPurpose.SIGNER),
                ExplainedFilter(kinds = listOf(9), purpose = SubPurpose.RELAY_GROUPS),
                ExplainedFilter(kinds = listOf(1), purpose = SubPurpose.RELAY_INFO),
            ).map { RelayBasedFilter(relayA, it) }

        val result = withLocalRelays(filters, setOf(local))

        assertSame(filters, result)
        assertTrue(result.on(local).isEmpty())
    }

    @Test
    fun theMergedLimitIsCapped() {
        val filters =
            listOf(
                RelayBasedFilter(relayA, feed(listOf(alice), since = null, limit = 4000)),
                RelayBasedFilter(relayB, feed(listOf(bob), since = null, limit = 4000)),
            )

        assertEquals(LocalRelayCopyClient.MAX_MERGED_LIMIT, withLocalRelays(filters, setOf(local)).on(local).single().limit)
    }

    private class Feed : RelayCursorHolder {
        override val relayCursors = RelayCursors()
    }

    private class Screen(
        val id: String,
        val feeds: List<RelayCursorHolder> = listOf(Feed()),
    )

    private val client = LocalRelayCopyClient(EmptyNostrClient(), provider = { setOf(local) })

    private inner class SingleSub : SingleSubEoseManager<Screen>(client, { emptySet() }) {
        override fun updateFilter(
            keys: List<Screen>,
            since: SincePerRelayMap?,
        ) = keys.map { RelayBasedFilter(relayA, Filter(kinds = listOf(1111), tags = mapOf("A" to listOf(it.id)), since = since?.get(relayA)?.time)) }

        override fun distinct(key: Screen) = key.id

        override fun cursorHoldersOf(key: Screen) = key.feeds
    }

    private inner class PerScreen : PerUniqueIdEoseManager<Screen, String>(client, { emptySet() }) {
        override fun updateFilter(
            key: Screen,
            since: SincePerRelayMap?,
        ) = listOf(RelayBasedFilter(relayA, Filter(kinds = listOf(1), tags = mapOf("A" to listOf(key.id)), since = since?.get(relayA)?.time)))

        override fun id(key: Screen) = key.id

        override fun cursorHoldersOf(key: Screen) = key.feeds
    }

    @Test
    fun aSingleSubManagerKeepsTheLocalRelaysCursorApartFromTheOtherRelays() {
        val screen = Screen("a")
        val manager = SingleSub()

        manager.updateSubscriptions(setOf(screen))
        assertNull(
            manager.sub
                .filters()
                ?.get(local)
                ?.single()
                ?.since,
            "first asked from scratch",
        )
        assertNull(
            manager.sub
                .filters()
                ?.get(relayA)
                ?.single()
                ?.since,
        )

        // Only the local relay answers (offline, say): only its window moves.
        manager.sub.listener.onEose(local, manager.sub.filters()?.get(local))
        manager.updateSubscriptions(setOf(screen))

        val localSince =
            manager.sub
                .filters()
                ?.get(local)
                ?.single()
                ?.since
        assertNotNull(localSince)
        assertEquals(
            screen.feeds
                .single()
                .relayCursors
                .since(local),
            localSince,
        )
        assertNull(
            manager.sub
                .filters()
                ?.get(relayA)
                ?.single()
                ?.since,
            "the remote relay still owes everything",
        )
    }

    @Test
    fun aPerKeyManagerKeepsTheLocalRelaysCursorApartFromTheOtherRelays() {
        val screen = Screen("a")
        val manager = PerScreen()

        manager.updateSubscriptions(setOf(screen))
        val sub = manager.findOrCreateSubFor(screen)
        assertNull(
            sub
                .filters()
                ?.get(local)
                ?.single()
                ?.since,
        )

        sub.listener.onEose(local, sub.filters()?.get(local))
        manager.updateSubscriptions(setOf(screen))

        assertEquals(
            screen.feeds
                .single()
                .relayCursors
                .since(local),
            sub
                .filters()
                ?.get(local)
                ?.single()
                ?.since,
        )
        assertNotNull(
            sub
                .filters()
                ?.get(local)
                ?.single()
                ?.since,
        )
        assertNull(
            sub
                .filters()
                ?.get(relayA)
                ?.single()
                ?.since,
        )
    }
}
