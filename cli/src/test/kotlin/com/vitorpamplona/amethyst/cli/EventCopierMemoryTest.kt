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

import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyObserver
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyResult
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopySpec
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyTargets
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What a copy keeps in memory when the user has far more events than fit in it: the events waiting
 * for a target's answer stay within a window, whatever the target does, and a source is read in
 * bounded pages. Relay Sync used to read as fast as the sources sent and ran phones out of memory.
 */
class EventCopierMemoryTest {
    private val rig = RelayRig()
    private val subject = TestSubject(rig)
    private val me get() = subject.pubKey
    private val now = TimeUtils.now()
    private val other = NostrSignerInternal(KeyPair())

    private val a = relayUrl(8401)
    private val b = relayUrl(8402)
    private val c = relayUrl(8403)
    private val d = relayUrl(8404)

    @AfterTest
    fun teardown() = rig.close()

    private suspend fun mine(count: Int): List<Event> = (0 until count).map { subject.note("mine $it", now - 60 - it) }

    private suspend fun mentions(count: Int): List<Event> = (0 until count).map { n -> other.sign(eventTemplate<Event>(1, "hey $n", now - 30 - n) { add(PTag.assemble(me, null)) }) }

    /** A write-only relay that answers each EVENT after [answerDelayMs], or never when null. */
    private inner class SlowTarget(
        private val answerDelayMs: Long?,
    ) {
        val received = AtomicInteger()
        val waiting = AtomicInteger()
        val mostWaiting = AtomicInteger()

        fun socket(out: WebSocketListener): WebSocket =
            object : WebSocket {
                private val inbox = Channel<String>(Channel.UNLIMITED)

                override fun needsReconnect() = false

                override fun connect() {
                    rig.scope.launch {
                        out.onOpen(1, false)
                        for (msg in inbox) {
                            val id = EVENT_ID.find(msg)?.groupValues?.get(1) ?: continue
                            if (answerDelayMs == null) continue
                            delay(answerDelayMs)
                            waiting.decrementAndGet()
                            out.onMessage("[\"OK\",\"$id\",true,\"\"]")
                        }
                    }
                }

                override fun disconnect() {
                    inbox.close()
                }

                override fun send(msg: String): Boolean {
                    if (msg.startsWith("[\"EVENT\"")) {
                        received.incrementAndGet()
                        val nowWaiting = waiting.incrementAndGet()
                        mostWaiting.accumulateAndGet(nowWaiting, ::maxOf)
                    }
                    return inbox.trySend(msg).isSuccess
                }
            }
    }

    private fun clientWith(targets: Map<NormalizedRelayUrl, SlowTarget>): INostrClient {
        val builder =
            object : WebsocketBuilder {
                override fun build(
                    url: NormalizedRelayUrl,
                    out: WebSocketListener,
                ): WebSocket = targets[url]?.socket(out) ?: rig.router.build(url, out)
            }
        return NostrClient(builder, rig.scope)
    }

    private suspend fun copy(
        spec: CopySpec,
        client: () -> INostrClient,
    ): CopyResult = withTimeout(50_000) { fastCopier(client).copy(spec, object : CopyObserver {}) }

    @Test
    fun aSlowTargetHoldsTheSourcesBackInsteadOfFillingMemory() =
        runBlocking {
            val notes = mine(3_000)
            rig.seed(a, notes)
            listOf(false, true).forEach { negentropy ->
                val slow = SlowTarget(answerDelayMs = 1)
                val spec = CopySpec(me, listOf(a), CopyTargets(authored = setOf(c)), useNegentropy = negentropy)
                val result = copy(spec) { clientWith(mapOf(c to slow)) }

                assertEquals(notes.size, result.found, "negentropy=$negentropy")
                assertEquals(notes.size, result.copied, "negentropy=$negentropy")
                assertTrue(slow.mostWaiting.get() <= MAX_WAITING, "${slow.mostWaiting} events waited for an answer at once, negentropy=$negentropy")
            }
        }

