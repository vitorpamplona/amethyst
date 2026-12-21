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
package com.vitorpamplona.amethyst.commons.model.localRelays

import com.vitorpamplona.amethyst.commons.relayClient.LocalRelayCopyClient
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.NostrServer
import com.vitorpamplona.quartz.nip01Core.relay.server.inprocess.InProcessWebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The local relay sync and [LocalRelayCopyClient] against in-process relays (geode's
 * [NostrServer] on in-memory SQLite, NIP-77 included).
 */
class LocalRelaySyncTest {
    private companion object {
        const val PAGED_DEADLINE_MS = LocalRelaySync.SOURCE_TIMEOUT_MS * 3
    }

    private val outbox = "wss://outbox.example.com".normalizeRelayUrl()
    private val inbox = "wss://inbox.example.com".normalizeRelayUrl()
    private val dm = "wss://dm.example.com".normalizeRelayUrl()
    private val local = "ws://localhost:4869".normalizeRelayUrl()

    /** An outbox without NIP-77: it refuses every NEG-OPEN, so the sync pages it over REQ. */
    private val pagedOutbox = "wss://paged.example.com".normalizeRelayUrl()

    private val stores = listOf(outbox, inbox, dm, local, pagedOutbox).associateWith { EventStore(null) }
    private val servers =
        stores.mapValues { (url, store) ->
            if (url == pagedOutbox) {
                NostrServer(store, negentropySettings = NegentropySettings(maxSessionsPerConnection = 0))
            } else {
                NostrServer(store)
            }
        }
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    private object NeverConnects : WebSocket {
        override fun needsReconnect() = false

        override fun connect() {}

        override fun disconnect() {}

        override fun send(msg: String) = false
    }

    private val sockets =
        object : WebsocketBuilder {
            override fun build(
                url: NormalizedRelayUrl,
                out: WebSocketListener,
            ) = servers[url]?.let { InProcessWebSocket(it, out) } ?: NeverConnects
        }

    private fun newClient() = NostrClient(sockets, scope)

    private val me = NostrSignerInternal(KeyPair())
    private val someoneElse = NostrSignerInternal(KeyPair())

    @AfterTest
    fun tearDown() {
        scope.cancel()
        servers.values.forEach { it.close() }
    }

    private suspend fun note(
        signer: NostrSignerInternal,
        text: String,
        mention: String? = null,
    ): Event =
        signer.sign(
            TextNoteEvent.build(text) {
                if (mention != null) add(arrayOf("p", mention))
            },
        )

    private suspend fun idsOn(relay: NormalizedRelayUrl): Set<String> =
        stores
            .getValue(relay)
            .query<Event>(Filter())
            .map { it.id }
            .toSet()

    private fun sync(
        localRelays: Set<NormalizedRelayUrl> = setOf(local),
        outboxRelays: Set<NormalizedRelayUrl> = setOf(outbox),
        inboxRelays: Set<NormalizedRelayUrl> = setOf(inbox),
        dmRelays: Set<NormalizedRelayUrl> = setOf(dm),
    ) = LocalRelaySync(
        pubKey = me.pubKey,
        localRelays = { localRelays },
        outboxRelays = { outboxRelays },
        inboxRelays = { inboxRelays },
        dmRelays = { dmRelays },
        blockedRelays = { emptySet() },
        clientBuilder = ::newClient,
        authenticate = null,
        scope = scope,
    )

    @Test
    fun copiesMyEventsMentionsAndDmsToTheLocalRelayAndThenOnlyWhatIsMissing() =
        runBlocking {
            val mine = (1..3).map { note(me, "mine $it") }
            val mentions = (1..2).map { note(someoneElse, "hi $it", mention = me.pubKey) }
            val unrelated = note(someoneElse, "not about me")
            val dmToMe = someoneElse.sign(eventTemplate<Event>(4, "ciphertext") { add(arrayOf("p", me.pubKey)) })

            mine.forEach { stores.getValue(outbox).insert(it) }
            (mentions + unrelated).forEach { stores.getValue(inbox).insert(it) }
            stores.getValue(dm).insert(dmToMe)
            // The local relay already has one of them.
            stores.getValue(local).insert(mine.first())

            val sync = sync()
            withTimeout(30_000) { sync.syncIfStale(maxAgeSecs = 0) }

            val finished = assertIs<LocalRelaySync.State.Finished>(sync.state.value)
            assertEquals(5, finished.downloaded)
            assertEquals(0, finished.failedRelays)
            // Every source here speaks NIP-77, so none was paged.
            assertTrue(finished.relays.all { it.status == LocalRelaySync.RelayStatus.Done(paged = false) }, "${finished.relays}")
            assertEquals((mine + mentions + dmToMe).map { it.id }.toSet(), idsOn(local))

            // A second run reconciles and finds nothing missing.
            withTimeout(30_000) { sync.syncIfStale(maxAgeSecs = 0) }
            assertEquals(0, assertIs<LocalRelaySync.State.Finished>(sync.state.value).downloaded)
            assertEquals(6, idsOn(local).size)
        }

