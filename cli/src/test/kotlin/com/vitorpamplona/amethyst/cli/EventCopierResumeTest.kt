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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyLane
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyObserver
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyProgress
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyRefusals
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopySpec
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyTargetState
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyTargets
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyWalk
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventCopier
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync
import com.vitorpamplona.amethyst.commons.relays.eventsync.FileCopyCheckpoints
import com.vitorpamplona.amethyst.commons.relays.eventsync.SyncDates
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okio.Path.Companion.toOkioPath
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What happens to a copy whose targets do not all behave: the ones that go quiet are named, the slow
 * ones do not hold the others back, and a copy that ended early goes on where it was. In every case
 * a target ends up with every event, and is not sent again what it already answered for.
 */
class EventCopierResumeTest {
    private val rig = RelayRig()
    private val subject = TestSubject(rig)
    private val me get() = subject.pubKey
    private val now = TimeUtils.now()
    private val other = NostrSignerInternal(KeyPair())
    private val folder = Files.createTempDirectory("relay-sync-test")

    private val a = relayUrl(8501)
    private val b = relayUrl(8502)
    private val c = relayUrl(8503)
    private val d = relayUrl(8504)
    private val e = relayUrl(8505)

    @AfterTest
    fun teardown() {
        rig.close()
        folder.toFile().deleteRecursively()
    }

    private suspend fun mine(count: Int): List<Event> = (0 until count).map { subject.note("mine $it", now - 60 - it) }

    private suspend fun mentions(count: Int): List<Event> = (0 until count).map { n -> other.sign(eventTemplate<Event>(1, "hey $n", now - 30 - n) { add(PTag.assemble(me, null)) }) }

    /** A write-only relay that answers [answersLeft] events, each after [delayMs], and then nothing. */
    private inner class Target {
        val answersLeft = AtomicInteger(Int.MAX_VALUE)

        @Volatile var delayMs = 0L
        val received = AtomicInteger()
        val holds: MutableSet<HexKey> = ConcurrentHashMap.newKeySet()

        /** What it answers an event it won't take. Null when it takes it. */
        @Volatile var refusal: (HexKey) -> String? = { null }

        @Volatile var lastAnswerAt = 0L

        fun socket(out: WebSocketListener): WebSocket =
            object : WebSocket {
                private val inbox = Channel<String>(Channel.UNLIMITED)

                override fun needsReconnect() = false

                override fun connect() {
                    rig.scope.launch {
                        out.onOpen(1, false)
                        for (msg in inbox) {
                            val id = EVENT_ID.find(msg)?.groupValues?.get(1) ?: continue
                            if (delayMs > 0) delay(delayMs)
                            if (answersLeft.getAndDecrement() <= 0) continue
                            refusal(id)?.let {
                                out.onMessage("[\"OK\",\"$id\",false,\"$it\"]")
                                continue
                            }
                            val new = holds.add(id)
                            lastAnswerAt = System.currentTimeMillis()
                            out.onMessage("[\"OK\",\"$id\",true,\"${if (new) "" else "duplicate: have it"}\"]")
                        }
                    }
                }

                override fun disconnect() {
                    inbox.close()
                }

                override fun send(msg: String): Boolean {
                    if (msg.startsWith("[\"EVENT\"")) received.incrementAndGet()
                    return inbox.trySend(msg).isSuccess
                }
            }
    }

    /**
     * [client], noting in [asked] the events the copy publishes to [relay]. Its socket sees more: a client
     * that is still opening one replays what it owes and then sends what was published meanwhile.
     */
    private fun recording(
        client: INostrClient,
        relay: NormalizedRelayUrl,
        asked: MutableList<HexKey>,
    ): INostrClient =
        object : INostrClient by client {
            override fun publish(
                event: Event,
                relayList: Set<NormalizedRelayUrl>,
            ) {
                if (relay in relayList) asked += event.id
                client.publish(event, relayList)
            }
        }

    private fun clientWith(targets: Map<NormalizedRelayUrl, Target>): INostrClient =
        NostrClient(
            object : WebsocketBuilder {
                override fun build(
                    url: NormalizedRelayUrl,
                    out: WebSocketListener,
                ): WebSocket = targets[url]?.socket(out) ?: rig.router.build(url, out)
            },
            rig.scope,
        )