    @Test
    fun aTargetThatNeverAnswersDoesNotStopTheOthers() =
        runBlocking {
            val notes = mine(2_000)
            rig.seed(a, notes)
            val silent = SlowTarget(answerDelayMs = null)
            val spec = CopySpec(me, listOf(a), CopyTargets(authored = setOf(c, d)))
            val result = copy(spec) { clientWith(mapOf(c to silent)) }

            assertEquals(notes.size, result.found)
            assertEquals(notes.size, result.copied, "all of them on the relay that answers")
            assertEquals(notes.size, rig.count(d, Filter(authors = listOf(me))))
            assertEquals(setOf(c), result.missedTargets)
            // One window of events when it goes quiet, and one more when it is tried again at the end.
            assertTrue(silent.received.get() <= 2 * MAX_WAITING, "${silent.received} events went to a relay that answers nothing")
        }

    /** Its answers must not queue behind the events it is sending us, or the two wait on each other. */
    @Test
    fun relaysThatAreBothSourceAndTargetCopyIntoEachOther() =
        runBlocking {
            val notes = mine(1_500)
            val toMe = mentions(1_500)
            rig.seed(a, notes)
            rig.seed(b, toMe)
            val spec = CopySpec(me, listOf(a, b), CopyTargets(authored = setOf(b), mentions = setOf(a)))
            val result = copy(spec) { rig.client() }

            assertEquals(notes.size + toMe.size, result.copied)
            assertEquals(notes.size, rig.count(b, Filter(authors = listOf(me))))
            assertEquals(toMe.size, rig.count(a, Filter(tags = mapOf("p" to listOf(me)))))
        }

    @Test
    fun everyPageOfASourceIsAskedWithALimit() =
        runBlocking {
            val notes = mine(1_000)
            rig.seed(a, notes)
            val asked = ConcurrentLinkedQueue<Filter>()
            val spy =
                object : RelayConnectionListener {
                    override fun onSent(
                        relay: IRelayClient,
                        cmdStr: String,
                        cmd: Command,
                        success: Boolean,
                    ) {
                        if (cmd is ReqCmd && relay.url == a) asked.addAll(cmd.filters)
                    }
                }
            val spec = CopySpec(me, listOf(a), CopyTargets(authored = setOf(c)))
            val result = copy(spec) { rig.client().apply { addConnectionListener(spy) } }

            assertEquals(notes.size, result.copied)
            assertTrue(asked.isNotEmpty())
            assertTrue(asked.all { (it.limit ?: Int.MAX_VALUE) <= MAX_PAGE }, asked.map { it.limit }.toString())
        }

    /** The last answers arrive after the source was read to the end, and still count for it. */
    @Test
    fun theSourceIsCreditedForAnswersThatArriveAfterItFinished() =
        runBlocking {
            val notes = mine(300)
            rig.seed(a, notes)
            val slow = SlowTarget(answerDelayMs = 5)
            val sync =
                EventSync(
                    accountPubKey = me,
                    relayDb = { listOf(a) },
                    outboxTargets = { setOf(c) },
                    inboxTargets = { emptySet() },
                    dmTargets = { emptySet() },
                    clientBuilder = { clientWith(mapOf(c to slow)) },
                    scope = rig.scope,
                )
            withTimeout(50_000) { sync.runSync() }

            println("target got ${slow.received} EVENT messages for ${notes.size} events")
            val activity = sync.liveActivity.value
            assertEquals(notes.size, activity.outboxTargets[c]?.eventsAccepted?.value)
            assertEquals(notes.size, activity.completedRelays[a]?.eventsAccepted?.value)
        }

    private companion object {
        val EVENT_ID = Regex("\"id\":\"([0-9a-f]{64})\"")

        /** Ceilings, not the engine's exact window and page: small enough for a phone. */
        const val MAX_WAITING = 1_000
        const val MAX_PAGE = 500
    }
}
