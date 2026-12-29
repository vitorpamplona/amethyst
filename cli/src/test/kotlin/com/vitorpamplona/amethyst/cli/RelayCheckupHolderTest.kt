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
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckupFailure
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckupPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckup
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupTimeouts
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayReach
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.ReplaceableState
import com.vitorpamplona.amethyst.commons.relays.checkup.ReportTier
import com.vitorpamplona.amethyst.commons.relays.checkup.RoleCountAdvice
import com.vitorpamplona.amethyst.commons.relays.checkup.SendListsResult
import com.vitorpamplona.amethyst.commons.relays.checkup.WriteOutcome
import com.vitorpamplona.amethyst.commons.relays.checkup.entries
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/**
 * [RelayCheckup], the account-scoped holder, against in-process geode relays: how a run starts,
 * streams and finishes, stopping it, rechecking one relay, republishing stale lists, snoozing a
 * problem, and the failures it reports.
 */
class RelayCheckupHolderTest {
    private val rig = RelayRig()
    private val now = TimeUtils.now()

    @AfterTest
    fun teardown() = rig.close()

    private suspend fun RelayCheckup.await(
        timeoutMs: Long = 120_000,
        predicate: (RelayCheckupState) -> Boolean,
    ): RelayCheckupState = withTimeout(timeoutMs) { state.first(predicate) }

    private fun RelayCheckupState.verdict(
        relay: NormalizedRelayUrl,
        role: RelayRole = RelayRole.OUTBOX,
    ) = relays[relay]?.perRole?.get(role)?.verdict

    private fun RelayCheckupState.isDone(relay: NormalizedRelayUrl) = relays[relay]?.phase == RelayCheckPhase.DONE

    private suspend fun TestSubject.notes(
        count: Int,
        from: Int = 0,
    ): List<Event> = (from until from + count).map { note("note $it", now - 60 - it * 10L) }

    // A hanging relay is waited out to OFFLINE in checkingRelaysAsTheyAreNamed...: this run is stopped
    // instead, then run again with the relay up, so the test never waits out the probes' timeouts.
    @Test
    fun aRunStreamsEachRelayAsItFinishesStopsKeepingWhatFinishedAndRunsAgain() =
        runBlocking {
            val fast = relayUrl(8201)
            val hanging = relayUrl(8202)
            rig.modes[hanging] = RelayMode.HANGING
            val subject = TestSubject(rig)
            // Different roles: a role's relays wait for each other's ids, so a sibling would hold the fast one back.
            subject.lists[RelayRole.OUTBOX] = listOf(fast)
            subject.lists[RelayRole.INDEXER] = listOf(hanging)
            val checkup = RelayCheckup(subject, rig.scope, RelayCheckupTimeouts.FAST)
            assertEquals(CheckupPhase.IDLE, checkup.state.value.phase)

            checkup.start(setOf(RelayRole.OUTBOX, RelayRole.INDEXER))
            val started = checkup.state.value
            assertEquals(CheckupPhase.RUNNING, started.phase)
            assertNotNull(started.startedAt)
            assertEquals(setOf(fast, hanging), started.relays.keys)
            assertFalse(started.isDone(hanging))

            // The fast relay's result arrives while the hanging one is still being checked.
            val midway = checkup.await { it.isDone(fast) }
            assertEquals(CheckupPhase.RUNNING, midway.phase)
            assertFalse(midway.isDone(hanging))
            assertEquals(RelayVerdict.GOOD, midway.verdict(fast))
            assertEquals(CheckStatus.RUNNING, midway.roles.single { it.role == RelayRole.INDEXER }.status, "a role with a relay still running is RUNNING")

            // A second start while running is ignored.
            checkup.start(setOf(RelayRole.INBOX))
            assertEquals(setOf(fast, hanging), checkup.state.value.relays.keys)

            // Stop ends the run promptly and keeps what finished.
            val stoppedAt = TimeSource.Monotonic.markNow()
            checkup.stop()
            val stopped = checkup.await(timeoutMs = 10_000) { it.phase == CheckupPhase.DONE }
            assertTrue(stoppedAt.elapsedNow().inWholeMilliseconds < 10_000)
            assertEquals(RelayVerdict.GOOD, stopped.verdict(fast))
            assertEquals(RelayVerdict.NOT_TESTED, stopped.verdict(hanging, RelayRole.INDEXER), "the relay the run did not finish has no verdict")
            assertEquals(RelayCheckPhase.DONE, stopped.relays.getValue(hanging).phase)

            // A new run can start after a stop, and ends.
            rig.modes[hanging] = RelayMode.UP
            checkup.start(setOf(RelayRole.OUTBOX, RelayRole.INDEXER))
            val done = checkup.await { it.phase == CheckupPhase.DONE }
            assertEquals(null, done.failure)
            assertNotNull(done.finishedAt)
            assertEquals(RelayVerdict.GOOD, done.verdict(hanging, RelayRole.INDEXER))
        }