    private fun copier(
        targets: Map<NormalizedRelayUrl, Target>,
        lagMs: Long = 60_000,
        pageSize: Int = 100,
        silenceMs: Long = 1_000,
    ) = EventCopier({ clientWith(targets) }, relayTimeoutMs = silenceMs, negentropyIdleMs = 1_000, targetLagMs = lagMs, pageSize = pageSize)

    private class States : CopyObserver {
        val seen: MutableList<Pair<NormalizedRelayUrl, CopyTargetState>> = Collections.synchronizedList(mutableListOf())
        val catchUps = AtomicInteger()

        override fun onTargetState(
            target: NormalizedRelayUrl,
            state: CopyTargetState,
        ) {
            seen += target to state
        }

        override fun onCatchUp(
            targets: Set<NormalizedRelayUrl>,
            sources: Int,
        ) {
            catchUps.incrementAndGet()
        }
    }

    private fun ids(events: List<Event>) = events.mapTo(HashSet()) { it.id }

    @Test
    fun aTargetThatGoesQuietIsNamedAndLaterGetsOnlyTheRest() =
        runBlocking {
            val notes = mine(1_000)
            rig.seed(a, notes)
            val good = Target()
            val quiet = Target().also { it.answersLeft.set(650) }
            val targets = mapOf(c to good, d to quiet)
            val spec = CopySpec(me, listOf(a), CopyTargets(authored = setOf(c, d)))
            val progress = CopyProgress()
            val states = States()

            // Longer than a slow runner stalls: a stall taken for silence gives the target up too early.
            val first = withTimeout(60_000) { copier(targets, silenceMs = 5_000).copy(spec, states, progress) }
            assertEquals(ids(notes), good.holds)
            assertEquals(setOf(d), first.missedTargets)
            assertTrue(first.unfinishedSources.isEmpty())
            assertFalse(first.complete)
            assertTrue(d to CopyTargetState.NOT_ANSWERING in states.seen, states.seen.toString())
            assertEquals(1, states.catchUps.get(), "it got a second chance")

            // Not always 350: an event the client sent twice uses up two of the 650 answers.
            val missing = notes.size - quiet.holds.size
            quiet.answersLeft.set(Int.MAX_VALUE)
            val sentToGood = good.received.get()
            val askedOfQuiet = Collections.synchronizedList(mutableListOf<HexKey>())
            val again = EventCopier({ recording(clientWith(targets), d, askedOfQuiet) }, relayTimeoutMs = 5_000, negentropyIdleMs = 1_000, targetLagMs = 60_000, pageSize = 100)
            val second = withTimeout(60_000) { again.copy(spec, States(), CopyProgress(progress.positions())) }
            assertTrue(second.complete, second.toString())
            assertEquals(ids(notes), quiet.holds)
            assertEquals(sentToGood, good.received.get(), "nothing for the one that has everything")
            val resent = askedOfQuiet.size
            assertTrue(resent in missing..missing + 120, "at most one page of what it has goes again: $resent with $missing missing")
        }

    @Test
    fun aSlowTargetDoesNotHoldBackTheOthers() =
        runBlocking {
            val notes = mine(2_000)
            rig.seed(a, notes)
            val fast = Target()
            val slow = Target().also { it.delayMs = 5 }
            val states = States()
            val start = System.currentTimeMillis()
            val result =
                withTimeout(100_000) {
                    copier(mapOf(c to fast, d to slow), lagMs = 500, pageSize = 500)
                        .copy(CopySpec(me, listOf(a), CopyTargets(authored = setOf(c, d))), states)
                }
            assertTrue(result.complete, result.toString())
            assertEquals(ids(notes), fast.holds)
            assertEquals(ids(notes), slow.holds)
            assertTrue(d to CopyTargetState.LATER in states.seen, states.seen.toString())
            val fastTook = fast.lastAnswerAt - start
            val slowTook = slow.lastAnswerAt - start
            assertTrue(fastTook * 2 < slowTook, "the fast one was done after $fastTook ms, the slow one after $slowTook ms")
        }

