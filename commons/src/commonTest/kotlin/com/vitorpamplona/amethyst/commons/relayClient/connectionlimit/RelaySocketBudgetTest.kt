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
package com.vitorpamplona.amethyst.commons.relayClient.connectionlimit

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [RelaySocketBudget] on a browser that lets a page have [FakeBrowser.limit] sockets, and says nothing about it. */
@OptIn(ExperimentalCoroutinesApi::class)
class RelaySocketBudgetTest {
    private fun relay(n: Int) = NormalizedRelayUrl("wss://relay$n.example.com/")

    /** A browser: refuses the dials past [limit], as fast as one to a dead relay fails. */
    private class FakeBrowser(
        private val scope: CoroutineScope,
        var limit: Int,
    ) : WebsocketBuilder,
        SocketGauge {
        val dead = HashSet<NormalizedRelayUrl>()

        /** Servers that take a connection and drop it at once. */
        val kicks = HashSet<NormalizedRelayUrl>()
        val dialsOf = HashMap<NormalizedRelayUrl, Int>()
        val live = LinkedHashSet<FakeSocket>()
        var closing = 0

        /** Every new dial fails at once, while the open sockets haven't noticed. */
        var networkGone = false

        /** Servers that ignore the close: their places stay taken. */
        val ignoresClose = HashSet<NormalizedRelayUrl>()
        var stuck = 0
        var dials = 0
        var refusals = 0
        var onFreed: () -> Unit = {}

        override fun inUse() = live.size + closing + stuck

        override fun open() = live.count { it.open }

        override fun closing() = closing

        override fun build(
            url: NormalizedRelayUrl,
            out: WebSocketListener,
        ): WebSocket = FakeSocket(url, out)

        inner class FakeSocket(
            val url: NormalizedRelayUrl,
            val out: WebSocketListener,
        ) : WebSocket {
            var open = false
            var ended = false

            override fun needsReconnect() = false

            override fun send(msg: String) = open

            override fun connect() {
                dials++
                dialsOf[url] = (dialsOf[url] ?: 0) + 1
                val refused = networkGone || inUse() >= limit
                if (refused) refusals++ else live.add(this)
                scope.launch {
                    delay(if (refused || url in dead) 2 else 80)
                    if (ended) return@launch
                    if (refused || url in dead) {
                        ended = true
                        live.remove(this@FakeSocket)
                        out.onFailure(IllegalStateException("error"), null, null)
                        onFreed()
                    } else {
                        open = true
                        out.onOpen(80, false)
                        if (url in kicks) {
                            delay(20)
                            if (ended) return@launch
                            ended = true
                            open = false
                            live.remove(this@FakeSocket)
                            out.onClosed(1008, "go away")
                            onFreed()
                        }
                    }
                }
            }

            override fun disconnect() {
                if (ended) return
                ended = true
                open = false
                if (live.remove(this) && url in ignoresClose) {
                    stuck++
                } else {
                    closing++
                    scope.launch {
                        delay(40)
                        closing--
                        onFreed()
                    }
                }
                out.onClosed(1000, "client disconnect")
            }
        }
    }

    /** The relay client's side: dials what it wants when it may, and hears how each dial ends. */
    private class Pool(
        private val builder: WebsocketBuilder,
    ) {
        val wanted = LinkedHashSet<NormalizedRelayUrl>()
        val sockets = HashMap<NormalizedRelayUrl, WebSocket>()
        val open = LinkedHashSet<NormalizedRelayUrl>()
        val everOpen = HashSet<NormalizedRelayUrl>()
        val failed = ArrayList<NormalizedRelayUrl>()

        fun dial() {
            for (url in wanted) if (url !in sockets && url !in failed && builder.canConnect(url)) connect(url)
        }

        fun connect(url: NormalizedRelayUrl) {
            val socket =
                builder.build(
                    url,
                    object : WebSocketListener {
                        override fun onOpen(
                            pingMillis: Int,
                            compression: Boolean,
                        ) {
                            open.add(url)
                            everOpen.add(url)
                        }

                        override suspend fun onMessage(text: String) = Unit

                        override fun onClosed(
                            code: Int,
                            reason: String,
                        ) {
                            sockets.remove(url)
                            open.remove(url)
                        }

                        override fun onFailure(
                            t: Throwable,
                            code: Int?,
                            response: String?,
                        ) {
                            sockets.remove(url)
                            failed.add(url)
                        }
                    },
                )
            sockets[url] = socket
            socket.connect()
        }
    }