    @Test
    fun oneRelayDownInThreeListsIsThreeProblemsButOneRelay() =
        runBlocking {
            val fine = relayUrl(8281)
            val dead = relayUrl(8282)
            rig.modes[dead] = RelayMode.DEAD
            val subject = TestSubject(rig)
            subject.lists[RelayRole.OUTBOX] = listOf(fine, dead)
            subject.lists[RelayRole.INBOX] = listOf(fine, dead)
            subject.lists[RelayRole.KEY_PACKAGE] = listOf(fine, dead)
            val checkup = RelayCheckup(subject, rig.scope, RelayCheckupTimeouts.FAST)
            checkup.start(setOf(RelayRole.OUTBOX, RelayRole.INBOX, RelayRole.KEY_PACKAGE))

            val done = checkup.await { it.phase == CheckupPhase.DONE }
            assertEquals(3, done.problemCount, "one per list the dead relay is in")
            assertEquals(1, done.problemRelayCount, "the hero counts relays, like its ring")
        }

    @Test
    fun removingRelaysThatNeverAnsweredDropsThemFromEveryListButTheLastOne() =
        runBlocking {
            val fine = relayUrl(8283)
            val dead = relayUrl(8284)
            val lonely = relayUrl(8285)
            rig.modes[dead] = RelayMode.DEAD
            rig.modes[lonely] = RelayMode.DEAD
            val subject = TestSubject(rig)
            subject.lists[RelayRole.OUTBOX] = listOf(fine, dead)
            subject.lists[RelayRole.INBOX] = listOf(fine, dead)
            subject.lists[RelayRole.DM_INBOX] = listOf(lonely)
            subject.unsaveable += RelayRole.INBOX
            val checkup = RelayCheckup(subject, rig.scope, RelayCheckupTimeouts.FAST)
            checkup.start(setOf(RelayRole.OUTBOX, RelayRole.INBOX, RelayRole.DM_INBOX))
            val done = checkup.await { it.phase == CheckupPhase.DONE }
            assertEquals(setOf(dead, lonely), done.entries(ReportTier.NO_ANSWER).map { it.relay }.toSet())

            val plan = checkup.notAnsweringPlan()
            assertEquals(mapOf(RelayRole.OUTBOX to setOf(dead), RelayRole.INBOX to setOf(dead)), plan.removals)
            assertEquals(mapOf(RelayRole.DM_INBOX to setOf(lonely)), plan.keptLast, "the DM list would be left empty")

            val result = checkup.removeNotAnswering()
            assertEquals(setOf(RelayRole.INBOX), result.failed)
            assertEquals(listOf(fine), subject.lists[RelayRole.OUTBOX])
            assertEquals(listOf(fine, dead), subject.lists[RelayRole.INBOX], "the list that would not save keeps it")
            assertEquals(listOf(lonely), subject.lists[RelayRole.DM_INBOX])
            val after = checkup.state.value
            assertEquals(setOf(RelayRole.INBOX), after.relays.getValue(dead).roles, "the report drops it where it was removed")
            assertEquals(
                setOf(fine),
                after.roles
                    .single { it.role == RelayRole.OUTBOX }
                    .relays
                    .toSet(),
            )
        }

    @Test
    fun noRelaysIsAFailureAndEveryEmptyRoleIsAProblem() =
        runBlocking {
            val checkup = RelayCheckup(TestSubject(rig), rig.scope, RelayCheckupTimeouts.FAST)
            checkup.start(setOf(RelayRole.OUTBOX, RelayRole.DM_INBOX))
            val state = checkup.state.value
            assertEquals(CheckupPhase.DONE, state.phase)
            assertEquals(CheckupFailure.NO_RELAYS, state.failure)
            assertEquals(listOf(RoleCountAdvice.EMPTY, RoleCountAdvice.EMPTY), state.roles.map { it.advice })
            assertEquals(2, state.problemCount)
        }