    @Test
    fun aSourceThatStopsHalfwayIsNamedAndReadOnFromThere() =
        runBlocking {
            val notes = mine(600)
            rig.seed(a, notes)
            val target = Target()
            val spec = CopySpec(me, listOf(a), CopyTargets(authored = setOf(c)))
            val progress = CopyProgress()
            val broken = AtomicInteger(3)
            val asked = Collections.synchronizedList(mutableListOf<HexKey>())

            // The source answers three pages, then its REQs go nowhere.
            fun client(): INostrClient =
                NostrClient(
                    object : WebsocketBuilder {
                        override fun build(
                            url: NormalizedRelayUrl,
                            out: WebSocketListener,
                        ): WebSocket {
                            if (url == c) return target.socket(out)
                            val real = rig.router.build(url, out)
                            return object : WebSocket by real {
                                override fun send(msg: String) = if (msg.startsWith("[\"REQ\"") && broken.getAndDecrement() <= 0) true else real.send(msg)
                            }
                        }
                    },
                    rig.scope,
                )

            fun copier() = EventCopier({ recording(client(), c, asked) }, relayTimeoutMs = 1_000, negentropyIdleMs = 1_000, pageSize = 100)
            val first = withTimeout(60_000) { copier().copy(spec, States(), progress) }
            assertEquals(setOf(a), first.unfinishedSources)
            assertTrue(first.missedTargets.isEmpty(), "the target answered everything it was sent")
            assertTrue(target.holds.size in 250..350, "${target.holds.size}")

            broken.set(Int.MAX_VALUE)
            asked.clear()
            val second = withTimeout(60_000) { copier().copy(spec, States(), CopyProgress(progress.positions())) }
            assertTrue(second.complete)
            assertEquals(ids(notes), target.holds)
            assertTrue(asked.size < 420, "only the rest is read again: ${asked.size}")
        }

    @Test
    fun aRelayThatWasNeverThereDoesNotMakeTheCopyIncomplete() =
        runBlocking {
            val notes = mine(30)
            rig.seed(a, notes)
            rig.modes[b] = RelayMode.DEAD
            val target = Target()
            val result = withTimeout(60_000) { copier(mapOf(c to target)).copy(CopySpec(me, listOf(a, b), CopyTargets(authored = setOf(c))), States()) }
            assertTrue(result.complete, result.toString())
            assertEquals(ids(notes), target.holds)
        }

    /**
     * The first source was through with the target because the second one had the events first, and the
     * second one never got them delivered. Continued, the first one is read again for another target,
     * and serves those events before the second one does.
     */
    @Test
    fun anEventIsStillSentWhenTheFirstToServeItIsThroughWithTheTarget() =
        runBlocking {
            val notes = mine(60)
            rig.seed(a, notes)
            rig.seed(b, notes)
            val targets = mapOf(c to Target(), d to Target())
            val askedOfD = Collections.synchronizedList(mutableListOf<HexKey>())

            fun client(): INostrClient =
                NostrClient(
                    object : WebsocketBuilder {
                        override fun build(
                            url: NormalizedRelayUrl,
                            out: WebSocketListener,
                        ): WebSocket {
                            targets[url]?.let { return it.socket(out) }
                            val real = rig.router.build(url, out)
                            if (url != b) return real
                            return object : WebSocket by real {
                                override fun send(msg: String): Boolean {
                                    rig.scope.launch {
                                        delay(500)
                                        real.send(msg)
                                    }
                                    return true
                                }
                            }
                        }
                    },
                    rig.scope,
                )
            val progress = CopyProgress(mapOf(CopyLane(CopyWalk.AUTHORED, a, c) to CopyProgress.DONE))
            val copier = EventCopier({ recording(client(), d, askedOfD) }, relayTimeoutMs = 2_000, negentropyIdleMs = 1_000, pageSize = 20)
            val result = withTimeout(30_000) { copier.copy(CopySpec(me, listOf(a, b), CopyTargets(authored = setOf(c, d))), States(), progress) }
            assertTrue(result.complete, result.toString())
            assertEquals(ids(notes), targets.getValue(d).holds)
            assertEquals(ids(notes), targets.getValue(c).holds, "what b owed it")
            assertTrue(askedOfD.size < 80, "d is not sent them twice: ${askedOfD.size}")
        }

