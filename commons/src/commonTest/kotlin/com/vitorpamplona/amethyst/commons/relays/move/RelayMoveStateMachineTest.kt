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
package com.vitorpamplona.amethyst.commons.relays.move

import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayChecker
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayReach
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRoleResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.WriteOutcome
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyCategory
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyObserver
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyOutcome
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyResult
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopySpec
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventCopier
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [RelayMove]'s state machine on virtual time: a fake host stands in for the copy and the lists,
 * a fake checker for the preflight and the verify. The live copy against relays is in
 * `cli/…/RelayMoveLiveTest`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RelayMoveStateMachineTest {
    private val me = "a".repeat(64)
    private val a = NormalizedRelayUrl("wss://a.com/")
    private val b = NormalizedRelayUrl("wss://b.com/")
    private val c = NormalizedRelayUrl("wss://c.com/")
    private val d = NormalizedRelayUrl("wss://d.com/")

    private fun event(n: Int) = Event(n.toString(16).padStart(64, '0'), me, 1_700_000_000L + n, 1, emptyArray(), "e$n", "0".repeat(128))

    private fun CopyObserver.copied(
        n: Int,
        source: NormalizedRelayUrl,
        to: NormalizedRelayUrl,
    ) {
        onEventFound(event(n), source, setOf(CopyCategory.AUTHORED), isNew = true)
        onTargetResult(event(n).id, to, CopyOutcome.COPIED, source)
    }

    private class FakeChecker(
        val result: (NormalizedRelayUrl, Set<RelayRole>) -> RelayResult? = { relay, roles -> RelayResult(relay, roles.toImmutableSet(), RelayCheckPhase.DONE) },
    ) : RelayChecker {
        var calls = 0

        /** Each call's `compareEvents`, in order. */
        val compared = mutableListOf<Boolean>()

        override fun checkEach(
            relays: Flow<NormalizedRelayUrl>,
            roles: Set<RelayRole>,
        ): Flow<RelayResult> = error("the Move checks one relay at a time")

        override fun check(
            relay: NormalizedRelayUrl,
            roles: Set<RelayRole>,
            compareEvents: Boolean,
        ): Flow<RelayResult> =
            flow {
                calls++
                compared += compareEvents
                // Null: a check that never ends.
                val r = result(relay, roles) ?: awaitCancellation()
                emit(r)
            }
    }

    private inner class FakeHost(
        override val scope: CoroutineScope,
        val lists: MutableMap<RelayRole, List<NormalizedRelayUrl>> = mutableMapOf(RelayRole.OUTBOX to listOf(a)),
        val known: List<NormalizedRelayUrl> = listOf(b),
        var copyImpl: suspend (Int, CopySpec, CopyObserver) -> CopyResult = { _, _, _ -> CopyResult(0, 0, 0, 0, 0) },
    ) : RelayMoveHost {
        val copies = mutableListOf<CopySpec>()
        val replaced = mutableListOf<Triple<RelayRole, NormalizedRelayUrl, NormalizedRelayUrl?>>()
        var failingRoles: Set<RelayRole> = emptySet()

        override val pubKey: String = me
        override val copier = EventCopier({ error("the fake host copies by itself") })

        override suspend fun copy(
            spec: CopySpec,
            observer: CopyObserver,
        ): CopyResult {
            copies += spec
            return copyImpl(copies.size, spec, observer)
        }

        override fun relaysIn(role: RelayRole) = lists[role].orEmpty()

        override fun knownRelays() = known

        /** Like `Account.replaceRelay`: the new relay takes the old one's place, or joins the end once. */
        override suspend fun replaceRelay(
            role: RelayRole,
            relay: NormalizedRelayUrl,
            replacing: NormalizedRelayUrl?,
        ): Boolean {
            replaced += Triple(role, relay, replacing)
            if (role in failingRoles) return false
            val current = lists[role].orEmpty()
            lists[role] =
                when {
                    replacing != null && replacing in current -> current.map { if (it == replacing) relay else it }.distinct()
                    relay in current -> current
                    else -> current + relay
                }
            return true
        }
    }

    private fun TestScope.move(
        host: FakeHost,
        checker: FakeChecker = FakeChecker(),
    ): Pair<RelayMove, FakeChecker> = RelayMove(host, checker, StandardTestDispatcher(testScheduler)) to checker

    /** Plans a → c for [roles], runs the preflight and starts the copy. */
    private fun TestScope.started(
        host: FakeHost,
        roles: Set<RelayRole> = setOf(RelayRole.OUTBOX),
        checker: FakeChecker = FakeChecker(),
    ): Pair<RelayMove, FakeChecker> {
        val (move, ch) = move(host, checker)
        move.plan(from = a, to = c, roles = roles)
        runCurrent()
        assertTrue(move.state.value.canStartCopy, move.state.value.toString())
        move.startCopy()
        runCurrent()
        return move to ch
    }

    @Test
    fun progressReachesTheStateOnTheTickNotOnEveryEvent() =
        runTest {
            val host =
                FakeHost(backgroundScope) { _, _, observer ->
                    observer.onSourceStart(a)
                    observer.onSourceNegentropy(a, true)
                    repeat(10) { i ->
                        // Events at 40, 140, 240, … ms.
                        delay(if (i == 0) 40 else 100)
                        observer.copied(i, a, c)
                    }
                    observer.onSourceComplete(a)
                    CopyResult(10, 10, 10, 0, 0)
                }
            val (move, checker) = started(host)
            assertEquals(MoveStep.COPYING, move.state.value.step)

            advanceTimeBy(200)
            assertEquals(0, move.state.value.copied, "nothing published before the first tick")
            assertEquals(
                CheckStatus.NOT_TESTED,
                move.state.value.sources
                    .first()
                    .status,
            )

            advanceTimeBy(RelayMove.PROGRESS_TICK_MS - 200 + 1)
            val firstTick = move.state.value
            assertEquals(3, firstTick.copied)
            assertEquals(3, firstTick.total)
            assertEquals(CheckStatus.RUNNING, firstTick.sources.first { it.relay == a }.status)
            assertEquals(a, firstTick.negentropyWith)
            assertTrue(firstTick.negentropy)
            assertEquals(a, firstTick.sources.first().relay, "the running source leads the list")

            advanceTimeBy(RelayMove.PROGRESS_TICK_MS)
            assertEquals(5, move.state.value.copied)

            advanceTimeBy(1_000)
            val done = move.state.value
            assertEquals(MoveStep.SWITCH, done.step)
            assertEquals(10, done.copied)
            assertEquals(10, done.processed)
            assertFalse(done.negentropy)
            assertNull(done.negentropyWith)
            assertEquals(CheckStatus.GOOD, done.sources.first { it.relay == a }.status)
            assertEquals(10, done.sources.first { it.relay == a }.newEvents)
            assertEquals(2, checker.calls, "the preflight and the verify")
        }

    @Test
    fun stopPausesTheCopyAndStartCopyResumesIt() =
        runTest {
            var cancelled = false
            val host =
                FakeHost(backgroundScope) { call, _, observer ->
                    observer.onSourceStart(a)
                    if (call == 1) {
                        (1..3).forEach { observer.copied(it, a, c) }
                        try {
                            awaitCancellation()
                        } finally {
                            cancelled = true
                        }
                    }
                    (1..5).forEach { observer.copied(it, a, c) }
                    observer.onSourceComplete(a)
                    CopyResult(5, 5, 5, 0, 0)
                }
            val (move, checker) = started(host)
            advanceTimeBy(600)
            assertEquals(3, move.state.value.copied)

            move.stop()
            runCurrent()
            val paused = move.state.value
            assertTrue(cancelled, "the copy's coroutine was cancelled")
            assertTrue(paused.paused)
            assertEquals(MoveStep.COPYING, paused.step)
            assertEquals(3, paused.copied, "what was copied stays counted")
            assertFalse(paused.negentropy)

            // Nothing keeps running: no tick, no verify.
            advanceTimeBy(10_000)
            assertEquals(paused, move.state.value)
            assertEquals(1, checker.calls)

            move.startCopy()
            advanceTimeBy(1_000)
            val done = move.state.value
            assertEquals(MoveStep.SWITCH, done.step)
            assertFalse(done.paused)
            assertEquals(5, done.copied)
            assertEquals(2, host.copies.size)
            assertEquals(2, checker.calls)
        }

    @Test
    fun aCopyThatDidNotGetThroughSaysSo() =
        runTest {
            val host = FakeHost(backgroundScope) { _, _, _ -> CopyResult(2, 2, 1, 0, 0, missedTargets = setOf(c), unfinishedSources = setOf(a)) }
            val (move, _) = started(host)
            advanceTimeBy(1_000)
            assertTrue(move.state.value.isDestinationBehind)
            assertEquals(1, move.state.value.unfinishedSources)
            assertFalse(move.state.value.isCopyComplete)
        }

    @Test
    fun aCopyThatThrowsPausesInsteadOfCrashingAndResumes() =
        runTest {
            val host =
                FakeHost(backgroundScope) { call, _, observer ->
                    observer.onSourceStart(a)
                    observer.copied(1, a, c)
                    if (call == 1) error("relay went away")
                    observer.copied(2, a, c)
                    observer.onSourceComplete(a)
                    CopyResult(2, 2, 2, 0, 0)
                }
            val (move, checker) = started(host)
            advanceTimeBy(1_000)
            val paused = move.state.value
            assertTrue(paused.paused)
            assertEquals(MoveStep.COPYING, paused.step)
            assertNull(paused.failure)
            assertEquals(1, paused.copied, "the counters of the failed copy are kept")
            assertEquals(1, checker.calls, "no verify after a failed copy")

            move.startCopy()
            advanceTimeBy(1_000)
            assertEquals(MoveStep.SWITCH, move.state.value.step)
            assertEquals(2, move.state.value.copied)
        }

    @Test
    fun aRunningCopyIgnoresANewPlanAndASecondStart() =
        runTest {
            val host = FakeHost(backgroundScope) { _, _, _ -> awaitCancellation() }
            val (move, _) = started(host)
            val plan = move.state.value.plan
            move.plan(from = b, to = d, roles = setOf(RelayRole.INBOX))
            move.startCopy()
            runCurrent()
            assertEquals(plan, move.state.value.plan)
            assertEquals(MoveStep.COPYING, move.state.value.step)
            assertEquals(1, host.copies.size)

            move.reset()
            runCurrent()
            assertEquals(MoveStep.PLAN, move.state.value.step)
            assertNull(move.state.value.plan)
        }

    @Test
    fun removeReplacesTheOldRelayInEveryPlannedList() =
        runTest {
            val host = FakeHost(backgroundScope, lists = mutableMapOf(RelayRole.OUTBOX to listOf(a), RelayRole.INBOX to listOf(a, b)))
            val (move, _) = started(host, roles = setOf(RelayRole.OUTBOX, RelayRole.INBOX))
            advanceTimeBy(1_000)
            assertEquals(MoveStep.SWITCH, move.state.value.step)

            assertTrue(move.switch(removeOld = true))
            assertEquals<List<Triple<RelayRole, NormalizedRelayUrl, NormalizedRelayUrl?>>>(listOf(Triple(RelayRole.OUTBOX, c, a), Triple(RelayRole.INBOX, c, a)), host.replaced)
            assertEquals(listOf(c), host.lists[RelayRole.OUTBOX])
            assertEquals(listOf(c, b), host.lists[RelayRole.INBOX])
            assertEquals(MoveStep.DONE, move.state.value.step)
        }

    @Test
    fun keepAddsTheNewRelayNextToTheOldOne() =
        runTest {
            val host = FakeHost(backgroundScope, lists = mutableMapOf(RelayRole.OUTBOX to listOf(a), RelayRole.INBOX to listOf(a, b)))
            val (move, _) = started(host, roles = setOf(RelayRole.OUTBOX, RelayRole.INBOX))
            advanceTimeBy(1_000)

            assertTrue(move.switch(removeOld = false))
            assertEquals<List<Triple<RelayRole, NormalizedRelayUrl, NormalizedRelayUrl?>>>(listOf(Triple(RelayRole.OUTBOX, c, null), Triple(RelayRole.INBOX, c, null)), host.replaced)
            assertEquals(listOf(a, c), host.lists[RelayRole.OUTBOX])
            assertEquals(listOf(a, b, c), host.lists[RelayRole.INBOX])
        }

    @Test
    fun aListThatCannotBeSavedStaysOnSwitchUntilARetryWorks() =
        runTest {
            val host = FakeHost(backgroundScope, lists = mutableMapOf(RelayRole.OUTBOX to listOf(a), RelayRole.INBOX to listOf(a)))
            val (move, _) = started(host, roles = setOf(RelayRole.OUTBOX, RelayRole.INBOX))
            advanceTimeBy(1_000)
            host.failingRoles = setOf(RelayRole.INBOX)

            assertFalse(move.switch(removeOld = true))
            assertEquals(MoveStep.SWITCH, move.state.value.step)
            assertEquals(MoveFailure.LIST_NOT_SAVED, move.state.value.failure)
            assertEquals(listOf(c), host.lists[RelayRole.OUTBOX], "the list that saved keeps its change")
            assertEquals(listOf(a), host.lists[RelayRole.INBOX])

            host.failingRoles = emptySet()
            assertTrue(move.switch(removeOld = true))
            assertEquals(MoveStep.DONE, move.state.value.step)
            assertNull(move.state.value.failure)
            assertEquals(listOf(c), host.lists[RelayRole.OUTBOX], "retrying does not add the new relay twice")
            assertEquals(listOf(c), host.lists[RelayRole.INBOX])
        }

    @Test
    fun switchBeforeTheVerifyFinishedDoesNothing() =
        runTest {
            val host = FakeHost(backgroundScope) { _, _, _ -> awaitCancellation() }
            val (move, _) = started(host)
            assertFalse(move.switch(removeOld = true))
            assertTrue(host.replaced.isEmpty())
        }

    @Test
    fun copyMissingEndsAfterTheVerifyWithoutTouchingLists() =
        runTest {
            val host = FakeHost(backgroundScope, lists = mutableMapOf(RelayRole.OUTBOX to listOf(a, c)))
            val (move, checker) = move(host)
            move.plan(from = null, to = c, roles = setOf(RelayRole.OUTBOX))
            runCurrent()
            move.startCopy()
            advanceTimeBy(1_000)
            assertEquals(MoveStep.DONE, move.state.value.step)
            assertEquals(2, checker.calls)
            assertFalse(move.switch(removeOld = true))
            assertTrue(host.replaced.isEmpty())
        }

    @Test
    fun thePreflightSkipsTheEventComparisonAndTheVerifyRunsIt() =
        runTest {
            val host = FakeHost(backgroundScope, lists = mutableMapOf(RelayRole.OUTBOX to listOf(a, c)))
            val (move, checker) = move(host)
            move.plan(from = null, to = c, roles = setOf(RelayRole.OUTBOX))
            runCurrent()
            assertEquals(listOf(false), checker.compared, "the copy finds what is missing; the preflight does not wait to count it")
            move.startCopy()
            advanceTimeBy(1_000)
            assertEquals(MoveStep.DONE, move.state.value.step)
            assertEquals(listOf(false, true), checker.compared, "the verify compares")
        }

    @Test
    fun noSourcesIsAFailureOfThePreflight() =
        runTest {
            val host = FakeHost(backgroundScope, lists = mutableMapOf(), known = emptyList())
            val (move, _) = move(host)
            move.plan(from = null, to = c, roles = setOf(RelayRole.OUTBOX))
            runCurrent()
            assertEquals(MoveFailure.NO_SOURCES, move.state.value.failure)
            assertFalse(move.state.value.canStartCopy)
            move.startCopy()
            runCurrent()
            assertTrue(host.copies.isEmpty())
        }

    @Test
    fun anOfflineDestinationStopsTheMoveAtThePreflight() =
        runTest {
            val offline =
                FakeChecker { relay, roles ->
                    RelayResult(relay, roles.toImmutableSet(), RelayCheckPhase.DONE, common = persistentListOf(RelayCheck.Connects(RelayReach.OFFLINE, null, null, CheckStatus.BAD)))
                }
            val host = FakeHost(backgroundScope)
            val (move, _) = move(host, offline)
            move.plan(from = a, to = c, roles = setOf(RelayRole.OUTBOX))
            runCurrent()
            assertEquals(MoveFailure.DESTINATION_OFFLINE, move.state.value.failure)
            assertNotNullPreflight(move.state.value)
            move.startCopy()
            runCurrent()
            assertEquals(MoveStep.PREFLIGHT, move.state.value.step)
            assertTrue(host.copies.isEmpty())
        }

    private fun assertNotNullPreflight(state: RelayMoveState) = assertTrue(state.preflight != null, "the preflight result is shown")

    @Test
    fun stopCancelsAPreflightThatHangs() =
        runTest {
            val host = FakeHost(backgroundScope)
            val (move, _) = move(host, FakeChecker { _, _ -> null })
            move.plan(from = a, to = c, roles = setOf(RelayRole.OUTBOX))
            runCurrent()
            assertTrue(move.state.value.checking)
            move.stop()
            runCurrent()
            assertFalse(move.state.value.checking)
            assertEquals(MoveStep.PREFLIGHT, move.state.value.step)
        }

    @Test
    fun sourcesAreFromThenTheRolesRelaysThenKnownOnesNeverTheDestination() =
        runTest {
            val host = FakeHost(backgroundScope, lists = mutableMapOf(RelayRole.OUTBOX to listOf(a, b, c)), known = listOf(d, b, c))
            val (move, _) = started(host)
            assertEquals(
                listOf(a, b, d),
                move.state.value.sources
                    .map { it.relay },
            )
            assertEquals(listOf(a, b, d), host.copies.single().sources)
            assertEquals(
                setOf(c),
                host.copies
                    .single()
                    .targets.authored,
            )
            assertNull(host.copies.single().kinds, "an outbox move copies every kind")
        }

    @Test
    fun withNoRolesTheMoveTakesEveryMovableRoleTheOldRelayHolds() =
        runTest {
            val host = FakeHost(backgroundScope, lists = mutableMapOf(RelayRole.OUTBOX to listOf(a), RelayRole.DM_INBOX to listOf(a), RelayRole.INDEXER to listOf(a)))
            val (move, _) = move(host)
            move.plan(from = a, to = c, roles = emptySet())
            runCurrent()
            assertEquals<Set<RelayRole>?>(
                setOf(RelayRole.OUTBOX, RelayRole.DM_INBOX),
                move.state.value.plan
                    ?.roles,
            )

            move.plan(from = d, to = c, roles = emptySet())
            runCurrent()
            assertEquals<Set<RelayRole>?>(
                setOf(RelayRole.OUTBOX),
                move.state.value.plan
                    ?.roles,
                "a relay in no movable list moves the outbox",
            )
        }

    @Test
    fun aKeyPackageMoveCopiesOnlyKeyPackages() =
        runTest {
            val host = FakeHost(backgroundScope, lists = mutableMapOf(RelayRole.KEY_PACKAGE to listOf(a)))
            started(host, roles = setOf(RelayRole.KEY_PACKAGE))
            assertEquals(RelayMove.KEY_PACKAGE_KINDS, host.copies.single().kinds)
            assertEquals(
                setOf(c),
                host.copies
                    .single()
                    .targets.authored,
            )
        }

    @Test
    fun targetsFollowTheRoles() {
        val t = RelayMove.targetsFor(MovePlan(a, c, setOf(RelayRole.INBOX, RelayRole.DM_INBOX).toImmutableSet()))
        assertTrue(t.authored.isEmpty())
        assertEquals(setOf(c), t.mentions)
        assertEquals(setOf(c), t.dms)
        assertTrue(RelayMove.targetsFor(MovePlan(a, c, setOf(RelayRole.INDEXER).toImmutableSet())).isEmpty())
        assertNull(RelayMove.kindsFor(setOf(RelayRole.KEY_PACKAGE, RelayRole.OUTBOX)))
    }

    private fun result(
        verdict: RelayVerdict = RelayVerdict.GOOD,
        vararg common: RelayCheck,
    ) = RelayResult(
        c,
        setOf(RelayRole.OUTBOX).toImmutableSet(),
        RelayCheckPhase.DONE,
        common = persistentListOf(RelayCheck.Connects(RelayReach.CONNECTED, 10, 10, CheckStatus.GOOD), *common),
        perRole = persistentMapOf(RelayRole.OUTBOX to RelayRoleResult(RelayRole.OUTBOX, verdict)),
    )

    private fun write(
        outcome: WriteOutcome,
        asStranger: Boolean = false,
    ) = RelayCheck.Write(asStranger, outcome, null, null, false, CheckStatus.BAD)

    @Test
    fun preflightFailureReadsTheVerdictsAndTheUsersOwnWrite() {
        assertNull(RelayMove.preflightFailure(null))
        assertNull(RelayMove.preflightFailure(result()))
        assertEquals(MoveFailure.DESTINATION_OFFLINE, RelayMove.preflightFailure(result(RelayVerdict.OFFLINE)))
        assertEquals(MoveFailure.DESTINATION_REFUSES_WRITES, RelayMove.preflightFailure(result(RelayVerdict.NEEDS_LOGIN)))
        assertEquals(MoveFailure.DESTINATION_REFUSES_WRITES, RelayMove.preflightFailure(result(RelayVerdict.READ_ONLY)))
        assertEquals(MoveFailure.DESTINATION_REFUSES_WRITES, RelayMove.preflightFailure(result(RelayVerdict.GOOD, write(WriteOutcome.RESTRICTED))))
        assertEquals(MoveFailure.DESTINATION_OFFLINE, RelayMove.preflightFailure(result(RelayVerdict.GOOD, write(WriteOutcome.UNREACHABLE))))
        assertNull(RelayMove.preflightFailure(result(RelayVerdict.GOOD, write(WriteOutcome.RATE_LIMITED))), "a slow write still allows the move")
        assertNull(RelayMove.preflightFailure(result(RelayVerdict.GOOD, write(WriteOutcome.REJECTED, asStranger = true))), "a stranger's refusal is not the user's")
        // MISSING_DATA is what a destination looks like before the copy.
        assertNull(RelayMove.preflightFailure(result(RelayVerdict.MISSING_DATA)))
    }
}
