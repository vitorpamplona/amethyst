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

import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckup
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyCategory
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyObserver
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyOutcome
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopySpec
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyTargets
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventCopier
import com.vitorpamplona.amethyst.commons.relays.move.MoveFailure
import com.vitorpamplona.amethyst.commons.relays.move.MoveStep
import com.vitorpamplona.amethyst.commons.relays.move.RelayMove
import com.vitorpamplona.amethyst.commons.relays.move.RelayMoveHost
import com.vitorpamplona.amethyst.commons.relays.move.RelayMoveState
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageRelayListEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/**
 * Relay Move end to end against in-process geode relays, with the real copy engine and the real
 * Checkup as its preflight and verify: the user's events go from the old relay (and the others
 * that hold them) to the new one, the new one is checked again, and the lists switch. Also the
 * copy engine on its own: duplicates, a target that refuses, a source that is down, cancelling.
 */
class RelayMoveLiveTest {
    private val rig = RelayRig()
    private val subject = TestSubject(rig)
    private val me get() = subject.pubKey
    private val now = TimeUtils.now()
    private val other = NostrSignerInternal(KeyPair())

    private val a = relayUrl(8301)
    private val b = relayUrl(8302)
    private val c = relayUrl(8303)
    private val d = relayUrl(8304)

    @AfterTest
    fun teardown() = rig.close()

    private suspend fun mine(
        count: Int,
        from: Int = 0,
    ): List<Event> = (from until from + count).map { subject.note("mine $it", now - 60 - it * 10L) }

    private suspend fun mention(n: Int): Event = other.sign(eventTemplate<Event>(1, "hey $n", now - 30 - n) { add(PTag.assemble(me, null)) })

    private inner class Host(
        val lists: MutableMap<RelayRole, List<NormalizedRelayUrl>>,
        val known: List<NormalizedRelayUrl> = emptyList(),
    ) : RelayMoveHost {
        val replaced = Collections.synchronizedList(mutableListOf<Triple<RelayRole, NormalizedRelayUrl, NormalizedRelayUrl?>>())
        override val pubKey: String get() = me
        override val scope: CoroutineScope = rig.scope
        override val copier = EventCopier({ rig.client() })

        override fun relaysIn(role: RelayRole) = lists[role].orEmpty()

        override fun knownRelays() = known

        override suspend fun replaceRelay(
            role: RelayRole,
            relay: NormalizedRelayUrl,
            replacing: NormalizedRelayUrl?,
        ): Boolean {
            replaced += Triple(role, relay, replacing)
            val current = lists[role].orEmpty()
            lists[role] =
                when {
                    replacing != null && replacing in current -> current.map { if (it == replacing) relay else it }.distinct()
                    relay in current -> current
                    else -> current + relay
                }
            // The Checkup reads the same lists.
            subject.lists[role] = lists.getValue(role)
            return true
        }
    }

    /** The account's lists, shared by the Move host and the Checkup subject. */
    private fun host(
        lists: Map<RelayRole, List<NormalizedRelayUrl>>,
        known: List<NormalizedRelayUrl> = emptyList(),
    ): Host {
        subject.lists.putAll(lists)
        return Host(lists.toMutableMap(), known)
    }

    private suspend fun RelayMove.await(
        timeoutMs: Long = 120_000,
        predicate: (RelayMoveState) -> Boolean,
    ): RelayMoveState = withTimeout(timeoutMs) { state.first(predicate) }

    private fun checker() = RelayCheckup(subject, rig.scope)

    @Test
    fun movingOutboxAndInboxCopiesBothVerifiesTheNewRelayAndRemovesTheOld() =
        runBlocking {
            val notes = mine(5)
            val mentions = listOf(mention(1), mention(2))
            val noise = other.sign(eventTemplate<Event>(1, "unrelated", now - 10))
            rig.seed(a, notes.take(4) + mentions + noise)
            rig.seed(b, notes.drop(2))
            val host = host(mapOf(RelayRole.OUTBOX to listOf(a, b), RelayRole.INBOX to listOf(a)))
            val move = RelayMove(host, checker())

            move.plan(from = a, to = c, roles = setOf(RelayRole.OUTBOX, RelayRole.INBOX))
            val planned = move.await { !it.checking }
            assertTrue(planned.canStartCopy, planned.toString())
            assertNull(
                planned.preflight
                    ?.perRole
                    ?.get(RelayRole.OUTBOX)
                    ?.holds,
                "the preflight leaves counting what c lacks to the copy",
            )
            assertEquals(listOf(a, b), planned.sources.map { it.relay })

            move.startCopy()
            val switch = move.await { it.step == MoveStep.SWITCH }
            assertEquals(notes.size, rig.awaitCount(c, Filter(authors = listOf(me)), notes.size))
            assertEquals(mentions.size, rig.count(c, Filter(tags = mapOf("p" to listOf(me)))))
            assertEquals(0, rig.count(c, Filter(ids = listOf(noise.id))), "nothing that is not the user's")
            assertEquals(notes.size + mentions.size, switch.copied)
            assertEquals(notes.size + mentions.size, switch.total)
            assertTrue(switch.sources.all { it.status == CheckStatus.GOOD }, switch.sources.toString())
            assertEquals(switch.copied, switch.sources.sumOf { it.newEvents })
            // The verify ran the checks again on c: now it holds what a and b hold.
            val verify = assertNotNull(switch.verify)
            assertEquals(c, verify.relay)
            assertEquals(notes.size, verify.perRole[RelayRole.OUTBOX]?.holds?.found, verify.toString())

            assertTrue(move.switch(removeOld = true))
            assertEquals(listOf(c, b), host.lists[RelayRole.OUTBOX])
            assertEquals(listOf(c), host.lists[RelayRole.INBOX])
            assertEquals(MoveStep.DONE, move.state.value.step)
        }