    /**
     * Sources that overlap in every way, targets that stop answering at any point, and a copy that is
     * continued until it is through: whatever the order, each target must end up with everything.
     */
    @Test
    fun nothingIsLostWhateverStopsWhen() =
        runBlocking {
            repeat(6) { seed ->
                val random = Random(seed)
                val notes = mine(150)
                val tagged = mentions(120)
                // Each run on relays of its own.
                val sources = List(4) { relayUrl(8600 + seed * 10 + it) }
                val onSome = HashSet<Event>()
                sources.forEach { source ->
                    val held = (notes + tagged).filter { random.nextInt(100) < 45 }
                    onSome += held
                    rig.seed(source, held)
                }
                val targets = mapOf(c to Target(), d to Target(), e to Target())
                val spec = CopySpec(me, sources, CopyTargets(authored = setOf(c, d), mentions = setOf(d, e)))
                var positions = emptyMap<CopyLane, Long>()
                var runs = 0
                while (true) {
                    targets.values.forEach { it.answersLeft.set(if (runs < 4) random.nextInt(140) else Int.MAX_VALUE) }
                    val progress = CopyProgress(positions)
                    val result = withTimeout(60_000) { copier(targets, pageSize = 20, silenceMs = 400).copy(spec, States(), progress) }
                    positions = progress.positions()
                    if (result.complete) break
                    assertTrue(++runs < 6, "seed $seed never got through: $result")
                }
                val authored = ids(onSome.filter { it.pubKey == me })
                val mentioning = ids(onSome.filter { it.pubKey != me })
                assertEquals(authored, targets.getValue(c).holds, "seed $seed")
                assertEquals(authored + mentioning, targets.getValue(d).holds, "seed $seed")
                assertEquals(mentioning, targets.getValue(e).holds, "seed $seed")
            }
        }

    private fun eventSync(targets: Map<NormalizedRelayUrl, Target>) =
        EventSync(
            accountPubKey = me,
            relayDb = { listOf(a) },
            outboxTargets = { targets.keys },
            inboxTargets = { emptySet() },
            dmTargets = { emptySet() },
            clientBuilder = { clientWith(targets) },
            scope = rig.scope,
            checkpoints = FileCopyCheckpoints.ofAccount(folder.toOkioPath(), me),
            copier = copier(targets),
        )

    @Test
    fun aStoppedSyncGoesOnAfterTheAppWasClosed() =
        runBlocking {
            val notes = mine(1_000)
            rig.seed(a, notes)
            val target = Target().also { it.delayMs = 2 }

            val sync = eventSync(mapOf(c to target))
            sync.start()
            withTimeoutOrNull(20_000) { while (target.holds.size < 400) delay(10) }
            assertIs<EventSync.SyncState.Running>(sync.syncState.value, "with ${target.holds.size} answered")
            sync.cancel()
            val stopped = assertIs<EventSync.SyncState.Done>(withTimeout(10_000) { sync.syncState.first { it is EventSync.SyncState.Done } })
            assertTrue(stopped.interrupted)
            assertFalse(stopped.isComplete)
            assertNotNull(sync.checkpoint.value)
            // How far the first session got depends on how fast the machine is: a slow runner
            // lets pages in between the 400th answer and the cancel. Bound the second session
            // by what the first one left, not by a fixed count.
            val missing = notes.size - target.holds.size

            // Another session: only the file is left.
            target.delayMs = 0
            val later = eventSync(mapOf(c to target))
            assertNull(later.checkpoint.value)
            assertNotNull(later.loadCheckpoint())
            later.resume()
            val done = assertIs<EventSync.SyncState.Done>(withTimeout(30_000) { later.syncState.first { it is EventSync.SyncState.Done } })
            assertTrue(done.isComplete, done.toString())
            assertEquals(ids(notes), target.holds)
            assertTrue(
                done.totalEventsReceived in missing..notes.size - 100,
                "read on from where it was: ${done.totalEventsReceived} with $missing missing",
            )
            assertNull(later.checkpoint.value)
            assertNull(eventSync(mapOf(c to target)).loadCheckpoint(), "nothing is left to continue")
        }

