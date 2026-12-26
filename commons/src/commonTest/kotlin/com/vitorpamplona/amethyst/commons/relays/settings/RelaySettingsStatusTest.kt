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
package com.vitorpamplona.amethyst.commons.relays.settings

import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRoleResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.SnoozedProblem
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.collections.immutable.toImmutableSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RelaySettingsStatusTest {
    private val a = NormalizedRelayUrl("wss://a.example/")
    private val b = NormalizedRelayUrl("wss://b.example/")
    private val c = NormalizedRelayUrl("wss://c.example/")
    private val d = NormalizedRelayUrl("wss://d.example/")
    private val home = NormalizedRelayUrl("ws://192.168.1.10:4869/")

    private fun checkup(vararg verdicts: Triple<NormalizedRelayUrl, RelayRole, RelayVerdict>) =
        RelayCheckupState(
            relays =
                verdicts
                    .groupBy { it.first }
                    .mapValues { (relay, found) ->
                        RelayResult(
                            relay = relay,
                            roles = found.map { it.second }.toImmutableSet(),
                            perRole = found.associate { it.second to RelayRoleResult(it.second, it.third) }.toImmutableMap(),
                        )
                    }.toImmutableMap(),
        )

    private fun status(
        job: RelayJob,
        relays: List<NormalizedRelayUrl>,
        checkup: RelayCheckupState = RelayCheckupState(),
        defaults: Set<NormalizedRelayUrl> = emptySet(),
    ) = relayJobStatus(job, relays, defaults, checkup)

    @Test
    fun everyRoleHasOneJob() {
        assertEquals(RelayRole.entries.toSet(), RelayJob.entries.mapNotNull { it.role }.toSet())
        assertEquals(RelayRole.entries.size, RelayJob.entries.count { it.role != null })
    }

    @Test
    fun everyJobIsSavedByExactlyOneUnit() = assertEquals(RelayJob.entries.toList(), RelayListUnit.entries.flatMap { it.jobs }.sorted())

    @Test
    fun emptyLists() {
        assertEquals(RelayJobStatus.Missing, status(RelayJob.DM_INBOX, emptyList()))
        assertEquals(RelayJobStatus.Defaults, status(RelayJob.SEARCH, emptyList(), defaults = setOf(a)))
        assertEquals(RelayJobStatus.Optional, status(RelayJob.PRIVATE_HOME, emptyList()))
        assertEquals(RelayJobStatus.Optional, status(RelayJob.LOCAL, emptyList()))
        assertEquals(RelayJobStatus.Off, status(RelayJob.PROXY, emptyList()))
    }

    @Test
    fun countsAgainstTheAdvice() {
        assertEquals(RelayJobStatus.RoomFor(1), status(RelayJob.INBOX, listOf(a, b)))
        assertEquals(RelayJobStatus.Count(3), status(RelayJob.INBOX, listOf(a, b, c)))
        assertEquals(RelayJobStatus.MoreThanNeeded(4, 3), status(RelayJob.INBOX, listOf(a, b, c, d)))
        assertEquals(RelayJobStatus.Count(4), status(RelayJob.SEARCH, listOf(a, b, c, d)))
        assertEquals(RelayJobStatus.Count(1), status(RelayJob.BLOCKED, listOf(a)))
    }

    @Test
    fun problemsComeBeforeCounts() {
        val one = checkup(Triple(a, RelayRole.INBOX, RelayVerdict.OFFLINE))
        assertEquals(RelayJobStatus.Problems(1, RelayVerdict.OFFLINE), status(RelayJob.INBOX, listOf(a, b), one))

        val two = checkup(Triple(a, RelayRole.INBOX, RelayVerdict.OFFLINE), Triple(b, RelayRole.INBOX, RelayVerdict.PAID))
        assertEquals(2, (status(RelayJob.INBOX, listOf(a, b), two) as RelayJobStatus.Problems).count)
    }

    @Test
    fun workingNeedsEveryRelayChecked() {
        val some = checkup(Triple(a, RelayRole.INBOX, RelayVerdict.GOOD), Triple(b, RelayRole.INBOX, RelayVerdict.GOOD))
        assertEquals(RelayJobStatus.Count(3), status(RelayJob.INBOX, listOf(a, b, c), some))
        val all = checkup(Triple(a, RelayRole.INBOX, RelayVerdict.GOOD), Triple(b, RelayRole.INBOX, RelayVerdict.GOOD), Triple(c, RelayRole.INBOX, RelayVerdict.GOOD))
        assertEquals(RelayJobStatus.Working, status(RelayJob.INBOX, listOf(a, b, c), all))
    }

    @Test
    fun aKeptProblemAndARemovedRelayAreNoIssue() {
        val offline = checkup(Triple(a, RelayRole.INBOX, RelayVerdict.OFFLINE))
        assertEquals(listOf(a), relayIssues(mapOf(RelayJob.INBOX to listOf(a)), offline).map { it.relay })
        assertTrue(relayIssues(mapOf(RelayJob.INBOX to listOf(b)), offline).isEmpty())

        val kept = offline.copy(snoozed = persistentSetOf(SnoozedProblem(a, RelayRole.INBOX, RelayVerdict.OFFLINE)))
        assertTrue(relayIssues(mapOf(RelayJob.INBOX to listOf(a)), kept).isEmpty())
    }

    @Test
    fun missingJobsLeaveOutDefaultsAndOptionalOnes() {
        val missing = missingJobs(emptyMap(), mapOf(RelayJob.SEARCH to setOf(a), RelayJob.INDEXER to setOf(a)))
        assertEquals(listOf(RelayJob.OUTBOX, RelayJob.INBOX, RelayJob.DM_INBOX, RelayJob.KEY_PACKAGE), missing)
    }

    @Test
    fun suggestionsLeaveOutTakenBlockedAndBrokenRelays() {
        val defaults = RelayJob.INBOX.defaults.toList()
        val lists =
            mapOf(
                RelayJob.INBOX to listOf(defaults[0]),
                RelayJob.OUTBOX to listOf(a, b),
                RelayJob.BLOCKED to listOf(defaults[1]),
            )
        val offers = relaySuggestions(RelayJob.INBOX, lists, checkup(Triple(b, RelayRole.OUTBOX, RelayVerdict.OFFLINE)))

        assertEquals(RelaySuggestion(a, alreadyYours = true), offers.first())
        assertFalse(offers.any { it.relay == defaults[0] || it.relay == defaults[1] || it.relay == b })
    }

    @Test
    fun aPublicRelayIsNotOfferedForSearchAndALocalOneNotForOthers() {
        val lists = mapOf(RelayJob.OUTBOX to listOf(a))
        assertFalse(relaySuggestions(RelayJob.SEARCH, lists, RelayCheckupState()).any { it.relay == a })

        assertTrue(RelayJob.LOCAL.offers(home))
        assertFalse(RelayJob.OUTBOX.offers(home))
        assertFalse(RelayJob.LOCAL.offers(a))
    }

    @Test
    fun relaysWithProblemsComeFirstAndBlockedOnesAreNotInUse() {
        val lists =
            mapOf(
                RelayJob.OUTBOX to listOf(a, b),
                RelayJob.INBOX to listOf(a),
                RelayJob.BLOCKED to listOf(c),
            )
        val relays = relaysInUse(lists, checkup(Triple(b, RelayRole.OUTBOX, RelayVerdict.OFFLINE)))

        assertEquals(listOf(b, a), relays.map { it.relay })
        assertEquals(listOf(RelayJob.OUTBOX, RelayJob.INBOX), relays[1].jobs)
    }
}