    @Test
    fun keepingTheOldRelayAddsTheNewOneAndRemovesNothing() =
        runBlocking {
            rig.seed(a, mine(3))
            val host = host(mapOf(RelayRole.OUTBOX to listOf(a)))
            val move = RelayMove(host, checker())
            move.plan(from = a, to = c, roles = setOf(RelayRole.OUTBOX))
            move.await { !it.checking }
            move.startCopy()
            move.await { it.step == MoveStep.SWITCH }
            assertTrue(move.switch(removeOld = false))
            assertEquals(listOf(Triple(RelayRole.OUTBOX, c, null)), host.replaced.toList())
            assertEquals(listOf(a, c), host.lists[RelayRole.OUTBOX])
        }

    @Test
    fun aSourceThatIsDownIsMarkedAndTheOthersStillFillTheNewRelay() =
        runBlocking {
            val notes = mine(4)
            rig.seed(a, notes)
            rig.modes[b] = RelayMode.DEAD
            val host = host(mapOf(RelayRole.OUTBOX to listOf(a, b)))
            val move = RelayMove(host, checker())
            move.plan(from = a, to = c, roles = setOf(RelayRole.OUTBOX))
            move.await { !it.checking }
            move.startCopy()
            val switch = move.await { it.step == MoveStep.SWITCH }
            assertEquals(notes.size, rig.awaitCount(c, Filter(authors = listOf(me)), notes.size))
            val bySource = switch.sources.associateBy { it.relay }
            assertEquals(CheckStatus.GOOD, bySource.getValue(a).status)
            assertEquals(CheckStatus.BAD, bySource.getValue(b).status)
            assertEquals(listOf(a, b), switch.sources.map { it.relay }, "finished before failed")
        }

    @Test
    fun aDestinationThatRefusesTheEventsCountsThemAsRefused() =
        runBlocking {
            val notes = mine(3)
            rig.seed(a, notes)
            // Takes the Checkup's ephemeral probes, refuses notes.
            rig.policy(c) { RefuseWrites("blocked: notes are not accepted here", kinds = setOf(1)) }
            val host = host(mapOf(RelayRole.OUTBOX to listOf(a)))
            val move = RelayMove(host, checker())
            move.plan(from = a, to = c, roles = setOf(RelayRole.OUTBOX))
            move.await { !it.checking }
            move.startCopy()
            val switch = move.await { it.step == MoveStep.SWITCH }
            assertEquals(notes.size, switch.refused)
            assertEquals(0, switch.copied)
            assertEquals(0, rig.count(c, Filter(authors = listOf(me))))
            assertEquals(
                RelayVerdict.MISSING_DATA,
                switch.verify
                    ?.perRole
                    ?.get(RelayRole.OUTBOX)
                    ?.verdict,
                "the verify shows c still lacks them",
            )
        }

    @Test
    fun thePreflightStopsAMoveToAReadOnlyOrDeadRelay() =
        runBlocking {
            rig.seed(a, mine(2))
            rig.policy(c) { RefuseWrites("blocked: read-only relay") }
            rig.modes[d] = RelayMode.DEAD
            val host = host(mapOf(RelayRole.OUTBOX to listOf(a)))
            val move = RelayMove(host, checker())

            move.plan(from = a, to = c, roles = setOf(RelayRole.OUTBOX))
            assertEquals(MoveFailure.DESTINATION_REFUSES_WRITES, move.await { !it.checking }.failure)
            move.startCopy()
            delay(500)
            assertEquals(MoveStep.PREFLIGHT, move.state.value.step)

            move.plan(from = a, to = d, roles = setOf(RelayRole.OUTBOX))
            assertEquals(MoveFailure.DESTINATION_OFFLINE, move.await { !it.checking }.failure)
            assertEquals(0, rig.count(c, Filter(authors = listOf(me))))
        }