    @Test
    fun aSecondPressOfStartRunsNoSecondSync() =
        runBlocking {
            rig.seed(a, mine(300))
            val target = Target()
            val clients = AtomicInteger()
            val sync =
                EventSync(
                    accountPubKey = me,
                    relayDb = { listOf(a) },
                    outboxTargets = { setOf(c) },
                    inboxTargets = { emptySet() },
                    dmTargets = { emptySet() },
                    clientBuilder = { clientWith(mapOf(c to target)) },
                    scope = rig.scope,
                    copier =
                        EventCopier({
                            clients.incrementAndGet()
                            clientWith(mapOf(c to target))
                        }),
                )
            repeat(5) { sync.start() }
            withTimeout(30_000) { sync.syncState.first { it is EventSync.SyncState.Done } }
            delay(500)
            assertEquals(2, clients.get(), "one to read and one to write")

            // Over, it can be started again.
            sync.start()
            withTimeout(30_000) { while (clients.get() < 4) delay(10) }
        }

    /** It used to show as running for good when the stop came while it wrote its first checkpoint. */
    @Test
    fun aSyncStoppedAsSoonAsItRunsIsStopped() =
        runBlocking {
            rig.seed(a, mine(50))
            repeat(30) {
                // Slow, or it can be over before it is seen running.
                val target = Target().also { it.delayMs = 50 }
                val sync = eventSync(mapOf(c to target))
                sync.start()
                withTimeout(5_000) { sync.syncState.first { it is EventSync.SyncState.Running } }
                sync.cancel()
                val done = withTimeoutOrNull(5_000) { sync.syncState.first { it is EventSync.SyncState.Done } }
                assertNotNull(done, "run $it still shows as running")
            }
        }

    @Test
    fun aRefusalIsReportedInTheRelaysOwnWords() =
        runBlocking {
            val notes = mine(40)
            rig.seed(a, notes)
            val unwanted = notes.take(25).mapTo(HashSet()) { it.id }
            val paid = Target().also { target -> target.refusal = { if (it in unwanted) "restricted: pay to post $it" else "blocked: no thanks" } }
            val open = Target()
            val sync = eventSync(mapOf(c to paid, d to open))
            sync.start()
            val done = assertIs<EventSync.SyncState.Done>(withTimeout(30_000) { sync.syncState.first { it is EventSync.SyncState.Done } })
            assertTrue(done.isComplete, "a refusal is an answer: $done")
            val targets = sync.liveActivity.value.outboxTargets
            assertEquals(CopyRefusals(40, mapOf("restricted: pay to post …" to 25, "blocked: no thanks" to 15)), targets.getValue(c).refusals.value)
            assertEquals(CopyRefusals(), targets.getValue(d).refusals.value)
        }

    @Test
    fun aSourceThatEndsTheRequestIsReportedInItsOwnWords() =
        runBlocking {
            rig.seed(a, mine(30))
            val target = Target()

            fun client(): INostrClient =
                NostrClient(
                    object : WebsocketBuilder {
                        override fun build(
                            url: NormalizedRelayUrl,
                            out: WebSocketListener,
                        ): WebSocket {
                            if (url == c) return target.socket(out)
                            val real = rig.router.build(url, out)
                            return object : WebSocket by real {
                                override fun send(msg: String): Boolean {
                                    val sub = REQ_ID.find(msg)?.groupValues?.get(1) ?: return real.send(msg)
                                    rig.scope.launch { out.onMessage("[\"CLOSED\",\"$sub\",\"blocked: members only\"]") }
                                    return true
                                }
                            }
                        }
                    },
                    rig.scope,
                )
            val sync =
                EventSync(
                    accountPubKey = me,
                    relayDb = { listOf(a) },
                    outboxTargets = { setOf(c) },
                    inboxTargets = { emptySet() },
                    dmTargets = { emptySet() },
                    clientBuilder = ::client,
                    scope = rig.scope,
                    copier = EventCopier(::client, relayTimeoutMs = 1_000, negentropyIdleMs = 1_000),
                )
            sync.start()
            withTimeout(30_000) { sync.syncState.first { it is EventSync.SyncState.Done } }
            val source =
                sync.liveActivity.value.completedRelays
                    .getValue(a)
            val status = assertIs<EventSync.LiveSyncActivity.ConnectionStatus.Stopped>(source.status.value)
            assertEquals(EventSync.LiveSyncActivity.ConnectionStatus.Stopped.Why.CLOSED, status.why)
            assertEquals("blocked: members only", status.msg)
        }