    private class Setup(
        test: TestScope,
        limit: Int,
    ) {
        val browser = FakeBrowser(test.backgroundScope, limit)
        private var redial = {}
        private var wanted: () -> Set<NormalizedRelayUrl> = { emptySet() }
        val unsent = HashSet<NormalizedRelayUrl>()
        val budget =
            RelaySocketBudget(
                gauge = browser,
                scope = test.backgroundScope,
                cause = { ConnectionLimit.Cause.BRAVE_SHIELDS },
                answers = { !browser.networkGone },
                isWanted = { it in wanted() },
                hasUnsent = { it in unsent },
                redial = { redial() },
                nowMs = { test.currentTime },
            )

        val pool = Pool(budget.forPool(browser))

        init {
            browser.onFreed = budget::placeFreed
            redial = pool::dial
            wanted = { pool.wanted }
        }

        val found get() = budget.connectionLimit.value
    }

    /** Lets the pool ask again every few seconds, as its reconnect passes do. */
    private fun TestScope.passes(
        setup: Setup,
        ms: Long,
    ) {
        val end = currentTime + ms
        while (currentTime < end) {
            setup.pool.dial()
            advanceTimeBy(1_000)
            runCurrent()
        }
    }

    @Test
    fun withoutALimitEveryRelayDialsAndNothingIsFound() =
        runTest {
            val setup = Setup(this, limit = 10_000)
            setup.pool.wanted += (1..300).map(::relay)
            passes(setup, 10_000)

            assertNull(setup.found)
            assertEquals(300, setup.pool.open.size)
            assertEquals(300, setup.browser.dials)
        }

    @Test
    fun deadRelaysAreNotTakenForALimit() =
        runTest {
            val setup = Setup(this, limit = 10_000)
            setup.pool.wanted += (1..200).map(::relay)
            setup.browser.dead += (101..200).map(::relay)
            passes(setup, 10_000)

            assertNull(setup.found)
            assertEquals(100, setup.pool.open.size)
            assertEquals(100, setup.pool.failed.size)
            // One question to a connected relay for all of them.
            assertTrue(setup.browser.dials <= 202, "${setup.browser.dials} dials")
        }

    @Test
    fun aBurstPastTheLimitIsFoundAndNoRelayIsBlamed() =
        runTest {
            val setup = Setup(this, limit = 30)
            setup.pool.wanted += (1..100).map(::relay)
            passes(setup, 10_000)

            assertEquals(30, setup.found?.limit)
            assertTrue(assertNotNull(setup.found).waiting > 60)
            assertEquals(emptyList(), setup.pool.failed)
            assertTrue(setup.pool.open.size in 28..30, "${setup.pool.open.size} open")
        }

    @Test
    fun onceFoundTheBrowserIsNotAskedForMore() =
        runTest {
            val setup = Setup(this, limit = 30)
            setup.pool.wanted += (1..100).map(::relay)
            passes(setup, 10_000)
            val before = setup.browser.refusals
            passes(setup, 120_000)

            // Only the one look whether the limit is still there, with a second socket to two relays.
            assertEquals(before + 2, setup.browser.refusals)
        }

    @Test
    fun theUsersOwnRelaysGetPlacesAndKeepThem() =
        runTest {
            val setup = Setup(this, limit = 30)
            val own = (90..95).map(::relay)
            setup.budget.setPriorities(RelayPriorities(LinkedHashSet(own), emptyMap()))
            setup.pool.wanted += (1..100).map(::relay)
            passes(setup, 15_000)
            assertTrue(setup.pool.open.containsAll(own))

            val sockets = own.map { setup.pool.sockets[it] }
            passes(setup, 300_000)
            assertEquals(sockets, own.map { setup.pool.sockets[it] })
        }

    @Test
    fun theOtherRelaysTakeTurnsUntilEachWasRead() =
        runTest {
            val setup = Setup(this, limit = 30)
            setup.pool.wanted += (1..60).map(::relay)
            passes(setup, 10 * 60_000)

            assertEquals(60, setup.pool.everOpen.size)
            assertTrue(setup.pool.open.size >= 28)
        }

    @Test
    fun aDeadRelayUnderTheLimitStillFails() =
        runTest {
            val setup = Setup(this, limit = 30)
            setup.pool.wanted += (1..60).map(::relay)
            passes(setup, 10_000)
            setup.browser.dead += relay(61)
            setup.pool.wanted += relay(61)
            passes(setup, 5 * 60_000)

            assertEquals(listOf(relay(61)), setup.pool.failed)
            assertEquals(30, setup.found?.limit)
        }

