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
package com.vitorpamplona.amethyst.ui.screen.loggedIn.relays.move

import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyObserver
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopySpec
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyTargets
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventCopier
import com.vitorpamplona.geode.InProcessRelays
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.geode.testing.RelayClientTest
import com.vitorpamplona.geode.testing.preload
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.pTag
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/**
 * Relay Move's copy engine ([EventCopier]) against geode's in-process relays: the account's events
 * live on relays A and B, the copy fills C, and the assertions read C's store. The Move's state
 * machine is covered by commons' RelayMoveStateMachineTest and the move end to end by cli's
 * RelayMoveLiveTest.
 *
 * Geode speaks NIP-77, so the default hub exercises the negentropy path. [noNip77Hub] refuses every
 * NEG-OPEN (no sessions allowed), which is how a relay without NIP-77 looks to the client, to cover
 * the fallback to paged REQs.
 */
class RelayMoveTest : RelayClientTest() {
    private val account = NostrSignerSync(KeyPair())
    private val other = NostrSignerSync(KeyPair())

    private val a: NormalizedRelayUrl = RelayUrlNormalizer.normalize("ws://a.relay/")
    private val b: NormalizedRelayUrl = RelayUrlNormalizer.normalize("ws://b.relay/")
    private val c: NormalizedRelayUrl = RelayUrlNormalizer.normalize("ws://c.relay/")

    private val noNip77Hub = InProcessRelays(negentropySettings = NegentropySettings(maxSessionsPerConnection = 0))

    @After
    fun tearDownNoNip77Hub() {
        noNip77Hub.close()
    }

    private fun note(
        author: NostrSignerSync,
        content: String,
        createdAt: Long,
        tagged: HexKey? = null,
    ): Event = author.sign(eventTemplate<Event>(1, content, createdAt) { tagged?.let { pTag(it) } })

    private val now = 1_700_000_000L
    private val mine = List(8) { note(account, "mine $it", now - it * 60) }
    private val mention = note(other, "hey", now, tagged = account.pubKey)
    private val noise = note(other, "unrelated", now)

    /** A holds mine[0..4] + a mention + noise; B holds mine[3..7]; C already has mine[0]. */
    private suspend fun preload(
        hubOfA: InProcessRelays = hub,
        hubOfB: InProcessRelays = hub,
    ) {
        hubOfA.getOrCreate(a).preload(mine.subList(0, 5) + mention + noise)
        hubOfB.getOrCreate(b).preload(mine.subList(3, 8))
        hub.getOrCreate(c).preload(listOf(mine[0]))
    }

    private fun router(bHub: InProcessRelays) =
        object : WebsocketBuilder {
            override fun build(
                url: NormalizedRelayUrl,
                out: WebSocketListener,
            ): WebSocket = if (url == b) bHub.build(url, out) else hub.build(url, out)
        }

    private suspend fun RelayEngine.awaitCount(
        filter: Filter,
        expected: Int,
    ): Int =
        withTimeoutOrNull(10_000) {
            while (store.count(filter) < expected) delay(25)
            store.count(filter)
        } ?: store.count(filter)

    /** Records which relays were read over NIP-77 and which fell back to paging. */
    private class NegentropyLog : CopyObserver {
        val active = Collections.synchronizedSet(mutableSetOf<NormalizedRelayUrl>())
        val fellBack = Collections.synchronizedSet(mutableSetOf<NormalizedRelayUrl>())
        val reconciledTargets = Collections.synchronizedMap(mutableMapOf<NormalizedRelayUrl, Int>())

        override fun onSourceNegentropy(
            relay: NormalizedRelayUrl,
            active: Boolean,
        ) {
            if (active) this.active.add(relay) else fellBack.add(relay)
        }

        override fun onTargetReconciled(
            target: NormalizedRelayUrl,
            held: Int,
        ) {
            reconciledTargets[target] = held
        }
    }

    private fun spec(useNegentropy: Boolean) =
        CopySpec(
            pubKey = account.pubKey,
            sources = listOf(a, b),
            targets = CopyTargets(authored = setOf(c)),
            useNegentropy = useNegentropy,
        )

    @Test
    fun negentropyReconcilesTheTargetAndSkipsWhatItHolds() =
        runBlocking {
            preload()
            val log = NegentropyLog()
            val result = EventCopier({ NostrClient(hub, scope) }, relayTimeoutMs = 1_500L, negentropyIdleMs = 1_000L).copy(spec(useNegentropy = true), log)

            assertEquals("C's one authored event was learned over NIP-77", mapOf(c to 1), log.reconciledTargets)
            assertEquals("both sources reconciled", setOf(a, b), log.active)
            assertTrue("nobody fell back to paging", log.fellBack.isEmpty())
            assertEquals(mine.size, result.found)
            assertEquals(mine.size - 1, result.copied)
            assertEquals(1, result.alreadyThere)
            assertEquals("the event C held was never sent", mine.size - 1, result.sent)
            assertEquals(mine.size, hub.getOrCreate(c).awaitCount(Filter(authors = listOf(account.pubKey)), mine.size))
        }

    @Test
    fun aSourceWithoutNip77FallsBackToPaging() =
        runBlocking {
            preload(hubOfB = noNip77Hub)
            val log = NegentropyLog()
            val result = EventCopier({ NostrClient(router(noNip77Hub), scope) }, relayTimeoutMs = 1_500L, negentropyIdleMs = 1_000L).copy(spec(useNegentropy = true), log)

            assertTrue("B refused NEG-OPEN and was paged", b in log.fellBack)
            assertFalse("A still reconciled", a in log.fellBack)
            assertEquals(mine.size, result.found)
            assertEquals(mine.size - 1, result.copied)
            assertEquals(1, result.alreadyThere)
            assertEquals(mine.size, hub.getOrCreate(c).awaitCount(Filter(authors = listOf(account.pubKey)), mine.size))
        }

    @Test
    fun pagedCopyCountsTheTargetsDuplicateAnswers() =
        runBlocking {
            preload()
            val result = EventCopier({ NostrClient(hub, scope) }, relayTimeoutMs = 1_500L, negentropyIdleMs = 1_000L).copy(spec(useNegentropy = false), object : CopyObserver {})

            assertEquals(mine.size, result.found)
            assertEquals("without NIP-77 every event is sent", mine.size, result.sent)
            assertEquals(mine.size - 1, result.copied)
            assertEquals("C answered duplicate: for the event it had", 1, result.alreadyThere)
            assertEquals(0, result.refused)
        }

    /** The client clears its outbox before it tells its listeners of an OK: the copy must wait for both. */
    @Test
    fun aCopyCountsAnswersThatReachItAfterTheOutboxIsEmpty() =
        runBlocking {
            preload()
            val slowOk =
                object : RelayConnectionListener {
                    override suspend fun onIncomingMessage(
                        relay: IRelayClient,
                        msgStr: String,
                        msg: Message,
                    ) {
                        if (msg is OkMessage) delay(250)
                    }
                }
            // Added before the copier's own listener, so each OK reaches the copier 250 ms late.
            val copier = EventCopier({ NostrClient(hub, scope).apply { addConnectionListener(slowOk) } })
            val result = copier.copy(spec(useNegentropy = false), object : CopyObserver {})

            assertEquals(mine.size, result.sent)
            assertEquals(mine.size - 1, result.copied)
            assertEquals(1, result.alreadyThere)
        }
}