    /** The relays of the rig and [targets], with [source] answering its REQs through [onReq] while that returns true. */
    private fun clientWith(
        targets: Map<NormalizedRelayUrl, Target>,
        source: NormalizedRelayUrl,
        onReq: (sub: String, out: WebSocketListener) -> Boolean,
    ): INostrClient =
        NostrClient(
            object : WebsocketBuilder {
                override fun build(
                    url: NormalizedRelayUrl,
                    out: WebSocketListener,
                ): WebSocket {
                    targets[url]?.let { return it.socket(out) }
                    val real = rig.router.build(url, out)
                    if (url != source) return real
                    return object : WebSocket by real {
                        override fun send(msg: String): Boolean {
                            val sub = REQ_ID.find(msg)?.groupValues?.get(1) ?: return real.send(msg)
                            return onReq(sub, out) || real.send(msg)
                        }
                    }
                }
            },
            rig.scope,
        )

    /** A rate limit without a back-off is final for the client, and used to count as a verdict on the event. */
    @Test
    fun aRateLimitIsNoVerdictOnTheEvents() =
        runBlocking {
            val notes = mine(200)
            rig.seed(a, notes)
            // 30 at a time, much less than a page, and never the ones that were sent first.
            val allowed = AtomicInteger(30)
            val target = Target().also { it.refusal = { if (allowed.getAndDecrement() > 0) null else "rate-limited: slow down" } }
            val askedOfGood = Collections.synchronizedList(mutableListOf<HexKey>())
            val good = Target()
            val refill =
                rig.scope.launch {
                    while (true) {
                        delay(300)
                        allowed.set(30)
                    }
                }
            val copier = EventCopier({ recording(clientWith(mapOf(c to target, d to good)), d, askedOfGood) }, relayTimeoutMs = 1_000, pageSize = 100, putOffPauseMs = 50)
            val spec = CopySpec(me, listOf(a), CopyTargets(authored = setOf(c, d)))
            val all = withTimeout(60_000) { copier.copy(spec, States()) }
            refill.cancel()
            assertTrue(all.complete, all.toString())
            assertEquals(0, all.refused)
            assertEquals(ids(notes), target.holds)
            assertEquals(ids(notes), good.holds)
            assertEquals(notes.size, askedOfGood.size, "the other one is asked once for each")

            // One that never takes any is named in the end.
            allowed.set(0)
            target.holds.clear()
            val none = withTimeout(60_000) { EventCopier({ clientWith(mapOf(c to target)) }, relayTimeoutMs = 1_000, putOffPauseMs = 20).copy(spec.copy(targets = CopyTargets(authored = setOf(c))), States()) }
            assertEquals(setOf(c), none.missedTargets)
            assertEquals(0, none.refused)
        }

    /** What a lost network does: every dial fails while no other relay says anything. */
    @Test
    fun aSourceThatFailedWhileNoneAnsweredIsTriedAgain() =
        runBlocking {
            val notes = mine(40)
            rig.seed(a, notes.take(20))
            rig.seed(b, notes.drop(20))
            // They take up every other place, so that b's turn comes after a is through.
            val hanging = List(EventCopier.MAX_CONCURRENT_RELAYS - 1) { relayUrl(8700 + it).also { url -> rig.modes[url] = RelayMode.HANGING } }
            rig.modes[b] = RelayMode.DEAD
            val target = Target()
            val states =
                object : CopyObserver {
                    override fun onSourceError(
                        relay: NormalizedRelayUrl,
                        message: String,
                    ) {
                        if (relay == b) rig.modes[b] = RelayMode.UP
                    }
                }
            val spec = CopySpec(me, listOf(a) + hanging + b, CopyTargets(authored = setOf(c)))
            val result = withTimeout(60_000) { copier(mapOf(c to target)).copy(spec, states) }
            assertEquals(ids(notes), target.holds)
            assertTrue(result.complete, result.toString())
        }