    @Test
    fun aRelayWithoutNip77IsPagedAndOnlyWhatTheLocalRelayLacksIsCopiedAndCounted() =
        runBlocking {
            val mine = (1..4).map { note(me, "mine $it") }
            mine.forEach { stores.getValue(pagedOutbox).insert(it) }
            // The local relay already has two: the paged relay sends them anyway.
            mine.take(2).forEach { stores.getValue(local).insert(it) }

            // The relay answers NEG-OPEN with a NOTICE, so each run first waits out the NIP-77
            // idle timeout (LocalRelaySync.SOURCE_TIMEOUT_MS) before it pages.
            val sync = sync(outboxRelays = setOf(pagedOutbox), inboxRelays = emptySet(), dmRelays = emptySet())
            withTimeout(PAGED_DEADLINE_MS) { sync.syncIfStale(maxAgeSecs = 0) }

            val finished = assertIs<LocalRelaySync.State.Finished>(sync.state.value)
            assertEquals(LocalRelaySync.RelayStatus.Done(paged = true), finished.relays.single().status)
            assertEquals(2, finished.downloaded, "only the two the local relay lacked")
            assertEquals(mine.map { it.id }.toSet(), idsOn(local))

            // Paged again, everything arrives again, and none of it counts.
            withTimeout(PAGED_DEADLINE_MS) { sync.syncIfStale(maxAgeSecs = 0) }
            assertEquals(0, assertIs<LocalRelaySync.State.Finished>(sync.state.value).downloaded)
        }

    @Test
    fun concurrentStartsRunOneSync() =
        runBlocking {
            stores.getValue(outbox).insert(note(me, "mine"))
            var built = 0
            // Held until every caller has asked: a run that finished first would rightly let a
            // late caller start a second one.
            val allAsked = CountDownLatch(16)
            val sync =
                LocalRelaySync(
                    pubKey = me.pubKey,
                    localRelays = { setOf(local) },
                    outboxRelays = { setOf(outbox) },
                    inboxRelays = { emptySet() },
                    dmRelays = { emptySet() },
                    blockedRelays = { emptySet() },
                    clientBuilder = {
                        synchronized(this@LocalRelaySyncTest) { built++ }
                        allAsked.await(10, TimeUnit.SECONDS)
                        newClient()
                    },
                    authenticate = null,
                    scope = scope,
                )
            // Many callers at once, from many threads: the first wins, the rest see it running.
            val start = CompletableDeferred<Unit>()
            val callers =
                (1..16).map {
                    scope.launch {
                        start.await()
                        sync.syncNow()
                        allAsked.countDown()
                    }
                }
            start.complete(Unit)
            callers.joinAll()
            withTimeout(30_000) { sync.syncIfStale(maxAgeSecs = Long.MAX_VALUE) }
            assertEquals(1, built)
        }

    @Test
    fun withoutALocalRelayTheSyncSaysSo() =
        runBlocking {
            val sync = sync(localRelays = emptySet())
            sync.syncNow()
            withTimeout(5_000) {
                while (sync.state.value !is LocalRelaySync.State.Failed) delay(20)
            }
            assertEquals(LocalRelaySync.Reason.NO_LOCAL_RELAY, (sync.state.value as LocalRelaySync.State.Failed).reason)
        }

    @Test
    fun publishesReachTheLocalRelayButEphemeralEventsDoNot() =
        runBlocking {
            val client = LocalRelayCopyClient(newClient(), provider = { setOf(local) })
            val post = note(me, "hello")
            val typing = me.sign(eventTemplate<Event>(20001, "ephemeral"))

            client.publish(post, setOf(outbox))
            client.publish(typing, setOf(outbox))

            withTimeout(10_000) {
                while (post.id !in idsOn(local) || post.id !in idsOn(outbox)) delay(20)
            }
            assertTrue(typing.id !in idsOn(local))
            client.close()
        }

