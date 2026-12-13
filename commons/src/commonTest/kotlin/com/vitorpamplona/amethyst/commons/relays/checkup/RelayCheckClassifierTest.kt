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

import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import kotlinx.collections.immutable.persistentMapOf
import kotlin.test.Test
import kotlin.test.assertEquals

class RelayCheckClassifierTest {
    private val a = NormalizedRelayUrl("wss://a.com/")
    private val b = NormalizedRelayUrl("wss://b.com/")
    private val c = NormalizedRelayUrl("wss://c.com/")

    private fun connects(
        reach: RelayReach = RelayReach.CONNECTED,
        connectMs: Int? = 100,
        readMs: Long? = 200,
    ) = RelayCheck.Connects(reach, connectMs, readMs, RelayCheckClassifier.connectsStatus(reach, connectMs, readMs))

    private fun info(
        paid: Boolean = false,
        auth: Boolean = false,
    ) = RelayCheck.Info(Nip11RelayInformation(), null, paid, auth, null, CheckStatus.GOOD)

    private fun write(
        outcome: WriteOutcome,
        stranger: Boolean = false,
    ) = RelayCheck.Write(stranger, outcome, null, null, false, RelayCheckClassifier.writeStatus(outcome))

    private fun holds(
        found: Int,
        expected: Int,
        exact: Boolean = true,
    ) = RelayCheck.Holds(found, expected, exact, null, RelayCheckClassifier.holdsStatus(found, expected))

    private fun anonymous(
        shouldRefuse: Boolean,
        served: Int,
        refused: Boolean,
        holdsAny: Boolean? = true,
    ) = RelayCheck.Anonymous(shouldRefuse, served, null, RelayCheckClassifier.anonymousStatus(shouldRefuse, served, refused, holdsAny))

    @Test
    fun writeOutcomes() {
        val of = RelayCheckClassifier::writeOutcomeOf
        assertEquals(WriteOutcome.ACCEPTED, of(PublishResult(true, ""), null))
        assertEquals(WriteOutcome.AUTH_REQUIRED, of(PublishResult(false, "auth-required: log in"), null))
        assertEquals(WriteOutcome.RATE_LIMITED, of(PublishResult(false, "rate-limited: slow down"), null))
        assertEquals(WriteOutcome.POW, of(PublishResult(false, "pow: difficulty 28"), null))
        assertEquals(WriteOutcome.PAYMENT_REQUIRED, of(PublishResult(false, "restricted: pay to relay"), null))
        assertEquals(WriteOutcome.PAYMENT_REQUIRED, of(PublishResult(false, "blocked: not admitted"), true))
        assertEquals(WriteOutcome.RESTRICTED, of(PublishResult(false, "blocked: not on the whitelist"), false))
        assertEquals(WriteOutcome.REJECTED, of(PublishResult(false, "invalid: bad signature"), null))
        assertEquals(WriteOutcome.NO_ANSWER, of(PublishResult(false, PublishResult.NO_RESPONSE), null))
        assertEquals(WriteOutcome.UNREACHABLE, of(PublishResult(false, PublishResult.CANNOT_CONNECT_PREFIX + "dns"), null))
    }

    @Test
    fun reaches() {
        assertEquals(RelayReach.CONNECTED, RelayCheckClassifier.reachOf(null, "eose", 0))
        assertEquals(RelayReach.CONNECTED, RelayCheckClassifier.reachOf(null, null, 3))
        assertEquals(RelayReach.TIMEOUT, RelayCheckClassifier.reachOf(null, null, 0))
        assertEquals(RelayReach.AUTH_REQUIRED, RelayCheckClassifier.reachOf(null, "auth-refused:restricted", 0))
        assertEquals(RelayReach.REFUSED, RelayCheckClassifier.reachOf(null, "closed:blocked", 0))
        assertEquals(RelayReach.OFFLINE, RelayCheckClassifier.reachOf(null, "cannot:dns", 0))
        assertEquals(RelayReach.OFFLINE, RelayCheckClassifier.reachOf("refused", null, 0))
        assertEquals("blocked: go away", RelayCheckClassifier.messageOf("closed:blocked: go away"))
    }

    @Test
    fun replaceableStates() {
        assertEquals(ReplaceableState.MISSING, RelayCheckClassifier.replaceableStateOf(null, 100))
        assertEquals(ReplaceableState.STALE, RelayCheckClassifier.replaceableStateOf(50, 100))
        assertEquals(ReplaceableState.CURRENT, RelayCheckClassifier.replaceableStateOf(100, 100))
        assertEquals(ReplaceableState.CURRENT, RelayCheckClassifier.replaceableStateOf(200, 100))
    }