    @Test
    fun aSignerThatCannotSignIsReported() =
        runBlocking {
            val relay = relayUrl(8221)
            val keys = NostrSignerInternal(KeyPair())
            val subject = TestSubject(rig, keys = keys, signer = RefusingSigner(keys))
            subject.lists[RelayRole.OUTBOX] = listOf(relay)
            val checkup = RelayCheckup(subject, rig.scope, RelayCheckupTimeouts.FAST)
            checkup.start(setOf(RelayRole.OUTBOX))
            val done = checkup.await { it.phase == CheckupPhase.DONE }
            assertEquals(CheckupFailure.SIGNER_CANNOT_SIGN, done.failure)
            val write =
                done.relays
                    .getValue(relay)
                    .common
                    .firstNotNullOf { it as? RelayCheck.Write }
            assertEquals(WriteOutcome.NOT_TESTED, write.outcome)
            assertTrue(write.message?.contains("signer locked") == true, write.toString())
        }

    @Test
    fun noRelayAnsweringIsTheOfflineFailure() =
        runBlocking {
            val a = relayUrl(8231)
            val b = relayUrl(8232)
            rig.modes[a] = RelayMode.DEAD
            rig.modes[b] = RelayMode.DEAD
            val subject = TestSubject(rig)
            subject.lists[RelayRole.OUTBOX] = listOf(a, b)
            val checkup = RelayCheckup(subject, rig.scope, RelayCheckupTimeouts.FAST)
            checkup.start(setOf(RelayRole.OUTBOX))
            val done = checkup.await { it.phase == CheckupPhase.DONE }
            assertEquals(RelayVerdict.OFFLINE, done.verdict(a))
            assertEquals(RelayVerdict.OFFLINE, done.verdict(b))
            assertEquals(CheckupFailure.OFFLINE, done.failure)
        }

    @Test
    fun recheckReadsTheRelayAgainAgainstTheSiblingsTheRunRead() =
        runBlocking {
            val a = relayUrl(8241)
            val b = relayUrl(8242)
            val subject = TestSubject(rig)
            val shared = subject.notes(3)
            rig.seed(a, shared)
            rig.seed(b, shared)
            subject.lists[RelayRole.OUTBOX] = listOf(a, b)
            val checkup = RelayCheckup(subject, rig.scope, RelayCheckupTimeouts.FAST)
            checkup.start(setOf(RelayRole.OUTBOX))
            checkup.await { it.phase == CheckupPhase.DONE }

            rig.seed(b, subject.notes(1, from = 10))
            checkup.recheck(a)
            assertEquals(CheckupPhase.DONE, checkup.state.value.phase, "a recheck is not a new run")
            // b answers from the run, which saw 3: nothing missing yet.
            val rechecked = checkup.await { it.isDone(a) }
            assertEquals(RelayVerdict.GOOD, rechecked.verdict(a))

            // Rechecking b reads b afresh; it holds one event a lacks.
            checkup.recheck(b)
            checkup.await { it.isDone(b) && it.relays.getValue(b).checkedAt != null }
            assertEquals(
                4,
                checkup.state.value.relays[b]
                    ?.perRole
                    ?.get(RelayRole.OUTBOX)
                    ?.holds
                    ?.found,
            )

            // And the next recheck of a compares it with b as b was just read.
            checkup.recheck(a)
            val third = checkup.await { it.isDone(a) && it.verdict(a) == RelayVerdict.MISSING_DATA }
            assertEquals(
                1,
                third.relays
                    .getValue(a)
                    .perRole
                    .getValue(RelayRole.OUTBOX)
                    .holds
                    ?.missing,
            )
        }