    @Test
    fun stoppingAMidwayCopyPausesItAndResumingFinishesIt() =
        runBlocking {
            val onA = mine(3)
            val onB = mine(3, from = 10)
            rig.seed(a, onA)
            rig.seed(b, onB)
            // b hangs: the copy cannot finish while it does.
            rig.modes[b] = RelayMode.HANGING
            val host = host(mapOf(RelayRole.OUTBOX to listOf(a, b)))
            val checker = checker()
            val move = RelayMove(host, checker)
            move.plan(from = a, to = c, roles = setOf(RelayRole.OUTBOX))
            move.await { !it.checking }
            move.startCopy()
            assertEquals(onA.size, rig.awaitCount(c, Filter(authors = listOf(me)), onA.size))
            val running = move.await { it.copied == onA.size }
            assertEquals(MoveStep.COPYING, running.step)

            move.stop()
            val paused = move.state.value
            assertTrue(paused.paused)
            delay(2_000)
            assertEquals(MoveStep.COPYING, move.state.value.step, "no verify after a pause")
            assertTrue(move.state.value.paused)

            rig.modes[b] = RelayMode.UP
            move.startCopy()
            val switch = move.await { it.step == MoveStep.SWITCH }
            assertFalse(switch.paused)
            assertEquals(onA.size + onB.size, rig.awaitCount(c, Filter(authors = listOf(me)), onA.size + onB.size))
            assertEquals(onB.size, switch.copied, "the resumed copy sends only what c lacks")
            assertEquals(onA.size, switch.alreadyThere)
        }

    @Test
    fun aKeyPackageMoveCopiesOnlyKeyPackagesAndTheirList() =
        runBlocking {
            val notes = mine(2)
            val keyPackage = subject.note("kp", now - 50, KeyPackageEvent.KIND, arrayOf(arrayOf("d", "slot")))
            val kpList = subject.note("", now - 40, KeyPackageRelayListEvent.KIND)
            rig.seed(a, notes + keyPackage + kpList)
            val host = host(mapOf(RelayRole.KEY_PACKAGE to listOf(a)))
            val move = RelayMove(host, checker())
            move.plan(from = a, to = c, roles = setOf(RelayRole.KEY_PACKAGE))
            move.await { !it.checking }
            move.startCopy()
            move.await { it.step == MoveStep.SWITCH }
            assertEquals(2, rig.awaitCount(c, Filter(authors = listOf(me)), 2))
            assertEquals(1, rig.count(c, Filter(kinds = listOf(KeyPackageEvent.KIND))))
            assertEquals(1, rig.count(c, Filter(kinds = listOf(KeyPackageRelayListEvent.KIND))))
            assertEquals(0, rig.count(c, Filter(kinds = listOf(1))))
        }

    // --- The copy engine on its own ---

    private class Log : CopyObserver {
        val errors = ConcurrentHashMap<NormalizedRelayUrl, String>()
        val firstFinds = AtomicInteger()
        val repeatFinds = AtomicInteger()
        val outcomes = ConcurrentHashMap<Pair<HexKey, NormalizedRelayUrl>, CopyOutcome>()
        val answeredTwice = AtomicInteger()
        val completed = Collections.synchronizedSet(mutableSetOf<NormalizedRelayUrl>())

        override fun onSourceError(
            relay: NormalizedRelayUrl,
            message: String,
        ) {
            errors[relay] = message
        }

        override fun onSourceComplete(relay: NormalizedRelayUrl) {
            completed += relay
        }

        override fun onEventFound(
            event: Event,
            source: NormalizedRelayUrl,
            categories: Set<CopyCategory>,
            isNew: Boolean,
        ) {
            if (isNew) firstFinds.incrementAndGet() else repeatFinds.incrementAndGet()
        }

        override fun onTargetResult(
            eventId: HexKey,
            target: NormalizedRelayUrl,
            outcome: CopyOutcome,
            source: NormalizedRelayUrl?,
        ) {
            if (outcomes.put(eventId to target, outcome) != null) answeredTwice.incrementAndGet()
        }
    }

    private fun spec(
        sources: List<NormalizedRelayUrl>,
        targets: Set<NormalizedRelayUrl>,
        negentropy: Boolean,
    ) = CopySpec(pubKey = me, sources = sources, targets = CopyTargets(authored = targets), useNegentropy = negentropy)