    @Test
    fun anonymousProbeStatuses() {
        // DM / private: serving anything is a leak; refusing, or serving nothing while holding some, is right.
        assertEquals(CheckStatus.BAD, RelayCheckClassifier.anonymousStatus(true, 3, false, true))
        assertEquals(CheckStatus.GOOD, RelayCheckClassifier.anonymousStatus(true, 0, true, null))
        assertEquals(CheckStatus.GOOD, RelayCheckClassifier.anonymousStatus(true, 0, false, true))
        assertEquals(CheckStatus.NOT_TESTED, RelayCheckClassifier.anonymousStatus(true, 0, false, false))
        // Outbox / key package: must serve what it holds.
        assertEquals(CheckStatus.GOOD, RelayCheckClassifier.anonymousStatus(false, 4, false, true))
        assertEquals(CheckStatus.WARN, RelayCheckClassifier.anonymousStatus(false, 0, true, true))
        assertEquals(CheckStatus.WARN, RelayCheckClassifier.anonymousStatus(false, 0, false, true))
        assertEquals(CheckStatus.GOOD, RelayCheckClassifier.anonymousStatus(false, 0, false, false))
        // A read that errored or timed out with nothing served proves nothing either way.
        assertEquals(CheckStatus.NOT_TESTED, RelayCheckClassifier.anonymousStatus(true, 0, false, true, finished = false))
        assertEquals(CheckStatus.NOT_TESTED, RelayCheckClassifier.anonymousStatus(false, 0, false, true, finished = false))
        // What it served before failing is still a leak.
        assertEquals(CheckStatus.BAD, RelayCheckClassifier.anonymousStatus(true, 2, false, true, finished = false))
    }

    @Test
    fun verdictsFromTheConnection() {
        val v = RelayCheckClassifier::verdictOf
        assertEquals(RelayVerdict.NOT_TESTED, v(RelayRole.OUTBOX, emptyList(), emptyList()))
        assertEquals(RelayVerdict.NOT_TESTED, v(RelayRole.OUTBOX, listOf(connects(RelayReach.BLOCKED)), emptyList()))
        assertEquals(RelayVerdict.OFFLINE, v(RelayRole.OUTBOX, listOf(connects(RelayReach.TIMEOUT)), emptyList()))
        assertEquals(RelayVerdict.NEEDS_LOGIN, v(RelayRole.OUTBOX, listOf(connects(RelayReach.AUTH_REQUIRED), info()), emptyList()))
        assertEquals(RelayVerdict.PAID, v(RelayRole.OUTBOX, listOf(connects(RelayReach.REFUSED), info(paid = true)), emptyList()))
        assertEquals(RelayVerdict.NEEDS_LOGIN, v(RelayRole.OUTBOX, listOf(connects(RelayReach.REFUSED), info(auth = true)), emptyList()))
        assertEquals(RelayVerdict.OFFLINE, v(RelayRole.OUTBOX, listOf(connects(RelayReach.REFUSED), info()), emptyList()))
        assertEquals(RelayVerdict.SLOW, v(RelayRole.TRUSTED, listOf(connects(connectMs = 3_000), info()), emptyList()))
        assertEquals(RelayVerdict.GOOD, v(RelayRole.TRUSTED, listOf(connects(), info()), emptyList()))
    }

    @Test
    fun verdictsFromWrites() {
        val v = RelayCheckClassifier::verdictOf
        val base = listOf(connects(), info())
        assertEquals(RelayVerdict.READ_ONLY, v(RelayRole.OUTBOX, base + write(WriteOutcome.RESTRICTED), emptyList()))
        assertEquals(RelayVerdict.PAID, v(RelayRole.OUTBOX, base + write(WriteOutcome.PAYMENT_REQUIRED), emptyList()))
        assertEquals(RelayVerdict.NEEDS_LOGIN, v(RelayRole.OUTBOX, base + write(WriteOutcome.AUTH_REQUIRED), emptyList()))
        assertEquals(RelayVerdict.SLOW, v(RelayRole.OUTBOX, base + write(WriteOutcome.RATE_LIMITED), emptyList()))
        // The user's own write does not count for roles the user does not write to.
        assertEquals(RelayVerdict.GOOD, v(RelayRole.INDEXER, base + write(WriteOutcome.RESTRICTED), emptyList()))
        // An inbox that refuses a stranger cannot be reached by strangers.
        assertEquals(RelayVerdict.READ_ONLY, v(RelayRole.INBOX, base, listOf(write(WriteOutcome.REJECTED, stranger = true))))
        assertEquals(RelayVerdict.GOOD, v(RelayRole.INBOX, base, listOf(write(WriteOutcome.ACCEPTED, stranger = true))))
    }