    @Test
    fun aMovesCheckOfAReportedRelayUpdatesTheReport() =
        runBlocking {
            val a = relayUrl(8261)
            val b = relayUrl(8262)
            val stranger = relayUrl(8263)
            val subject = TestSubject(rig)
            val notes = subject.notes(3)
            rig.seed(a, notes)
            rig.seed(b, notes.take(2))
            subject.lists[RelayRole.OUTBOX] = listOf(a, b)
            val checkup = RelayCheckup(subject, rig.scope, RelayCheckupTimeouts.FAST)
            checkup.start(setOf(RelayRole.OUTBOX))
            val before = checkup.await { it.phase == CheckupPhase.DONE }
            assertEquals(RelayVerdict.MISSING_DATA, before.verdict(b))

            // "Copy missing" fills b, then its verify checks b through the same holder.
            rig.seed(b, notes.drop(2))
            val quick = checkup.check(b, setOf(RelayRole.OUTBOX), compareEvents = false).toList().last()
            assertEquals(RelayCheckPhase.DONE, quick.phase)
            assertEquals(RelayVerdict.MISSING_DATA, checkup.state.value.verdict(b), "a check without the comparison cannot clear it")

            checkup.check(b, setOf(RelayRole.OUTBOX)).toList()
            assertEquals(RelayVerdict.GOOD, checkup.state.value.verdict(b), "the report shows what the verify found")
            assertEquals(CheckupPhase.DONE, checkup.state.value.phase)

            checkup.check(stranger, setOf(RelayRole.OUTBOX)).toList()
            assertFalse(stranger in checkup.state.value.relays, "a relay the report does not cover stays out of it")
        }

    @Test
    fun checkingRelaysAsTheyAreNamedAsksTheSignerOnceAndOneHangingRelayHoldsNoneBack() =
        runBlocking {
            val hanging = relayUrl(8291)
            rig.modes[hanging] = RelayMode.HANGING
            val fine = (8292..8295).map { relayUrl(it) }
            val keys = NostrSignerInternal(KeyPair())
            val signer = CountingSigner(keys)
            val checkup = RelayCheckup(TestSubject(rig, keys, signer), rig.scope, RelayCheckupTimeouts.FAST)

            val wanted = Channel<NormalizedRelayUrl>(Channel.UNLIMITED)
            wanted.send(hanging)
            fine.take(3).forEach { wanted.send(it) }
            val results = mutableListOf<RelayResult>()
            withTimeout(60_000) {
                checkup.checkEach(wanted.receiveAsFlow(), setOf(RelayRole.OUTBOX)).collect {
                    results += it
                    // One more while the rest runs, as scrolling does; then no more.
                    if (results.size == 1) {
                        wanted.send(fine.last())
                        wanted.close()
                    }
                }
            }

            assertEquals(hanging, results.last().relay, "the others did not wait for it")
            assertEquals(RelayVerdict.OFFLINE, results.last().perRole[RelayRole.OUTBOX]?.verdict)
            assertEquals(
                RelayReach.TIMEOUT,
                results
                    .last()
                    .common
                    .firstNotNullOf { it as? RelayCheck.Connects }
                    .reach,
                "a relay that never answers times out",
            )
            assertEquals(fine.toSet(), results.dropLast(1).map { it.relay }.toSet())
            assertTrue(results.all { it.phase == RelayCheckPhase.DONE })
            assertEquals(1, signer.asked.get(), "one write probe, shared by every relay")
        }

    @Test
    fun aRecheckRightAfterTheLastOneShowsDoneIsNotDropped() =
        runBlocking {
            val relay = relayUrl(8244)
            val subject = TestSubject(rig)
            rig.seed(relay, subject.notes(2))
            subject.lists[RelayRole.OUTBOX] = listOf(relay)
            val checkup = RelayCheckup(subject, rig.scope, RelayCheckupTimeouts.FAST)
            checkup.start(setOf(RelayRole.OUTBOX))
            checkup.await { it.phase == CheckupPhase.DONE }

            checkup.recheck(relay)
            checkup.await { it.isDone(relay) }
            // The user taps Recheck again as soon as the result shows. The relay hangs from here on,
            // so this one cannot finish before its state is read.
            rig.modes[relay] = RelayMode.HANGING
            checkup.recheck(relay)
            assertFalse(checkup.state.value.isDone(relay), "the second recheck was ignored")
        }

    @Test
    fun recheckOfARelayInNoListAndNoReportIsIgnored() =
        runBlocking {
            val checkup = RelayCheckup(TestSubject(rig), rig.scope, RelayCheckupTimeouts.FAST)
            val before = checkup.state.value
            checkup.recheck(relayUrl(8243))
            assertEquals(before, checkup.state.value)
        }