    @Test
    fun aSideClientsDialWaitsForAPlaceAndGetsIt() =
        runTest {
            val setup = Setup(this, limit = 30)
            setup.pool.wanted += (1..60).map(::relay)
            passes(setup, 10_000)

            val side = Pool(setup.budget.onDemand(setup.browser))
            assertTrue(setup.budget.onDemand(setup.browser).canConnect(relay(200)))
            side.connect(relay(200))
            passes(setup, 3_000)

            assertEquals(setOf(relay(200)), side.open)
            assertEquals(emptyList(), side.failed)
        }

    @Test
    fun aSideClientsDialThatNeverGetsAPlaceFails() =
        runTest {
            val setup = Setup(this, limit = 12)
            setup.pool.wanted += (1..30).map(::relay)
            passes(setup, 10_000)
            val side = Pool(setup.budget.onDemand(setup.browser))
            (200..230).forEach { side.connect(relay(it)) }
            passes(setup, 40_000)

            assertEquals(31, side.open.size + side.failed.size)
            assertTrue(side.failed.isNotEmpty())
        }

    @Test
    fun aLimitThatGoesAwayIsForgotten() =
        runTest {
            val setup = Setup(this, limit = 30)
            setup.pool.wanted += (1..60).map(::relay)
            passes(setup, 10_000)
            assertEquals(30, setup.found?.limit)

            setup.browser.limit = 10_000
            passes(setup, RelaySocketBudget.RECHECK_MS + 20_000)

            assertNull(setup.found)
            assertEquals(60, setup.pool.open.size)
        }

    @Test
    fun aDisconnectedPoolLeavesNoPlaceTaken() =
        runTest {
            val setup = Setup(this, limit = 30)
            setup.pool.wanted += (1..60).map(::relay)
            passes(setup, 10_000)
            setup.pool.sockets.values
                .toList()
                .forEach { it.disconnect() }
            assertEquals(0, setup.pool.open.size)

            passes(setup, 5_000)
            assertTrue(setup.pool.open.size >= 28)
            assertFalse(setup.found == null)
        }

    @Test
    fun aNetworkThatIsGoneIsNotALimit() =
        runTest {
            val setup = Setup(this, limit = 10_000)
            setup.pool.wanted += (1..20).map(::relay)
            passes(setup, 5_000)
            setup.browser.networkGone = true
            setup.pool.wanted += (21..30).map(::relay)
            passes(setup, 20_000)

            assertNull(setup.found)
            assertEquals(10, setup.pool.failed.size)
        }

    @Test
    fun relaysNobodyWantsAnymoreGetNoPlace() =
        runTest {
            val setup = Setup(this, limit = 30)
            setup.pool.wanted += (1..100).map(::relay)
            passes(setup, 10_000)
            // The user left the feed that asked for most of them.
            setup.pool.wanted.removeAll { it !in setup.pool.open }
            setup.pool.wanted += (201..205).map(::relay)
            passes(setup, 80_000)

            assertTrue(setup.pool.everOpen.containsAll((201..205).map(::relay)))
            assertTrue(assertNotNull(setup.found).waiting <= 5)
        }

    @Test
    fun whatTheUserSentDoesNotWaitForATurn() =
        runTest {
            val setup = Setup(this, limit = 30)
            setup.pool.wanted += (1..100).map(::relay)
            passes(setup, 10_000)
            setup.unsent += relay(300)
            setup.pool.wanted += relay(300)
            passes(setup, 3_000)

            assertTrue(relay(300) in setup.pool.open)
        }

    @Test
    fun aServerThatIgnoresTheCloseDoesNotHoldUpTheNext() =
        runTest {
            val setup = Setup(this, limit = 30)
            setup.pool.wanted += (1..60).map(::relay)
            passes(setup, 10_000)
            setup.browser.ignoresClose +=
                setup.browser.live
                    .first()
                    .url
            val side = Pool(setup.budget.onDemand(setup.browser))
            side.connect(relay(200))
            passes(setup, 12_000)

            assertEquals(setOf(relay(200)), side.open)
        }

    @Test
    fun aCrawlLeavesThePermanentRelaysTheirPlaces() =
        runTest {
            val setup = Setup(this, limit = 30)
            val own = (1..10).map(::relay)
            setup.budget.setPriorities(RelayPriorities(LinkedHashSet(own), emptyMap()))
            setup.pool.wanted += (1..60).map(::relay)
            passes(setup, 15_000)
            val side = Pool(setup.budget.onDemand(setup.browser))
            (200..300).forEach { side.connect(relay(it)) }
            passes(setup, 5_000)
            // One of the user's own drops: the crawl may not take its place.
            setup.pool.sockets
                .getValue(relay(3))
                .disconnect()
            passes(setup, 5_000)

            assertTrue(setup.pool.open.containsAll(own))
        }

