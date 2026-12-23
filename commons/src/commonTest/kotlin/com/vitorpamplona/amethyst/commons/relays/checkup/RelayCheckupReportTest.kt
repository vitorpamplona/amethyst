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
package com.vitorpamplona.amethyst.commons.relays.checkup

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.collections.immutable.toImmutableSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RelayCheckupReportTest {
    private val dead = NormalizedRelayUrl("wss://dead.com/")
    private val wot = NormalizedRelayUrl("wss://wot.com/")
    private val leaky = NormalizedRelayUrl("wss://leaky.com/")
    private val good = NormalizedRelayUrl("wss://good.com/")
    private val indexer = NormalizedRelayUrl("wss://indexer.com/")

    private fun result(
        relay: NormalizedRelayUrl,
        vararg roles: Pair<RelayRole, RelayVerdict>,
        checks: List<RelayCheck> = emptyList(),
    ) = RelayResult(
        relay = relay,
        roles = roles.map { it.first }.toImmutableSet(),
        phase = RelayCheckPhase.DONE,
        perRole = roles.associate { (role, verdict) -> role to RelayRoleResult(role, verdict, checks.toImmutableList()) }.toImmutableMap(),
    )

    private fun state(
        vararg results: RelayResult,
        findability: List<FindabilityRow> = emptyList(),
        snoozed: Set<SnoozedProblem> = emptySet(),
    ) = RelayCheckupState(
        phase = CheckupPhase.DONE,
        relays = results.associateBy { it.relay }.toImmutableMap(),
        findability = findability.toImmutableList(),
        snoozed = snoozed.toImmutableSet(),
    )

    @Test
    fun aTrustBasedInboxIsANoteNotAProblem() {
        listOf(RelayVerdict.TRUSTED_ONLY, RelayVerdict.STRANGERS_PAY, RelayVerdict.SLOW, RelayVerdict.PARTIAL_INDEX, RelayVerdict.NOT_PRIVATE, RelayVerdict.NO_DELETE).forEach { verdict ->
            assertEquals(ReportTier.NOTE, verdict.tier(), verdict.name)
            assertEquals(CheckStatus.GOOD, verdict.status, verdict.name)
            assertTrue(RelayCheckClassifier.isHealthy(verdict), verdict.name)
        }
        val s = state(result(wot, RelayRole.OUTBOX to RelayVerdict.GOOD, RelayRole.INBOX to RelayVerdict.TRUSTED_ONLY))
        assertEquals(0, s.problemCount)
        assertEquals(0, s.fixCount())
        val entry = s.entries().single()
        assertEquals(ReportTier.NOTE, entry.tier)
        assertEquals(listOf(RelayRole.INBOX), entry.issues.map { it.role })
        // Its own report leads with the note, not the plain "Good" of its outbox.
        assertEquals(RelayVerdict.TRUSTED_ONLY, entry.result.worst)
    }

    @Test
    fun eachRelayShowsOnceInItsMostUrgentGroup() {
        val s =
            state(
                result(dead, RelayRole.OUTBOX to RelayVerdict.OFFLINE, RelayRole.INBOX to RelayVerdict.OFFLINE, RelayRole.DM_INBOX to RelayVerdict.OFFLINE),
                result(leaky, RelayRole.INBOX to RelayVerdict.TRUSTED_ONLY, RelayRole.PRIVATE_HOME to RelayVerdict.LEAKY),
                result(good, RelayRole.OUTBOX to RelayVerdict.GOOD),
            )
        val entries = s.entries()
        assertEquals(listOf(leaky, dead, good), entries.map { it.relay })
        assertEquals(listOf(ReportTier.FIX, ReportTier.NO_ANSWER, ReportTier.FINE), entries.map { it.tier })
        // An offline relay in three lists is one relay that didn't respond, listing all three.
        assertEquals(3, entries[1].issues.size)
        assertEquals(1, s.fixCount())
    }

    @Test
    fun anEmptyPrivateHomeIsASuggestionNotAProblem() {
        val empty = { role: RelayRole -> RelayCheckClassifier.roleSummaryOf(role, emptyList()) { null } }
        val s = RelayCheckupState(roles = listOf(empty(RelayRole.PRIVATE_HOME)).toImmutableList())
        assertEquals(0, s.fixCount())
        assertEquals(0, s.problemCount)
        assertEquals(listOf(RelayRole.PRIVATE_HOME), s.optionalEmptyRoles().map { it.role })

        val dms = RelayCheckupState(roles = listOf(empty(RelayRole.DM_INBOX)).toImmutableList())
        assertEquals(1, dms.fixCount())
        assertTrue(dms.optionalEmptyRoles().isEmpty())
    }

    @Test
    fun aKeptProblemAndAListsGapTheProfileRowCoversAreNotSaidAgain() {
        val missing = RelayCheck.Replaceables(mapOf(10002 to ReplaceableState.MISSING).toImmutableMap(), CheckStatus.WARN)
        val s =
            state(
                result(indexer, RelayRole.INDEXER to RelayVerdict.MISSING_DATA, checks = listOf(missing)),
                result(dead, RelayRole.OUTBOX to RelayVerdict.OFFLINE),
                findability = listOf(FindabilityRow(10002, 1, 2, persistentListOf(), persistentListOf(indexer), CheckStatus.WARN)),
                snoozed = setOf(SnoozedProblem(dead, RelayRole.OUTBOX, RelayVerdict.OFFLINE)),
            )
        assertTrue(s.listsOutdated)
        assertEquals(setOf(indexer), s.listsOutdatedOn)
        assertEquals(ReportTier.FINE, s.entries().first { it.relay == indexer }.tier, "the profile row says it once")
        assertEquals(ReportTier.FINE, s.entries().first { it.relay == dead }.tier, "the user kept it")
        assertEquals(1, s.fixCount(), "just the profile row")
    }

    @Test
    fun removingNeverEmptiesAList() {
        val lists =
            mapOf(
                RelayRole.OUTBOX to listOf(dead, good),
                RelayRole.INBOX to listOf(dead),
                RelayRole.SEARCH to listOf(good),
            )
        val plan = removalPlan(setOf(dead)) { lists[it].orEmpty() }
        assertEquals(mapOf(RelayRole.OUTBOX to setOf(dead)), plan.removals)
        assertEquals(mapOf(RelayRole.INBOX to setOf(dead)), plan.keptLast)
        assertEquals(setOf(dead), plan.relays)
        assertEquals(setOf(dead), RemovalResult(plan, failed = emptySet()).removed)
        assertEquals(emptySet(), RemovalResult(plan, failed = setOf(RelayRole.OUTBOX)).removed)
        assertTrue(removalPlan(setOf(dead)) { if (it == RelayRole.INBOX) listOf(dead) else emptyList() }.isEmpty)
    }
}