    @Test
    fun republishCountsOnlyTheRelaysThatTookTheLists() =
        runBlocking {
            val takes = relayUrl(8251)
            val refuses = relayUrl(8252)
            rig.policy(refuses) { RefuseWrites("blocked: lists not welcome", kinds = setOf(AdvertisedRelayListEvent.KIND)) }
            val subject = TestSubject(rig)
            val old = subject.keys.sign(AdvertisedRelayListEvent.build(listOf(), createdAt = now - 3_600))
            val latest = subject.keys.sign(AdvertisedRelayListEvent.build(listOf(), createdAt = now - 60))
            rig.seed(takes, listOf(old))
            rig.seed(refuses, listOf(old))
            subject.latest[AdvertisedRelayListEvent.KIND] = latest
            subject.lists[RelayRole.INDEXER] = listOf(takes, refuses)
            val checkup = RelayCheckup(subject, rig.scope, RelayCheckupTimeouts.FAST)
            checkup.start(setOf(RelayRole.INDEXER))
            val done = checkup.await { it.phase == CheckupPhase.DONE }
            assertEquals(listOf(takes, refuses), done.findability.single { it.kind == AdvertisedRelayListEvent.KIND }.stale)

            val sent = checkup.republishLatestLists()
            assertEquals(2, sent.tried)
            assertEquals(1, sent.took, "the relay that took them serves the latest now")
            assertEquals(1, sent.refused)
            val row =
                checkup.state.value.findability
                    .single { it.kind == AdvertisedRelayListEvent.KIND }
            assertEquals(listOf(refuses), row.stale, "the relay that refused keeps its old copy")
            assertEquals(RelayVerdict.GOOD, checkup.state.value.verdict(takes, RelayRole.INDEXER))
            assertEquals(RelayVerdict.STALE, checkup.state.value.verdict(refuses, RelayRole.INDEXER))
        }

    @Test
    fun sendingOneIndexerItsMissingRelayListReportsWhetherItWorked() =
        runBlocking {
            val takes = relayUrl(8271)
            val refuses = relayUrl(8272)
            val noProfiles = relayUrl(8291)
            rig.policy(refuses) { RefuseWrites("blocked: relay lists not welcome", kinds = setOf(AdvertisedRelayListEvent.KIND)) }
            rig.policy(noProfiles) { RefuseWrites("blocked: profiles not welcome", kinds = setOf(MetadataEvent.KIND)) }
            val subject = TestSubject(rig)
            val profile = subject.keys.sign(MetadataEvent.newUser(name = "alice", createdAt = now - 60))
            val relayList = subject.keys.sign(AdvertisedRelayListEvent.build(listOf(), createdAt = now - 60))
            rig.seed(noProfiles, listOf(relayList))
            subject.latest[MetadataEvent.KIND] = profile
            subject.latest[AdvertisedRelayListEvent.KIND] = relayList
            subject.lists[RelayRole.INDEXER] = listOf(takes, refuses, noProfiles)
            val checkup = RelayCheckup(subject, rig.scope, RelayCheckupTimeouts.FAST)
            checkup.start(setOf(RelayRole.INDEXER))
            val done = checkup.await { it.phase == CheckupPhase.DONE }
            assertEquals(RelayVerdict.MISSING_DATA, done.verdict(takes, RelayRole.INDEXER))
            val kinds =
                done.relays
                    .getValue(takes)
                    .perRole
                    .getValue(RelayRole.INDEXER)
                    .checks
                    .firstNotNullOf { it as? RelayCheck.Replaceables }
                    .kinds.keys
            assertEquals(setOf(AdvertisedRelayListEvent.KIND), kinds, "an indexer is judged on the relay list only")
            assertEquals(RelayVerdict.GOOD, done.verdict(noProfiles, RelayRole.INDEXER), "an indexer without the user's profile is fine")
            val bonus =
                done.relays
                    .getValue(noProfiles)
                    .perRole
                    .getValue(RelayRole.INDEXER)
                    .checks
                    .firstNotNullOf { it as? RelayCheck.Replaceables }
                    .optional
            assertEquals(mapOf(MetadataEvent.KIND to ReplaceableState.MISSING), bonus, "the profile is read as a bonus, not graded")

            val took = checkup.sendLatestLists(takes, RelayRole.INDEXER)
            assertEquals(SendListsResult(tried = 1, took = 1, notKept = 0), took)
            assertEquals(RelayVerdict.GOOD, checkup.state.value.verdict(takes, RelayRole.INDEXER), "read back after the send")
            assertEquals(took, checkup.state.value.sent[takes])

            val refused = checkup.sendLatestLists(refuses, RelayRole.INDEXER)
            assertEquals(1, refused.refused)
            assertTrue(refused.refusal?.contains("relay lists not welcome") == true, refused.toString())
            assertEquals(RelayVerdict.MISSING_DATA, checkup.state.value.verdict(refuses, RelayRole.INDEXER))
        }

