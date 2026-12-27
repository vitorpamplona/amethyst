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
package com.vitorpamplona.amethyst.commons.defaults

import com.vitorpamplona.amethyst.commons.account.startup.LocalOnlyNetwork
import com.vitorpamplona.amethyst.commons.util.ShareSite
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * A local-only run must never plan a filter for one of the app's public default relays: before the
 * account's own lists load, its inbox and outbox are these defaults (`Nip65RelayListState`), and the
 * DM loader planned `giftwrap.live` on relay.primal.net, relay.ditto.pub, … (interop lab, A2's
 * app.log). The socket gate refused them; the plan should not name them at all.
 */
class DefaultRelaysLocalOnlyTest {
    private val lab = RelayUrlNormalizer.normalize("ws://relay.interop-lab.test:7777")

    @AfterTest
    fun liftGate() = LocalOnlyNetwork.lift()

    private fun defaults(): Map<String, Collection<NormalizedRelayUrl>> =
        mapOf(
            "bootstrapInbox" to Constants.bootstrapInbox,
            "eventFinderRelays" to Constants.eventFinderRelays,
            "DefaultNIP65RelaySet" to DefaultNIP65RelaySet,
            "DefaultNIP65List" to DefaultNIP65List.map { it.relayUrl },
            "DefaultGlobalRelays" to DefaultGlobalRelays,
            "DefaultDMRelayList" to DefaultDMRelayList,
            "DefaultSearchRelayList" to DefaultSearchRelayList,
            "DefaultIndexerRelayList" to DefaultIndexerRelayList,
            "DefaultTrustObserverRelays" to DefaultTrustObserverRelays,
            "DefaultDmIndexerRelays" to DefaultDmIndexerRelays.RELAYS.map { RelayUrlNormalizer.normalize(it) },
            "ShareSite.RELAYS" to ShareSite.RELAYS,
            "brainstormIfReachable" to Constants.brainstormIfReachable,
        )

    @Test
    fun aLocalOnlyRunHasNoPublicDefaultRelays() {
        LocalOnlyNetwork.restrictTo(listOf(lab))
        defaults().forEach { (name, relays) ->
            assertTrue(relays.all { LocalOnlyNetwork.allowsRelay(it) }, "$name still names ${relays.map { it.url }}")
        }
    }

    @Test
    fun theDefaultsAreUntouchedWithoutTheGate() {
        assertEquals(setOf(Constants.primal, Constants.ditto, Constants.bitcoiner, Constants.oxtr, Constants.yabu), Constants.bootstrapInbox)
        assertTrue(defaults().values.all { it.isNotEmpty() })
    }

    @Test
    fun aLocalOnlyDefaultIsFilteredOncePerGate() {
        LocalOnlyNetwork.restrictTo(listOf(lab, Constants.primal))
        val first = Constants.bootstrapInbox
        // Read on every subscription plan: the same filtered set, not a new one each time.
        assertSame(first, Constants.bootstrapInbox)
        assertEquals(setOf(Constants.primal), first)

        // A new gate filters again.
        LocalOnlyNetwork.restrictTo(listOf(lab, Constants.ditto))
        assertEquals(setOf(Constants.ditto), Constants.bootstrapInbox)
    }

    /**
     * A fresh account on a local-only run with no local relays (only reachable ones, as the lab's
     * phone scripts start it) dialed nothing: every bootstrap default was filtered out, so it never
     * found its own lists (`pool=0 dials=0`). The bootstrap sets fall back to what the run may reach.
     */
    @Test
    fun aLocalOnlyRunBootstrapsFromTheRelaysItMayReach() {
        val loopback = RelayUrlNormalizer.normalize("ws://127.0.0.1:7777")
        LocalOnlyNetwork.restrictTo(listOf(lab, loopback))
        val reachable = setOf(lab, loopback)
        assertEquals(reachable, Constants.bootstrapInbox)
        assertEquals(reachable, Constants.eventFinderRelays)
        assertEquals(reachable, DefaultIndexerRelayList)

        // Only the bootstrap sets: a service that is not there stays absent instead of becoming the lab relay.
        assertTrue(Constants.brainstormIfReachable.isEmpty())
        assertTrue(ShareSite.RELAYS.isEmpty())
        assertTrue(DefaultSearchRelayList.isEmpty())

        // A default the run can reach still wins over the fallback.
        LocalOnlyNetwork.restrictTo(listOf(lab, Constants.primal))
        assertEquals(setOf(Constants.primal), Constants.bootstrapInbox)
    }
}