    @Test
    fun aRelayThatDropsEveryConnectionIsLeftAlone() =
        runTest {
            val setup = Setup(this, limit = 30)
            val own = relay(1)
            setup.budget.setPriorities(RelayPriorities(linkedSetOf(own), emptyMap()))
            setup.pool.wanted += (2..60).map(::relay)
            passes(setup, 10_000)
            assertEquals(30, setup.found?.limit)
            setup.browser.kicks += own
            setup.pool.wanted += own
            passes(setup, 10 * 60_000)

            val dials = setup.browser.dialsOf.getValue(own)
            assertTrue(dials in 3..12, "$dials dials in ten minutes")
        }

    @Test
    fun aRelayTheUserJustOpenedDoesNotWaitForTheWholeFeed() =
        runTest {
            val setup = Setup(this, limit = 30)
            setup.pool.wanted += (1..200).map(::relay)
            passes(setup, 60_000)
            setup.pool.wanted += relay(300)
            passes(setup, 6_000)
            assertTrue(relay(300) in setup.pool.everOpen)

            // Back to it later, after it left the pool.
            setup.pool.wanted -= relay(300)
            setup.pool.sockets
                .remove(relay(300))
                ?.disconnect()
            passes(setup, 30_000)
            setup.pool.everOpen -= relay(300)
            setup.pool.wanted += relay(300)
            passes(setup, 6_000)
            assertTrue(relay(300) in setup.pool.everOpen)
        }

    @Test
    fun aCrawlLeavesRoomForWhatTheUserSends() =
        runTest {
            val setup = Setup(this, limit = 30)
            setup.budget.setPriorities(RelayPriorities(LinkedHashSet((1..24).map(::relay)), emptyMap()))
            setup.pool.wanted += (1..60).map(::relay)
            passes(setup, 15_000)
            val side = Pool(setup.budget.onDemand(setup.browser))
            (200..300).forEach { side.connect(relay(it)) }
            passes(setup, 12_000)
            setup.unsent += relay(400)
            setup.pool.wanted += relay(400)
            passes(setup, 5_000)

            assertTrue(relay(400) in setup.pool.open)
        }

    @Test
    fun aCrawlDoesNotCutADelivery() =
        runTest {
            val setup = Setup(this, limit = 30)
            setup.budget.setPriorities(RelayPriorities(LinkedHashSet((1..24).map(::relay)), emptyMap()))
            setup.pool.wanted += (1..60).map(::relay)
            passes(setup, 15_000)
            setup.unsent += relay(400)
            setup.pool.wanted += relay(400)
            passes(setup, 2_000)
            val delivering = assertNotNull(setup.pool.sockets[relay(400)])
            val side = Pool(setup.budget.onDemand(setup.browser))
            (200..230).forEach { side.connect(relay(it)) }
            passes(setup, 5_000)

            assertEquals(delivering, setup.pool.sockets[relay(400)])
        }

    @Test
    fun deadRelaysUnderTheLimitDoNotKeepTheBrowserBusy() =
        runTest {
            val setup = Setup(this, limit = 30)
            setup.pool.wanted += (1..60).map(::relay)
            passes(setup, 10_000)
            val before = setup.browser.refusals
            val dead = (100..160).map(::relay)
            setup.browser.dead += dead
            setup.pool.wanted += dead
            passes(setup, 5 * 60_000)

            assertTrue(setup.pool.failed.size > 30, "${setup.pool.failed.size} failed")
            val asked = setup.browser.refusals - before
            assertTrue(asked <= 14, "$asked refused sockets")
        }

    @Test
    fun aSignInsRelaysComeFirstUntilItEnds() {
        val own = RelayPriorities(linkedSetOf(relay(1), relay(2)), mapOf(relay(3) to setOf("a")))
        val signIns = SignInRelays()
        signIns.registerSignerRelays(setOf(relay(9)))
        signIns.registerSignerRelays(setOf(relay(9)))
        signIns.unregisterSignerRelays(setOf(relay(9)))

        assertEquals(listOf(relay(9), relay(1), relay(2)), own.withSignIns(signIns.flow.value).essential.toList())
        signIns.unregisterSignerRelays(setOf(relay(9)))
        assertEquals(own, own.withSignIns(signIns.flow.value))
    }

    @Test
    fun aCrawlAsksNoMoreRelaysThanItGetsPlaces() {
        val limit: ConnectionLimit? = ConnectionLimit(30, 0, ConnectionLimit.Cause.BRAVE_SHIELDS)
        assertEquals(5, limit.relaysAtOnce(50))
        assertEquals(3, limit.relaysAtOnce(3))
        assertEquals(50, null.relaysAtOnce(50))
    }
}