    @Test
    fun republishWithNothingStaleSendsNothing() =
        runBlocking {
            val relay = relayUrl(8253)
            val subject = TestSubject(rig)
            val latest = subject.keys.sign(AdvertisedRelayListEvent.build(listOf(), createdAt = now - 60))
            rig.seed(relay, listOf(latest))
            subject.latest[AdvertisedRelayListEvent.KIND] = latest
            subject.lists[RelayRole.INDEXER] = listOf(relay)
            val checkup = RelayCheckup(subject, rig.scope, RelayCheckupTimeouts.FAST)
            checkup.start(setOf(RelayRole.INDEXER))
            checkup.await { it.phase == CheckupPhase.DONE }
            assertEquals(0, checkup.republishLatestLists().tried)
        }

    @Test
    fun aSnoozedProblemLeavesTheCountUntilItsVerdictChanges() =
        runBlocking {
            val full = relayUrl(8261)
            val partial = relayUrl(8262)
            val subject = TestSubject(rig)
            val notes = subject.notes(3)
            rig.seed(full, notes)
            rig.seed(partial, notes.take(2))
            subject.lists[RelayRole.OUTBOX] = listOf(full, partial)
            val checkup = RelayCheckup(subject, rig.scope, RelayCheckupTimeouts.FAST)
            checkup.start(setOf(RelayRole.OUTBOX))
            val done = checkup.await { it.phase == CheckupPhase.DONE }
            assertEquals(RelayVerdict.MISSING_DATA, done.verdict(partial))
            // Two outboxes is too few, but that is advice: the one problem is the partial copy.
            val problems = done.problemCount
            assertEquals(1, problems)

            checkup.snooze(partial, RelayRole.OUTBOX)
            assertTrue(checkup.state.value.isSnoozed(partial, RelayRole.OUTBOX))
            assertEquals(problems - 1, checkup.state.value.problemCount)
            // Snoozing a role the relay has no result for does nothing.
            checkup.snooze(partial, RelayRole.INBOX)
            assertEquals(1, checkup.state.value.snoozed.size)

            // Same verdict after a recheck: still snoozed.
            checkup.recheck(partial)
            checkup.await { it.isDone(partial) }
            assertEquals(RelayVerdict.MISSING_DATA, checkup.state.value.verdict(partial))
            assertTrue(checkup.state.value.isSnoozed(partial, RelayRole.OUTBOX))
            assertEquals(problems - 1, checkup.state.value.problemCount)

            // A different problem brings it back. A recheck replaces one whose result already shows.
            rig.modes[partial] = RelayMode.DEAD
            checkup.recheck(partial)
            val offline = checkup.await { it.isDone(partial) && it.verdict(partial) == RelayVerdict.OFFLINE }
            assertFalse(offline.isSnoozed(partial, RelayRole.OUTBOX))
            assertEquals(problems, offline.problemCount)
        }