    @Test
    fun anEventTwoSourcesServeIsFoundOnceAndSentOnce() =
        runBlocking {
            val notes = mine(4)
            rig.seed(a, notes)
            rig.seed(b, notes)
            listOf(false, true).forEach { negentropy ->
                val target = if (negentropy) d else c
                val log = Log()
                val result = withTimeout(120_000) { EventCopier({ rig.client() }).copy(spec(listOf(a, b), setOf(target), negentropy), log) }
                assertEquals(notes.size, result.found, "negentropy=$negentropy")
                assertEquals(notes.size, result.copied, "negentropy=$negentropy")
                assertEquals(notes.size, result.sent, "each event sent once, negentropy=$negentropy")
                assertEquals(0, log.answeredTwice.get())
                assertEquals(notes.size, rig.awaitCount(target, Filter(authors = listOf(me)), notes.size))
                if (!negentropy) assertEquals(notes.size, log.repeatFinds.get(), "the second source's copies are seen, not resent")
            }
        }

    /**
     * Hands each OK to the connection listeners well after [inner] cleared the event from its
     * outbox. The client always does the two in that order; a busy machine widens the gap.
     */
    private class LateOkClient(
        private val inner: INostrClient,
    ) : INostrClient by inner {
        private val late = ConcurrentHashMap<RelayConnectionListener, RelayConnectionListener>()

        override fun addConnectionListener(listener: RelayConnectionListener) {
            val delayed =
                object : RelayConnectionListener by listener {
                    override suspend fun onIncomingMessage(
                        relay: IRelayClient,
                        msgStr: String,
                        msg: Message,
                    ) {
                        if (msg is OkMessage) delay(300)
                        listener.onIncomingMessage(relay, msgStr, msg)
                    }
                }
            late[listener] = delayed
            inner.addConnectionListener(delayed)
        }

        override fun removeConnectionListener(listener: RelayConnectionListener) {
            late.remove(listener)?.let { inner.removeConnectionListener(it) }
        }
    }

    @Test
    fun theLastAnswersAreCountedEvenWhenTheOutboxEmptiesFirst() =
        runBlocking {
            val notes = mine(3)
            rig.seed(a, notes)
            val log = Log()
            val result = withTimeout(120_000) { EventCopier({ LateOkClient(rig.client()) }).copy(spec(listOf(a), setOf(c), negentropy = true), log) }
            assertEquals(notes.size, result.copied)
            assertEquals(notes.size, log.outcomes.size)
        }

    @Test
    fun oneTargetRefusingDoesNotStopTheOther() =
        runBlocking {
            val notes = mine(3)
            rig.seed(a, notes)
            rig.policy(d) { RefuseWrites("blocked: no thanks") }
            val log = Log()
            val result = withTimeout(120_000) { EventCopier({ rig.client() }).copy(spec(listOf(a), setOf(c, d), negentropy = false), log) }
            assertEquals(notes.size, result.copied)
            assertEquals(notes.size, result.refused)
            notes.forEach {
                assertEquals(CopyOutcome.COPIED, log.outcomes[it.id to c])
                assertEquals(CopyOutcome.REFUSED, log.outcomes[it.id to d])
            }
            assertEquals(notes.size, rig.count(c, Filter(authors = listOf(me))))
            assertEquals(0, rig.count(d, Filter(authors = listOf(me))))
        }

    @Test
    fun aSourceThatIsDownIsReportedAndTheRestIsCopied() =
        runBlocking {
            val notes = mine(3)
            rig.seed(b, notes)
            rig.modes[a] = RelayMode.DEAD
            val log = Log()
            val result = withTimeout(120_000) { EventCopier({ rig.client() }).copy(spec(listOf(a, b), setOf(c), negentropy = true), log) }
            assertTrue(a in log.errors.keys, log.errors.toString())
            assertEquals(notes.size, result.found)
            assertEquals(notes.size, result.copied)
            assertTrue(b in log.completed)
        }

    @Test
    fun cancellingACopyStopsItPromptly() =
        runBlocking {
            rig.seed(a, mine(3))
            rig.modes[b] = RelayMode.HANGING
            var cancelled = false
            val job =
                rig.scope.launch {
                    try {
                        EventCopier({ rig.client() }).copy(spec(listOf(a, b), setOf(c), negentropy = true), Log())
                    } catch (e: CancellationException) {
                        cancelled = true
                        throw e
                    }
                }
            rig.awaitCount(c, Filter(authors = listOf(me)), 3)
            assertTrue(job.isActive, "the hanging source keeps the copy going")
            val mark = TimeSource.Monotonic.markNow()
            job.cancel()
            withTimeout(5_000) { job.join() }
            assertTrue(mark.elapsedNow().inWholeMilliseconds < 5_000)
            assertTrue(cancelled)
        }
}