    @Test
    fun verdictsFromContentAndPrivacy() {
        val v = RelayCheckClassifier::verdictOf
        val base = listOf(connects(), info())
        assertEquals(RelayVerdict.LEAKY, v(RelayRole.DM_INBOX, base, listOf(holds(5, 5), anonymous(true, 5, false))))
        assertEquals(RelayVerdict.GOOD, v(RelayRole.DM_INBOX, base, listOf(holds(5, 5), anonymous(true, 0, true))))
        assertEquals(RelayVerdict.NEEDS_LOGIN, v(RelayRole.OUTBOX, base, listOf(anonymous(false, 0, true))))
        assertEquals(RelayVerdict.MISSING_DATA, v(RelayRole.OUTBOX, base, listOf(holds(3, 5))))
        // An estimate alone never makes a verdict.
        assertEquals(RelayVerdict.GOOD, v(RelayRole.OUTBOX, base, listOf(holds(5, 5), holds(10, 50, exact = false))))
        val stale = RelayCheck.Replaceables(persistentMapOf(0 to ReplaceableState.CURRENT, 10002 to ReplaceableState.STALE), CheckStatus.WARN)
        assertEquals(RelayVerdict.STALE, v(RelayRole.INDEXER, base, listOf(stale)))
        val missing = RelayCheck.Replaceables(persistentMapOf(0 to ReplaceableState.MISSING, 10002 to ReplaceableState.STALE), CheckStatus.WARN)
        assertEquals(RelayVerdict.MISSING_DATA, v(RelayRole.INDEXER, base, listOf(missing)))
        assertEquals(RelayVerdict.MISSING_DATA, v(RelayRole.SEARCH, base, listOf(RelayCheck.Search(true, false, CheckStatus.WARN))))
        assertEquals(RelayVerdict.GOOD, v(RelayRole.SEARCH, base, listOf(RelayCheck.Search(true, false, CheckStatus.NOT_TESTED))))
        assertEquals(RelayVerdict.MISSING_DATA, v(RelayRole.PROXY, base, listOf(RelayCheck.Sample(0, CheckStatus.WARN))))
    }

    @Test
    fun roleSummaries() {
        val good = { _: NormalizedRelayUrl -> RelayVerdict.GOOD }
        RelayCheckClassifier.roleSummaryOf(RelayRole.OUTBOX, emptyList(), good).let {
            assertEquals(RoleCountAdvice.EMPTY, it.advice)
            assertEquals(3, it.toAdd)
            assertEquals(CheckStatus.BAD, it.status)
        }
        RelayCheckClassifier.roleSummaryOf(RelayRole.INDEXER, emptyList(), good).let { assertEquals(CheckStatus.WARN, it.status) }
        RelayCheckClassifier.roleSummaryOf(RelayRole.OUTBOX, listOf(a, b, c)) { if (it == c) RelayVerdict.OFFLINE else RelayVerdict.SLOW }.let {
            assertEquals(RoleCountAdvice.TOO_FEW, it.advice)
            assertEquals(2, it.healthy)
            assertEquals(1, it.toAdd)
        }
        RelayCheckClassifier.roleSummaryOf(RelayRole.OUTBOX, listOf(a, b, c), good).let { assertEquals(RoleCountAdvice.OK, it.advice) }
        val four = listOf(a, b, c, NormalizedRelayUrl("wss://d.com/"))
        assertEquals(RoleCountAdvice.MORE_THAN_IDEAL, RelayCheckClassifier.roleSummaryOf(RelayRole.INBOX, four, good).advice)
        assertEquals(RoleCountAdvice.OK, RelayCheckClassifier.roleSummaryOf(RelayRole.INDEXER, four, good).advice)
        assertEquals(RoleCountAdvice.OK, RelayCheckClassifier.roleSummaryOf(RelayRole.PROXY, emptyList(), good).advice)
        // Still running: no count advice yet.
        RelayCheckClassifier.roleSummaryOf(RelayRole.OUTBOX, listOf(a)) { null }.let {
            assertEquals(RoleCountAdvice.OK, it.advice)
            assertEquals(CheckStatus.RUNNING, it.status)
        }
    }

    @Test
    fun findabilityRows() {
        val row = RelayCheckClassifier.findabilityRowOf(10002, mapOf(a to ReplaceableState.CURRENT, b to ReplaceableState.STALE, c to ReplaceableState.MISSING))
        assertEquals(1, row.upToDate)
        assertEquals(3, row.total)
        assertEquals(listOf(b), row.stale)
        assertEquals(listOf(c), row.missing)
        assertEquals(CheckStatus.WARN, row.status)
        assertEquals(CheckStatus.BAD, RelayCheckClassifier.findabilityRowOf(0, mapOf(a to ReplaceableState.STALE)).status)
        assertEquals(CheckStatus.GOOD, RelayCheckClassifier.findabilityRowOf(0, mapOf(a to ReplaceableState.CURRENT)).status)
        assertEquals(CheckStatus.NOT_TESTED, RelayCheckClassifier.findabilityRowOf(0, emptyMap()).status)
    }
}