    @Test
    fun aSourceThatWorkedForOthersAndIsGoneInTheNextPassIsNamed() =
        runBlocking {
            rig.seed(a, mine(60))
            val good = Target()
            val quiet = Target().also { it.answersLeft.set(0) }
            val states =
                object : CopyObserver {
                    override fun onCatchUp(
                        targets: Set<NormalizedRelayUrl>,
                        sources: Int,
                    ) {
                        quiet.answersLeft.set(Int.MAX_VALUE)
                        rig.modes[a] = RelayMode.DEAD
                    }
                }
            val result = withTimeout(60_000) { copier(mapOf(c to good, d to quiet)).copy(CopySpec(me, listOf(a), CopyTargets(authored = setOf(c, d))), states) }
            assertEquals(60, good.holds.size)
            assertEquals(setOf(a), result.unfinishedSources, result.toString())
        }

    @Test
    fun aSourceThatEndsTheRequestOnceInALaterPassIsReadOn() =
        runBlocking {
            val notes = mine(60)
            rig.seed(a, notes)
            val quiet = Target().also { it.answersLeft.set(0) }
            val targets = mapOf(c to Target(), d to quiet)
            val turnDown = AtomicInteger()
            val states =
                object : CopyObserver {
                    override fun onCatchUp(
                        targets: Set<NormalizedRelayUrl>,
                        sources: Int,
                    ) {
                        if (quiet.answersLeft.getAndSet(Int.MAX_VALUE) <= 0) turnDown.set(1)
                    }
                }

            fun client() =
                clientWith(targets, a) { sub, out ->
                    if (turnDown.getAndDecrement() <= 0) return@clientWith false
                    rig.scope.launch { out.onMessage("[\"CLOSED\",\"$sub\",\"error: busy\"]") }
                    true
                }
            val result =
                withTimeout(60_000) {
                    EventCopier(::client, relayTimeoutMs = 1_000, pageSize = 100).copy(CopySpec(me, listOf(a), CopyTargets(authored = setOf(c, d))), states)
                }
            assertTrue(result.complete, result.toString())
            assertEquals(ids(notes), quiet.holds)
        }

    @Test
    fun withoutANetworkTheSyncSaysSoAndKeepsTheOneToContinue() =
        runBlocking {
            rig.seed(a, mine(400))
            val target = Target().also { it.delayMs = 3 }
            val sync = eventSync(mapOf(c to target))
            sync.start()
            withTimeout(20_000) { while (target.holds.size < 250) delay(10) }
            sync.stop()
            assertFalse(sync.isUnderWay)
            val half = assertNotNull(sync.checkpoint.value)
            assertTrue(half.positions.isNotEmpty())

            rig.modes[a] = RelayMode.DEAD
            assertTrue(sync.start(SyncDates.Last(7)), "stopped, another one can start right away")
            // Not by way of Running: with nothing to reach it can be over before it is seen.
            val done = assertIs<EventSync.SyncState.Done>(withTimeout(20_000) { sync.syncState.first { it is EventSync.SyncState.Done && it.isOffline } })
            assertFalse(done.isComplete)
            assertEquals(half, sync.checkpoint.value)
            assertEquals(half, eventSync(emptyMap()).loadCheckpoint())
        }

    @Test
    fun aSyncThatRunsOutOfMemoryDoesNotStayRunning() =
        runBlocking<Unit> {
            val seen = AtomicReference<Throwable>()
            val sync =
                EventSync(
                    accountPubKey = me,
                    relayDb = { listOf(a) },
                    outboxTargets = { setOf(c) },
                    inboxTargets = { emptySet() },
                    dmTargets = { emptySet() },
                    clientBuilder = { throw OutOfMemoryError("test") },
                    scope = CoroutineScope(SupervisorJob() + CoroutineExceptionHandler { _, e -> seen.set(e) }),
                )
            sync.start()
            withTimeout(5_000) { sync.syncState.first { it is EventSync.SyncState.Error } }
            withTimeout(5_000) { while (seen.get() == null) delay(10) }
            assertIs<OutOfMemoryError>(seen.get(), "it is not hidden")
        }

    private companion object {
        val REQ_ID = Regex("^\\[\"(?:REQ|NEG-OPEN)\",\"([^\"]+)\"")
        val EVENT_ID = Regex("\"id\":\"([0-9a-f]{64})\"")
    }
}