    @Test
    fun aRunOfOneListKeepsTheOtherListsAsTheyWere() =
        runBlocking {
            val outbox = relayUrl(8271)
            val both = relayUrl(8272)
            val indexer = relayUrl(8273)
            val subject = TestSubject(rig)
            rig.seed(outbox, subject.notes(2))
            rig.seed(both, subject.notes(2))
            subject.lists[RelayRole.OUTBOX] = listOf(outbox, both)
            subject.lists[RelayRole.INDEXER] = listOf(both, indexer)
            val checkup = RelayCheckup(subject, rig.scope, RelayCheckupTimeouts.FAST)
            checkup.start(setOf(RelayRole.OUTBOX, RelayRole.INDEXER))
            val full = checkup.await { it.phase == CheckupPhase.DONE }
            assertEquals(RelayVerdict.GOOD, full.verdict(outbox))
            assertEquals(RelayVerdict.GOOD, full.verdict(both))

            // The outbox relay dies, but only the indexers are checked again: its verdict stays.
            // One of them is down too. The run can end before this thread reads its state, so the state it
            // starts with is caught as it is set, by a collector that runs on the thread that sets it.
            rig.modes[outbox] = RelayMode.DEAD
            rig.modes[indexer] = RelayMode.DEAD
            val firstRunning = async(Dispatchers.Unconfined) { checkup.await { it.phase == CheckupPhase.RUNNING } }
            checkup.start(setOf(RelayRole.INDEXER))
            val running = firstRunning.await()
            assertEquals(CheckupPhase.RUNNING, running.phase)
            assertTrue(running.isPartialRun)
            assertEquals(RelayVerdict.GOOD, running.verdict(outbox), "a list the run does not check keeps its verdicts while it runs")
            assertEquals(RelayVerdict.GOOD, running.verdict(both), "and so does a relay in both lists, for the other list")

            val after = checkup.await { it.phase == CheckupPhase.DONE }
            assertEquals(setOf(outbox, both, indexer), after.relays.keys)
            assertEquals(RelayVerdict.GOOD, after.verdict(outbox))
            assertEquals(RelayVerdict.GOOD, after.verdict(both))
            assertEquals(RelayVerdict.OFFLINE, after.verdict(indexer, RelayRole.INDEXER))
            assertEquals(
                setOf(RelayRole.OUTBOX, RelayRole.INDEXER),
                after.relays
                    .getValue(both)
                    .roles
                    .toSet(),
            )
            assertEquals(setOf(RelayRole.INDEXER), after.scope.toSet())
            // The summaries cover both lists; the indexer was checked after the outbox.
            assertEquals(setOf(RelayRole.OUTBOX, RelayRole.INDEXER), after.roles.map { it.role }.toSet())
            assertTrue(after.roleCheckedAt.getValue(RelayRole.INDEXER) >= after.roleCheckedAt.getValue(RelayRole.OUTBOX))
            // One offline relay out of the two it checked is not "your device is offline".
            assertEquals(null, after.failure)

            // A full run again replaces everything.
            checkup.start()
            val again = checkup.await { it.phase == CheckupPhase.DONE }
            assertEquals(RelayVerdict.OFFLINE, again.verdict(outbox))
        }

    @Test
    fun aStartInTheVeryUpdateThatSaysDoneIsNotDropped() =
        runBlocking {
            val relay = relayUrl(8276)
            val subject = TestSubject(rig)
            rig.seed(relay, subject.notes(2))
            subject.lists[RelayRole.OUTBOX] = listOf(relay)
            val checkup = RelayCheckup(subject, rig.scope, RelayCheckupTimeouts.FAST)
            // Unconfined: this resumes inside the run's last update, while its job is still active.
            val again =
                async(Dispatchers.Unconfined) {
                    checkup.state.first { it.phase == CheckupPhase.DONE }
                    // Hanging, so the second run is still going when its phase is read.
                    rig.modes[relay] = RelayMode.HANGING
                    checkup.start(setOf(RelayRole.OUTBOX))
                    checkup.state.value.phase
                }
            checkup.start(setOf(RelayRole.OUTBOX))
            assertEquals(CheckupPhase.RUNNING, withTimeout(60_000) { again.await() }, "the second start was ignored")
        }

    @Test
    fun aFirstRunOfOneListCoversOnlyThatList() =
        runBlocking {
            val outbox = relayUrl(8274)
            val indexer = relayUrl(8275)
            val subject = TestSubject(rig)
            subject.lists[RelayRole.OUTBOX] = listOf(outbox)
            subject.lists[RelayRole.INDEXER] = listOf(indexer)
            val checkup = RelayCheckup(subject, rig.scope, RelayCheckupTimeouts.FAST)
            checkup.start(setOf(RelayRole.INDEXER))
            val done = checkup.await { it.phase == CheckupPhase.DONE }
            assertEquals(setOf(indexer), done.relays.keys)
            assertEquals(listOf(RelayRole.INDEXER), done.roles.map { it.role })
        }
}
