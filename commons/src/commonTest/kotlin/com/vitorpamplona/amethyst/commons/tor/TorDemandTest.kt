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
package com.vitorpamplona.amethyst.commons.tor

import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TorDemandTest {
    private val onion = NormalizedRelayUrl("wss://abc123.onion/")
    private val clearnet = NormalizedRelayUrl("wss://relay.damus.io/")
    private val otherOnion = NormalizedRelayUrl("wss://def456.onion/")

    /** Only onion relays go through Tor. */
    private val onionsOnly =
        TorRelayEvaluation(
            TorRelaySettings(
                torType = TorType.INTERNAL,
                onionRelaysViaTor = true,
                dmRelaysViaTor = false,
                newRelaysViaTor = false,
                trustedRelaysViaTor = false,
                moneyOperationsViaTor = false,
            ),
        )

    private val torOff = TorRelayEvaluation(TorRelaySettings(torType = TorType.OFF))

    private class FakePool : INostrClient by EmptyNostrClient() {
        val connected = MutableStateFlow(emptySet<NormalizedRelayUrl>())
        val available = MutableStateFlow(emptySet<NormalizedRelayUrl>())
        var active = true
        val backoffResets = mutableListOf<NormalizedRelayUrl>()
        val reconnects = mutableListOf<Pair<Boolean, Boolean>>()

        override fun connectedRelaysFlow() = connected

        override fun availableRelaysFlow() = available

        override fun isActive() = active

        override fun resetBackoff(url: NormalizedRelayUrl) {
            backoffResets += url
        }

        override fun reconnect(
            onlyIfChanged: Boolean,
            ignoreRetryDelays: Boolean,
        ) {
            reconnects += onlyIfChanged to ignoreRetryDelays
        }
    }

    @Test
    fun demandFollowsTorRoutedRelaysAndTheRouting() =
        runTest {
            val pool = FakePool()
            val routing = MutableStateFlow(onionsOnly)
            val demand = torRelayDemand(pool, routing)

            pool.available.value = setOf(clearnet)
            assertFalse(demand.first(), "a clearnet relay does not need Tor")

            pool.available.value = setOf(clearnet, onion)
            assertTrue(demand.first(), "the running pool wants an onion relay")

            pool.active = false
            pool.available.value = setOf(onion, clearnet)
            assertFalse(demand.first(), "a stopped pool dials nothing")

            pool.connected.value = setOf(onion)
            assertTrue(demand.first(), "a connected onion relay rides Tor")

            routing.value = torOff
            assertFalse(demand.first(), "with Tor off nothing is routed through it")
        }

    @Test
    fun keepAliveHoldsDemand() =
        runTest {
            val pool = FakePool()
            val keepAlive = MutableStateFlow(true)
            val demand = torRelayDemand(pool, MutableStateFlow(onionsOnly), keepAlive)
            assertTrue(demand.first())
            keepAlive.value = false
            assertFalse(demand.first())
        }

    @Test
    fun redialForgivesOnlyDownTorRelays() {
        val pool = FakePool()
        pool.available.value = setOf(onion, otherOnion, clearnet)
        pool.connected.value = setOf(otherOnion)

        pool.redialTorRelays(onionsOnly)

        assertEquals(listOf(onion), pool.backoffResets, "the clearnet relay keeps its wait; the connected one is left alone")
        assertEquals(listOf(true to false), pool.reconnects)
    }

    @Test
    fun redialDoesNothingWhenNoTorRelayIsDown() {
        val pool = FakePool()
        pool.available.value = setOf(onion, clearnet)
        pool.connected.value = setOf(onion)

        pool.redialTorRelays(onionsOnly)

        assertTrue(pool.backoffResets.isEmpty())
        assertTrue(pool.reconnects.isEmpty())
    }
}
