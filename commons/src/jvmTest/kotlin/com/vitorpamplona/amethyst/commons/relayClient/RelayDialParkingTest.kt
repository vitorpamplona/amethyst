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

import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.net.SocketException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A relay that keeps failing is parked by url, so a relay client the pool builds anew for it (its
 * last subscription ended and a new one wants it again) does not start over at quartz's 1 s
 * backoff and dial it at once.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RelayDialParkingTest {
    private val dead = NormalizedRelayUrl("wss://dead.example.com/")
    private val alive = NormalizedRelayUrl("wss://alive.example.com/")

    /** Counts the dials per relay; [failing] fail at once with [failure], the others open. */
    private class CountingBuilder(
        val failing: Set<NormalizedRelayUrl>,
        var failure: Throwable = IOException("Connection reset"),
    ) : WebsocketBuilder {
        val dials = mutableMapOf<NormalizedRelayUrl, Int>()

        override fun build(
            url: NormalizedRelayUrl,
            out: WebSocketListener,
        ): WebSocket {
            dials[url] = (dials[url] ?: 0) + 1
            return object : WebSocket {
                override fun needsReconnect() = false

                override fun connect() {
                    if (url in failing) out.onFailure(failure, null, null) else out.onOpen(10, false)
                }

                override fun disconnect() {}

                override fun send(msg: String) = true
            }
        }
    }

    private fun TestScope.settle(ms: Long = 1_000) {
        advanceTimeBy(ms)
        runCurrent()
    }

    /** The feed's outbox subscription coming and going, as visible notes change: each time a new sub id wants [relays]. */
    private fun NostrClient.churn(
        times: Int,
        relays: List<NormalizedRelayUrl>,
        settle: () -> Unit,
    ) {
        repeat(times) { i ->
            subscribe("feed-$i", relays.associateWith { listOf(Filter(kinds = listOf(1))) })
            settle()
            unsubscribe("feed-$i")
            settle()
        }
    }

    @Test
    fun aRelayThatLeavesThePoolAndComesBackIsNotRedialedAtOnce() =
        runTest {
            var now = 1_000_000L
            val parking = RelayDialParking(nowMs = { now })
            val builder = CountingBuilder(failing = setOf(dead))
            val client = NostrClient(parking.wrap(builder), this)
            parking.attach(client)
            try {
                settle()
                client.churn(10, listOf(dead, alive)) {
                    now += 1_000
                    settle()
                }
                // Ten subscriptions in 20 s: without parking, each built a new client for the dead
                // relay and dialed it (10 dials). The first two failures are dialed, then it waits.
                assertEquals(2, builder.dials[dead], "a relay that keeps failing is parked across relay clients")
                // The pool drops the working relay's client too, between subscriptions: it is dialed
                // for each one, as before. Parking holds back only what fails.
                assertEquals(10, builder.dials[alive], "the working relay is dialed as usual")
                assertFalse(parking.canDial(dead))
                assertTrue(parking.canDial(alive))
            } finally {
                client.close()
            }
        }

    @Test
    fun aParkedRelayIsDialedAgainOnceItsParkingRunsOut() =
        runTest {
            var now = 1_000_000L
            val parking = RelayDialParking(nowMs = { now })
            val builder = CountingBuilder(failing = setOf(dead))
            val client = NostrClient(parking.wrap(builder), this)
            parking.attach(client)
            try {
                settle()
                client.churn(3, listOf(dead)) {
                    now += 1_000
                    settle()
                }
                assertEquals(2, builder.dials[dead])
                now += RelayDialParking.FIRST_PARK_MS + 1
                client.churn(1, listOf(dead)) { settle() }
                assertEquals(3, builder.dials[dead], "the parking ends, and the relay is tried again")
            } finally {
                client.close()
            }
        }

    @Test
    fun onlyTheRelaysTheUserTriesAgainAreForgiven() =
        runTest {
            var now = 1_000_000L
            val other = NormalizedRelayUrl("wss://other.example.com/")
            val parking = RelayDialParking(nowMs = { now })
            val builder = CountingBuilder(failing = setOf(dead, other))
            val client = NostrClient(parking.wrap(builder), this)
            parking.attach(client)
            try {
                settle()
                client.churn(3, listOf(dead, other)) {
                    now += 1_000
                    settle()
                }
                assertEquals(2, builder.dials[dead])
                client.forgiveDials(setOf(dead), parking)
                client.churn(1, listOf(dead, other)) { settle() }
                assertEquals(3, builder.dials[dead], "dialed at once")
                assertEquals(2, builder.dials[other], "still parked")
            } finally {
                client.close()
            }
        }

    @Test
    fun aReconnectThatSkipsRetryDelaysLeavesAParkedRelayAlone() =
        runTest {
            // A relay moving between the trusted, DM and money sets asks for a reconnect that skips
            // retry delays; that says nothing about the relays that keep failing.
            var now = 1_000_000L
            val parking = RelayDialParking(nowMs = { now })
            val builder = CountingBuilder(failing = setOf(dead))
            val client = NostrClient(parking.wrap(builder), this)
            parking.attach(client)
            try {
                settle()
                client.churn(2, listOf(dead)) {
                    now += 1_000
                    settle()
                }
                assertEquals(2, builder.dials[dead])
                client.subscribe("feed", mapOf(dead to listOf(Filter(kinds = listOf(1)))))
                settle()
                repeat(5) {
                    client.reconnect(onlyIfChanged = true, ignoreRetryDelays = true)
                    settle()
                }
                assertEquals(2, builder.dials[dead], "a parked relay is not dialed by a reconnect that skips retry delays")
            } finally {
                client.close()
            }
        }

    @Test
    fun aRelayThatOpensIsForgiven() {
        var now = 1_000_000L
        val parking = RelayDialParking(nowMs = { now })
        repeat(5) { parking.dialFailed(dead, "WebSocket Failure: Connection reset (IOException)") }
        assertFalse(parking.canDial(dead))
        parking.dialOpened(dead)
        assertTrue(parking.canDial(dead))
        parking.dialFailed(dead, "WebSocket Failure: Connection reset (IOException)")
        assertTrue(parking.canDial(dead), "one failure after a success parks nothing")
    }

    @Test
    fun theParkingDoublesUpToItsCeiling() {
        var now = 0L
        val parking = RelayDialParking(nowMs = { now })
        val waits =
            (1..12).map {
                parking.dialFailed(dead, "WebSocket Failure: Connection reset (IOException)")
                parking.msUntilDial(dead)
            }
        assertEquals(0L, waits[0])
        assertEquals(RelayDialParking.FIRST_PARK_MS, waits[1])
        assertEquals(RelayDialParking.FIRST_PARK_MS * 2, waits[2])
        assertEquals(RelayDialParking.MAX_PARK_MS, waits.last())
    }

    @Test
    fun aDeadDomainIsParkedForTheLongWaitAtOnce() {
        val parking = RelayDialParking(nowMs = { 0L })
        parking.dialFailed(dead, "WebSocket Failure: SOCKS: Host unreachable (SocketException)")
        assertEquals(RelayDialParking.DEAD_PARK_MS, parking.msUntilDial(dead))

        parking.dialFailed(dead, "WebSocket Failure: SOCKS: Host unreachable (SocketException)")
        assertEquals(RelayDialParking.DEAD_PARK_MS * 2, parking.msUntilDial(dead), "a dead domain doubles from the long wait")
        repeat(5) { parking.dialFailed(dead, "WebSocket Failure: SOCKS: Host unreachable (SocketException)") }
        assertEquals(RelayDialParking.MAX_PARK_MS, parking.msUntilDial(dead))

        val refused = NormalizedRelayUrl("wss://refused.example.com/")
        parking.dialFailed(refused, "Server Misconfigured. Response: 0 null. Exception: handshake failed (WebSocketException)")
        assertEquals(RelayDialParking.DEAD_PARK_MS, parking.msUntilDial(refused))
    }

    @Test
    fun aTransportChangeForgivesEveryParkedRelay() {
        val parking = RelayDialParking(nowMs = { 0L })
        repeat(5) { parking.dialFailed(dead, "WebSocket Failure: Connection reset (IOException)") }
        assertFalse(parking.canDial(dead))
        parking.clear()
        assertTrue(parking.canDial(dead))
    }

    @Test
    fun newCircuitsForgiveOnlyTheRelaysThatHadWorked() {
        val parking = RelayDialParking(nowMs = { 0L })
        val worked = NormalizedRelayUrl("wss://worked.example.com/")
        parking.dialOpened(worked)
        repeat(3) {
            parking.dialFailed(worked, "WebSocket Failure: SOCKS server general failure (SocketException)")
            parking.dialFailed(dead, "WebSocket Failure: SOCKS server general failure (SocketException)")
        }
        parking.clearProven { true }
        assertTrue(parking.canDial(worked), "a relay that had opened failed on the dead circuits")
        assertFalse(parking.canDial(dead), "a relay that never opened says nothing about the circuits")
    }

    @Test
    fun newCircuitsBeforeAnyRelayOpenedForgiveEveryone() {
        val parking = RelayDialParking(nowMs = { 0L })
        repeat(3) { parking.dialFailed(dead, "WebSocket Failure: SOCKS server general failure (SocketException)") }
        parking.clearProven { true }
        assertTrue(parking.canDial(dead))
    }

    @Test
    fun aTorRefusalThroughTheClientIsParkedLikeADeadDomain() =
        runTest {
            var now = 1_000_000L
            val parking = RelayDialParking(nowMs = { now })
            val builder = CountingBuilder(failing = setOf(dead), failure = SocketException("SOCKS: Host unreachable"))
            val client = NostrClient(parking.wrap(builder), this)
            parking.attach(client)
            try {
                settle()
                client.churn(10, listOf(dead)) {
                    now += 1_000
                    settle()
                }
                assertEquals(1, builder.dials[dead], "a dead domain is dialed once, then parked")
            } finally {
                client.close()
            }
        }

    @Test
    fun aRelayOnlySeenFailingStaysABadBetOnceForgiven() {
        val parking = RelayDialParking()
        parking.dialFailed(dead, "Connection reset")
        // Nothing opened yet: it may well be the network.
        assertTrue(parking.isGoodBet(dead))

        parking.dialOpened(alive)
        parking.dialFailed(alive, "Connection reset")
        parking.clear()
        assertTrue(parking.canDial(dead))
        assertFalse(parking.isGoodBet(dead))
        assertTrue(parking.isGoodBet(alive))

        parking.dialOpened(dead)
        assertTrue(parking.isGoodBet(dead))
    }
}