    @Test
    fun receivedEventsAreForwardedOnlyFromOtherRelaysAndOnlyWhenTheLocalRelayIsConnected() =
        runBlocking {
            val client = LocalRelayCopyClient(newClient(), provider = { setOf(local) })
            val fromOutbox = note(someoneElse, "from a remote relay")
            val fromLocal = note(someoneElse, "already local")

            // Not connected yet: nothing is queued for the local relay.
            client.forwardReceived(fromOutbox, outbox)
            delay(300)
            assertTrue(fromOutbox.id !in idsOn(local))

            // A REQ connects the local relay.
            client.subscribe("probe", mapOf(local to listOf(Filter(kinds = listOf(1), limit = 1))), null)
            withTimeout(10_000) { while (local !in client.connectedRelaysFlow().value) delay(20) }

            client.forwardReceived(fromOutbox, outbox)
            client.forwardReceived(fromLocal, local)
            withTimeout(10_000) { while (fromOutbox.id !in idsOn(local)) delay(20) }
            delay(300)
            assertTrue(fromLocal.id !in idsOn(local))
            client.close()
        }

    @Test
    fun userInfoReceivedWhileTheLocalRelayIsDownReachesItWhenItConnects() =
        runBlocking {
            val client = LocalRelayCopyClient(newClient(), provider = { setOf(local) }, scope = scope)
            val profile = someoneElse.sign(eventTemplate<Event>(0, "{\"name\":\"someone\"}"))
            val relayList = someoneElse.sign(eventTemplate<Event>(10002, "") { add(arrayOf("r", outbox.url)) })
            val post = note(someoneElse, "a post")

            // Not connected: the post is dropped as before, the user info waits.
            client.forwardReceived(profile, outbox)
            client.forwardReceived(relayList, outbox)
            client.forwardReceived(post, outbox)
            assertEquals(2, client.pendingUserInfoCount)

            client.subscribe("probe", mapOf(local to listOf(Filter(kinds = listOf(1), limit = 1))), null)
            withTimeout(10_000) {
                while (profile.id !in idsOn(local) || relayList.id !in idsOn(local)) delay(20)
            }
            assertEquals(0, client.pendingUserInfoCount)
            delay(300)
            assertTrue(post.id !in idsOn(local), "everything else still needs the relay connected")
            client.close()
        }

    @Test
    fun aNewLocalRelayGetsTheUserInfoTheAppAlreadyHolds() =
        runBlocking {
            val client = LocalRelayCopyClient(newClient(), provider = { setOf(local) }, scope = scope)
            val profile = someoneElse.sign(eventTemplate<Event>(0, "{\"name\":\"someone\"}"))
            val post = note(someoneElse, "not user info")

            client.copyUserInfo(listOf(profile, post), setOf(local))

            client.subscribe("probe", mapOf(local to listOf(Filter(kinds = listOf(1), limit = 1))), null)
            withTimeout(10_000) { while (profile.id !in idsOn(local)) delay(20) }
            delay(300)
            assertTrue(post.id !in idsOn(local))
            client.close()
        }

    /**
     * A run is swapped in before it starts: a caller between the two once saw "none running" and
     * started a second run, about one round in a hundred here. [concurrentStartsRunOneSync] hit it in
     * CI only now and then, so this asks many rounds.
     */
    @Test
    fun aRunAboutToStartIsNotStartedAgain() =
        runBlocking {
            var twice = 0
            repeat(200) {
                var built = 0
                val allAsked = CountDownLatch(16)
                val sync =
                    LocalRelaySync(
                        pubKey = me.pubKey,
                        localRelays = { setOf(local) },
                        outboxRelays = { setOf(outbox) },
                        inboxRelays = { emptySet() },
                        dmRelays = { emptySet() },
                        blockedRelays = { emptySet() },
                        clientBuilder = {
                            synchronized(this@LocalRelaySyncTest) { built++ }
                            // Held until every caller has asked, then stopped: no relay work. A
                            // cancellation ends the run quietly; any other throw would escape the
                            // sync's job and fail whichever test runs next.
                            allAsked.await(10, TimeUnit.SECONDS)
                            throw CancellationException("stopped before connecting")
                        },
                        authenticate = null,
                        scope = scope,
                    )
                val start = CompletableDeferred<Unit>()
                val callers =
                    (1..16).map {
                        scope.launch {
                            start.await()
                            sync.syncNow()
                            allAsked.countDown()
                        }
                    }
                start.complete(Unit)
                callers.joinAll()
                withTimeout(5_000) { while (sync.isRunning) delay(5) }
                if (synchronized(this@LocalRelaySyncTest) { built } > 1) twice++
            }
            assertEquals(0, twice, "rounds that started a second sync")
        }
}
