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
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupEngine
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayReach
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRoleResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.ReplaceableState
import com.vitorpamplona.amethyst.commons.relays.checkup.RoleExpectations
import com.vitorpamplona.amethyst.commons.relays.checkup.StrangerProbes
import com.vitorpamplona.amethyst.commons.relays.checkup.WriteOutcome
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.OptionalAuthPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PassThroughPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The [RelayCheckupEngine] paths `RelayCheckupEngineTest` leaves out, against in-process geode
 * relays: private storage behind a login, key package freshness, NIP-50 search, the PAID /
 * READ_ONLY / OFFLINE verdicts, NIP-77 against its paging fallback, the HOLDS_CAP truncation,
 * the lookup of ids NIP-77 names that the app does not know, and a recheck reusing the siblings
 * a recent run read.
 */
class RelayCheckupEnginePathsTest {
    private val rig = RelayRig()
    private val subject = TestSubject(rig)
    private val engine = RelayCheckupEngine(subject)
    private val now = TimeUtils.now()

    @AfterTest
    fun teardown() = rig.close()

    private suspend fun check(
        relay: NormalizedRelayUrl,
        role: RelayRole,
        reuseRecent: Boolean = false,
    ): RelayResult = withTimeout(120_000) { engine.newRun(reuseRecent).use { engine.checkRelay(it, relay, setOf(role)) } }

    private fun RelayResult.role(role: RelayRole): RelayRoleResult = perRole.getValue(role)

    private fun RelayResult.ownWrite(): RelayCheck.Write? = common.firstNotNullOfOrNull { (it as? RelayCheck.Write)?.takeIf { w -> !w.asStranger } }

    private suspend fun notes(
        count: Int,
        from: Int = 0,
    ): List<Event> = (from until from + count).map { subject.note("note $it", now - 60 - it * 10L) }

    /**
     * Serves the private kinds only to their author, logged in: a REQ for them must name only
     * authors who authenticated. Anything else to anyone. (Any login would not do: the Checkup
     * also reads as a stranger who logged in with its own key, and a relay serving it is LEAKY.)
     */
    private class PrivateNeedsLogin(
        relay: NormalizedRelayUrl,
    ) : OptionalAuthPolicy(relay) {
        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> {
            val private = cmd.filters.filter { f -> f.kinds?.any { it == DraftWrapEvent.KIND || it == AppSpecificDataEvent.KIND } == true }
            val forTheirAuthor = private.all { f -> f.authors?.let { it.isNotEmpty() && authenticatedUsers.containsAll(it) } == true }
            return if (forTheirAuthor) PolicyResult.Accepted(cmd) else PolicyResult.Rejected("auth-required: private events are for their author")
        }
    }

    private suspend fun privateEvents(): List<Event> =
        listOf(
            subject.note("draft", now - 300, DraftWrapEvent.KIND, arrayOf(arrayOf("d", "draft-1"))),
            subject.note("settings", now - 200, AppSpecificDataEvent.KIND, arrayOf(arrayOf("d", "amethyst"))),
        )

    @Test
    fun privateHomeBehindALoginIsGoodAndServesTheUserAfterLogin() =
        runBlocking {
            val home = relayUrl(8101)
            rig.policy(home) { PrivateNeedsLogin(home) }
            val events = privateEvents()
            rig.seed(home, events)
            subject.own = events
            subject.lists[RelayRole.PRIVATE_HOME] = listOf(home)

            val result = check(home, RelayRole.PRIVATE_HOME)
            val role = result.role(RelayRole.PRIVATE_HOME)
            assertEquals(RelayVerdict.GOOD, role.verdict, role.toString())
            val anonymous = role.checks.firstNotNullOf { it as? RelayCheck.Anonymous }
            assertTrue(anonymous.shouldRefuse)
            assertEquals(0, anonymous.served)
            assertTrue(anonymous.refusedMessage?.contains("auth-required") == true, anonymous.toString())
            assertEquals(CheckStatus.GOOD, anonymous.status)
            // Logged in, the relay hands back both private events: what the app holds.
            val holds = assertNotNull(role.holds)
            assertEquals(2, holds.found)
            assertEquals(2, holds.expected)
            assertEquals(WriteOutcome.ACCEPTED, result.ownWrite()?.outcome)
        }

    @Test
    fun privateHomeServingStrangersIsLeaky() =
        runBlocking {
            val home = relayUrl(8102)
            val events = privateEvents()
            rig.seed(home, events)
            subject.own = events
            subject.lists[RelayRole.PRIVATE_HOME] = listOf(home)

            val role = check(home, RelayRole.PRIVATE_HOME).role(RelayRole.PRIVATE_HOME)
            assertEquals(RelayVerdict.LEAKY, role.verdict, role.toString())
            // The two private events, plus the run's own private-storage probe it reads back as anyone.
            assertEquals(3, role.checks.firstNotNullOf { it as? RelayCheck.Anonymous }.served)
        }

    @Test
    fun keyPackageRelaysAreJudgedByTheNewestKeyPackage() =
        runBlocking {
            val current = relayUrl(8111)
            val stale = relayUrl(8112)
            val missing = relayUrl(8113)
            val old = subject.note("kp v1", now - 3_600, KeyPackageEvent.KIND, arrayOf(arrayOf("d", "slot")))
            val newest = subject.note("kp v2", now - 60, KeyPackageEvent.KIND, arrayOf(arrayOf("d", "slot")))
            rig.seed(current, listOf(newest))
            rig.seed(stale, listOf(old))
            subject.latest[KeyPackageEvent.KIND] = newest
            subject.lists[RelayRole.KEY_PACKAGE] = listOf(current, stale, missing)

            fun stateOf(result: RelayResult) =
                result
                    .role(RelayRole.KEY_PACKAGE)
                    .checks
                    .firstNotNullOf { it as? RelayCheck.Replaceables }
                    .kinds[KeyPackageEvent.KIND]

            val good = check(current, RelayRole.KEY_PACKAGE)
            assertEquals(RelayVerdict.GOOD, good.role(RelayRole.KEY_PACKAGE).verdict, good.toString())
            assertEquals(ReplaceableState.CURRENT, stateOf(good))

            val old2 = check(stale, RelayRole.KEY_PACKAGE)
            assertEquals(RelayVerdict.STALE, old2.role(RelayRole.KEY_PACKAGE).verdict, old2.toString())
            assertEquals(ReplaceableState.STALE, stateOf(old2))

            val none = check(missing, RelayRole.KEY_PACKAGE)
            assertEquals(RelayVerdict.MISSING_DATA, none.role(RelayRole.KEY_PACKAGE).verdict, none.toString())
            assertEquals(ReplaceableState.MISSING, stateOf(none))
            // Key package relays must serve them to anyone: the current one did.
            assertEquals(
                CheckStatus.GOOD,
                good
                    .role(RelayRole.KEY_PACKAGE)
                    .checks
                    .firstNotNullOf { it as? RelayCheck.Anonymous }
                    .status,
            )
        }

    @Test
    fun aSearchRelayIsJudgedOnSearchingNotOnFindingTheUser() =
        runBlocking {
            val finds = relayUrl(8121)
            val empty = relayUrl(8122)
            val noNip50 = relayUrl(8123)
            val profile = subject.keys.sign(MetadataEvent.newUser(name = "alicewonder", createdAt = now - 60))
            val someoneElse = NostrSignerInternal(KeyPair()).sign(MetadataEvent.newUser(name = "alicewonder", createdAt = now - 60))
            rig.seed(finds, listOf(profile))
            rig.seed(empty, listOf(someoneElse))
            subject.latest[MetadataEvent.KIND] = profile
            subject.nips[finds] = listOf("1", "50")
            subject.nips[empty] = listOf("1", "50")
            subject.lists[RelayRole.SEARCH] = listOf(finds, empty, noNip50)

            val found = check(finds, RelayRole.SEARCH).role(RelayRole.SEARCH)
            val search = found.checks.firstNotNullOf { it as? RelayCheck.Search }
            assertTrue(search.supportsNip50)
            assertTrue(search.foundUser, found.toString())
            assertEquals(RelayVerdict.GOOD, found.verdict)

            val notFound = check(empty, RelayRole.SEARCH).role(RelayRole.SEARCH)
            val miss = notFound.checks.firstNotNullOf { it as? RelayCheck.Search }
            assertFalse(miss.foundUser, "another user of the same name is not the user")
            assertEquals(CheckStatus.GOOD, miss.status, "it searched: finding the user is a bonus")
            assertEquals(RelayVerdict.GOOD, notFound.verdict)
            val bonus = notFound.checks.firstNotNullOf { it as? RelayCheck.Replaceables }
            assertTrue(bonus.kinds.isEmpty(), "nothing required")
            assertEquals(ReplaceableState.MISSING, bonus.optional[MetadataEvent.KIND])

            val unsupported = check(noNip50, RelayRole.SEARCH).role(RelayRole.SEARCH)
            val none = unsupported.checks.firstNotNullOf { it as? RelayCheck.Search }
            assertFalse(none.supportsNip50)
            assertEquals(CheckStatus.BAD, none.status)
            assertEquals(RelayVerdict.MISSING_DATA, unsupported.verdict)
        }

    @Test
    fun searchIsStillTestedWhenTheAppKnowsNoName() =
        runBlocking {
            val relay = relayUrl(8124)
            subject.nips[relay] = listOf("50")
            subject.lists[RelayRole.SEARCH] = listOf(relay)
            val result = check(relay, RelayRole.SEARCH)
            val role = result.role(RelayRole.SEARCH)
            assertEquals(CheckStatus.GOOD, role.checks.firstNotNullOf { it as? RelayCheck.Search }.status, result.evidence.toString())
            assertTrue(result.evidence.any { "\"search\":\"${RoleExpectations.FALLBACK_SEARCH_TERM}\"" in it.sent }, result.evidence.toString())
            assertEquals(RelayVerdict.GOOD, role.verdict)
        }

    @Test
    fun aRelayThatWantsPaymentToWriteIsPaid() =
        runBlocking {
            val paid = relayUrl(8131)
            rig.policy(paid) { RefuseWrites("restricted: pay to write here") }
            subject.infos[paid] = Nip11RelayInformation(limitation = Nip11RelayInformation.RelayInformationLimitation(payment_required = true), payments_url = "https://pay.example/")
            subject.lists[RelayRole.OUTBOX] = listOf(paid)

            val result = check(paid, RelayRole.OUTBOX)
            assertEquals(RelayVerdict.PAID, result.role(RelayRole.OUTBOX).verdict, result.toString())
            assertEquals(WriteOutcome.PAYMENT_REQUIRED, result.ownWrite()?.outcome)
            val info = result.common.firstNotNullOf { it as? RelayCheck.Info }
            assertTrue(info.paid)
            assertEquals("https://pay.example/", info.paymentsUrl)
        }

    @Test
    fun aRelayThatRefusesTheUsersWritesIsReadOnly() =
        runBlocking {
            val readOnly = relayUrl(8132)
            rig.policy(readOnly) { RefuseWrites("blocked: this relay is read-only") }
            subject.lists[RelayRole.OUTBOX] = listOf(readOnly)

            val result = check(readOnly, RelayRole.OUTBOX)
            assertEquals(RelayVerdict.READ_ONLY, result.role(RelayRole.OUTBOX).verdict, result.toString())
            // `blocked:` alone says nothing about who may post: a plain refusal, still read-only.
            assertEquals(WriteOutcome.REJECTED, result.ownWrite()?.outcome)
            assertEquals("blocked: this relay is read-only", result.ownWrite()?.message)
        }

    @Test
    fun aRelayThatRefusesConnectionsIsOfflineAndGetsNoWrite() =
        runBlocking {
            val dead = relayUrl(8133)
            rig.modes[dead] = RelayMode.DEAD
            subject.lists[RelayRole.OUTBOX] = listOf(dead)

            val result = check(dead, RelayRole.OUTBOX)
            assertEquals(RelayVerdict.OFFLINE, result.role(RelayRole.OUTBOX).verdict, result.toString())
            assertEquals(RelayReach.OFFLINE, result.common.firstNotNullOf { it as? RelayCheck.Connects }.reach)
            assertNull(result.ownWrite(), "nothing is written to a relay that did not answer")
            assertNull(result.role(RelayRole.OUTBOX).holds)
        }

    /** Like purplepag.es: a filter has to name its kinds. */
    private class KindsRequired : PassThroughPolicy() {
        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> = if (cmd.filters.any { it.kinds.isNullOrEmpty() }) PolicyResult.Rejected("blocked: filters must specify at least one kind") else PolicyResult.Accepted(cmd)
    }

    @Test
    fun anIndexerThatWantsKindsInEveryFilterIsUp() =
        runBlocking {
            val indexer = relayUrl(8135)
            rig.policy(indexer) { KindsRequired() }
            val profile = subject.keys.sign(MetadataEvent.newUser(name = "alice", createdAt = now - 60))
            rig.seed(indexer, listOf(profile))
            subject.latest[MetadataEvent.KIND] = profile
            subject.lists[RelayRole.INDEXER] = listOf(indexer)

            val result = check(indexer, RelayRole.INDEXER)
            assertEquals(RelayReach.CONNECTED, result.common.firstNotNullOf { it as? RelayCheck.Connects }.reach, result.evidence.toString())
            assertTrue(result.evidence.none { "at least one kind" in it.received }, result.evidence.toString())
            assertTrue(result.role(RelayRole.INDEXER).verdict != RelayVerdict.OFFLINE, result.toString())
        }

    /** search.nos.today: "error: search filter is required" for any REQ without a NIP-50 search. */
    private class SearchOnly : PassThroughPolicy() {
        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> = if (cmd.filters.any { it.search.isNullOrBlank() }) PolicyResult.Rejected("error: search filter is required") else PolicyResult.Accepted(cmd)
    }

    @Test
    fun aSearchOnlyRelayIsUp() =
        runBlocking {
            val search = relayUrl(8136)
            rig.policy(search) { SearchOnly() }
            val profile = subject.keys.sign(MetadataEvent.newUser(name = "alice", createdAt = now - 60))
            rig.seed(search, listOf(profile))
            subject.latest[MetadataEvent.KIND] = profile
            subject.lists[RelayRole.SEARCH] = listOf(search)

            val result = check(search, RelayRole.SEARCH)
            assertEquals(RelayReach.CONNECTED, result.common.firstNotNullOf { it as? RelayCheck.Connects }.reach, result.evidence.toString())
            assertTrue(result.role(RelayRole.SEARCH).verdict != RelayVerdict.OFFLINE, result.toString())
            // Asked only the way the app uses a search relay: every REQ carries a NIP-50 search.
            val reqs = result.evidence.filter { "\"REQ\"" in it.sent }
            assertTrue(reqs.isNotEmpty() && reqs.all { "\"search\"" in it.sent }, result.evidence.toString())
            val profileState = result.role(RelayRole.SEARCH).checks.firstNotNullOf { it as? RelayCheck.Replaceables }
            assertEquals(ReplaceableState.CURRENT, profileState.optional[MetadataEvent.KIND], result.toString())
        }

    /** search.nos.today: answers a search by name, and never ends one limited to an author. */
    private class StuckOnAuthorSearch : PassThroughPolicy() {
        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> = if (cmd.filters.any { it.search != null && it.authors != null }) PolicyResult.Rejected("error: timeout") else PolicyResult.Accepted(cmd)
    }

    @Test
    fun aSearchRelayIsNotAskedToSearchOneAuthor() =
        runBlocking {
            val search = relayUrl(8137)
            rig.policy(search) { StuckOnAuthorSearch() }
            subject.latest[MetadataEvent.KIND] = subject.keys.sign(MetadataEvent.newUser(name = "alice", createdAt = now - 60))
            subject.nips[search] = listOf("1", "50")
            subject.lists[RelayRole.SEARCH] = listOf(search)

            val result = check(search, RelayRole.SEARCH)
            assertEquals(RelayVerdict.GOOD, result.role(RelayRole.SEARCH).verdict, result.evidence.toString())
            assertEquals(1, result.evidence.count { "\"REQ\"" in it.sent }, "the connect read is the search: asked once")
        }

    /** nostr.wine: a REQ naming no kind could match private notes, so it needs a login and gets refused. */
    @Test
    fun aRelayFeedIsSampledWithTheKindsItsFeedAsksFor() =
        runBlocking {
            val feed = relayUrl(8138)
            rig.policy(feed) { KindsRequired() }
            rig.seed(feed, listOf(subject.note("hi", now - 60)))
            subject.lists[RelayRole.FAVORITE] = listOf(feed)

            val result = check(feed, RelayRole.FAVORITE)
            assertEquals(RelayVerdict.GOOD, result.role(RelayRole.FAVORITE).verdict, result.evidence.toString())
        }

    @Test
    fun probesAnEarlierRunLeftAreNotEventsTheOtherRelaysMiss() =
        runBlocking {
            val keeps = relayUrl(8139)
            val clean = relayUrl(8140)
            val stranger = NostrSignerInternal(KeyPair())
            val wrap = stranger.sign(StrangerProbes.giftWrap(subject.pubKey, now - 60))
            rig.seed(keeps, listOf(subject.keys.sign(StrangerProbes.deletionOf(wrap, now - 50)), stranger.sign(StrangerProbes.reaction(subject.pubKey, null, now - 60))))
            subject.lists[RelayRole.OUTBOX] = listOf(keeps, clean)
            subject.lists[RelayRole.INBOX] = listOf(keeps, clean)

            listOf(RelayRole.OUTBOX, RelayRole.INBOX).forEach { role ->
                val holds = check(clean, role).role(role).checks.firstNotNullOf { it as? RelayCheck.Holds }
                assertEquals(0, holds.expected, "$role: $holds")
            }
        }

    @Test
    fun spamDmsOnOneRelayAreNotMissingFromTheOthers() =
        runBlocking {
            val open = relayUrl(8139)
            val careful = relayUrl(8140)
            val spam = NostrSignerInternal(KeyPair()).sign(eventTemplate<GiftWrapEvent>(GiftWrapEvent.KIND, "spam", now - 60) { add(PTag.assemble(subject.pubKey, null)) })
            rig.seed(open, listOf(spam))
            subject.lists[RelayRole.INBOX] = listOf(open, careful)
            subject.lists[RelayRole.DM_INBOX] = listOf(open, careful)

            // The public inbox doesn't count DMs at all; the DM inbox counts them, but isn't blamed.
            val inbox = check(careful, RelayRole.INBOX).role(RelayRole.INBOX)
            assertEquals(0, inbox.holds?.expected, inbox.toString())
            val dm = check(careful, RelayRole.DM_INBOX).role(RelayRole.DM_INBOX)
            assertEquals(1, dm.holds?.missing, dm.toString())
            assertEquals(CheckStatus.GOOD, dm.holds?.status, dm.toString())
            assertTrue(dm.verdict != RelayVerdict.MISSING_DATA, dm.toString())
        }

    @Test
    fun aRelayThatNeverAnswersTimesOutAsOffline() =
        runBlocking {
            val hanging = relayUrl(8134)
            rig.modes[hanging] = RelayMode.HANGING
            subject.lists[RelayRole.OUTBOX] = listOf(hanging)

            val result = check(hanging, RelayRole.OUTBOX)
            assertEquals(RelayVerdict.OFFLINE, result.role(RelayRole.OUTBOX).verdict, result.toString())
            assertEquals(RelayReach.TIMEOUT, result.common.firstNotNullOf { it as? RelayCheck.Connects }.reach)
        }

    private fun RelayResult.usedNegentropy() = evidence.any { it.sent.startsWith("[\"NEG-OPEN\"") }

    @Test
    fun nip77AndPagingAgreeOnWhatARelayMisses() =
        runBlocking {
            val nip77 = relayUrl(8141)
            val paged = relayUrl(8142)
            val all = notes(4)
            rig.seed(nip77, all)
            rig.seed(paged, all.take(3))
            subject.nips[nip77] = listOf("1", "77")
            all.forEach { subject.kinds[it.id] = 1 }
            subject.lists[RelayRole.OUTBOX] = listOf(nip77, paged)

            val viaNeg = check(nip77, RelayRole.OUTBOX)
            assertTrue(viaNeg.usedNegentropy(), viaNeg.evidence.toString())
            assertEquals(RelayVerdict.GOOD, viaNeg.role(RelayRole.OUTBOX).verdict, viaNeg.toString())
            assertEquals(4, viaNeg.role(RelayRole.OUTBOX).holds?.found)

            val viaReq = check(paged, RelayRole.OUTBOX)
            assertFalse(viaReq.usedNegentropy(), "a relay that does not list NIP-77 is paged")
            val holds = assertNotNull(viaReq.role(RelayRole.OUTBOX).holds)
            assertEquals(RelayVerdict.MISSING_DATA, viaReq.role(RelayRole.OUTBOX).verdict)
            assertEquals(3, holds.found)
            assertEquals(4, holds.expected)
            assertTrue(holds.exact)
        }

    @Test
    fun aRelayThatListsNip77ButRefusesItIsPagedInstead() =
        runBlocking {
            val liar = relayUrl(8143)
            rig.withoutNip77(liar)
            val all = notes(3)
            rig.seed(liar, all)
            subject.own = all
            subject.nips[liar] = listOf("1", "77")
            subject.lists[RelayRole.OUTBOX] = listOf(liar)

            val result = check(liar, RelayRole.OUTBOX)
            val holds = assertNotNull(result.role(RelayRole.OUTBOX).holds, result.toString())
            assertEquals(3, holds.found)
            assertTrue(holds.exact)
            assertTrue(holds.oldestFound != null, "the paging path reports the oldest event it read")
            assertEquals(RelayVerdict.GOOD, result.role(RelayRole.OUTBOX).verdict)
        }

    @Test
    fun pastTheHoldsCapTheComparisonIsNotExactAndNotMissingData() =
        runBlocking {
            val big = relayUrl(8151)
            val bigger = relayUrl(8152)
            val many = (0 until RoleExpectations.HOLDS_CAP + 30).map { subject.note("bulk $it", now - 120 - it.toLong()) }
            rig.seed(big, many.take(RoleExpectations.HOLDS_CAP + 10))
            rig.seed(bigger, many)
            // NIP-77 on one: with more ids than the cap it falls back to the capped paging too.
            subject.nips[bigger] = listOf("77")
            subject.lists[RelayRole.OUTBOX] = listOf(big, bigger)

            val result = check(big, RelayRole.OUTBOX)
            val holds = assertNotNull(result.role(RelayRole.OUTBOX).holds, result.toString())
            assertEquals(RoleExpectations.HOLDS_CAP, holds.found)
            assertFalse(holds.exact)
            assertEquals(RelayVerdict.GOOD, result.role(RelayRole.OUTBOX).verdict, "a truncated comparison proves nothing missing")

            val other = check(bigger, RelayRole.OUTBOX)
            assertFalse(other.usedNegentropy(), "past the cap NIP-77 gives way to paging: " + other.evidence)
            assertEquals(RoleExpectations.HOLDS_CAP, other.role(RelayRole.OUTBOX).holds?.found)
            assertEquals(false, other.role(RelayRole.OUTBOX).holds?.exact)
        }

    @Test
    fun idsNip77NamesThatTheAppDoesNotKnowAreLookedUpAndJudged() =
        runBlocking {
            val relay = relayUrl(8161)
            val regular = notes(3)
            val profile = subject.keys.sign(MetadataEvent.newUser(name = "me", createdAt = now - 30))
            val leftoverProbe = subject.note("", now - 40, GiftWrapEvent.KIND)
            rig.seed(relay, regular + profile + leftoverProbe)
            subject.nips[relay] = listOf("77")
            subject.own = regular
            subject.lists[RelayRole.OUTBOX] = listOf(relay)

            // The app knows none of the five: each is read back to learn its kind.
            val result = check(relay, RelayRole.OUTBOX)
            assertTrue(result.usedNegentropy(), result.evidence.toString())
            assertTrue(result.evidence.any { it.received.contains("5 ids") && it.received.contains("5 looked up") }, result.evidence.toString())
            val holds = assertNotNull(result.role(RelayRole.OUTBOX).holds)
            assertEquals(3, holds.found, "the profile (replaceable) and the leftover probe do not count")
            assertEquals(3, holds.expected)
            assertEquals(RelayVerdict.GOOD, result.role(RelayRole.OUTBOX).verdict)

            // Known kinds need no lookup; the replaceable is still left out.
            (regular + profile).forEach { subject.kinds[it.id] = it.kind }
            val known = check(relay, RelayRole.OUTBOX)
            assertTrue(known.evidence.any { it.received.contains("1 looked up") }, known.evidence.toString())
            assertEquals(3, known.role(RelayRole.OUTBOX).holds?.found)
        }

    @Test
    fun aKnownLeftoverProbeCountsTheSameOverNip77AsOverPaging() =
        runBlocking {
            val neg = relayUrl(8162)
            val stranger = NostrSignerInternal(KeyPair())
            val wrap = stranger.sign(eventTemplate<Event>(GiftWrapEvent.KIND, "sealed", now - 100) { add(PTag.assemble(subject.pubKey, null)) })
            val leftover = stranger.sign(eventTemplate<Event>(GiftWrapEvent.KIND, "", now - 90) { add(PTag.assemble(subject.pubKey, null)) })
            rig.seed(neg, listOf(wrap, leftover))
            subject.nips[neg] = listOf("77")
            subject.own = listOf(wrap)
            // The app downloaded both wraps, so it knows their kind.
            subject.kinds[wrap.id] = GiftWrapEvent.KIND
            subject.kinds[leftover.id] = GiftWrapEvent.KIND
            subject.lists[RelayRole.DM_INBOX] = listOf(neg)

            // Every DM-inbox id is of a kind a probe could have, so NIP-77 would only hand back ids to
            // download again: the DM inbox pages, and the leftover still does not count.
            val result = check(neg, RelayRole.DM_INBOX)
            assertFalse(result.usedNegentropy(), result.evidence.toString())
            assertEquals(1, result.role(RelayRole.DM_INBOX).holds?.found, result.toString())
        }

    @Test
    fun aRecheckReusesTheSiblingsARecentRunReadButNeverTheRelayUnderTest() =
        runBlocking {
            val a = relayUrl(8171)
            val b = relayUrl(8172)
            val shared = notes(3)
            rig.seed(a, shared)
            rig.seed(b, shared)
            subject.lists[RelayRole.OUTBOX] = listOf(a, b)

            // A full run reads both.
            withTimeout(120_000) {
                engine.newRun().use { run ->
                    assertEquals(RelayVerdict.GOOD, engine.checkRelay(run, a, setOf(RelayRole.OUTBOX)).role(RelayRole.OUTBOX).verdict)
                    assertEquals(RelayVerdict.GOOD, engine.checkRelay(run, b, setOf(RelayRole.OUTBOX)).role(RelayRole.OUTBOX).verdict)
                }
            }
            val onlyOnB = notes(1, from = 10)
            val onlyOnA = notes(1, from = 20)
            rig.seed(b, onlyOnB)
            rig.seed(a, onlyOnA)

            // Rechecking a: a is read fresh (4 events), b answers from the run (3), so nothing is missing.
            val recheckA = check(a, RelayRole.OUTBOX, reuseRecent = true).role(RelayRole.OUTBOX)
            assertEquals(4, recheckA.holds?.found, "the relay under test is read again")
            assertEquals(4, recheckA.holds?.expected, "the sibling came from the recent run")
            assertEquals(RelayVerdict.GOOD, recheckA.verdict)

            // Rechecking b: b is read fresh too (4), against a as the last recheck read it (4).
            val recheckB = check(b, RelayRole.OUTBOX, reuseRecent = true).role(RelayRole.OUTBOX)
            assertEquals(4, recheckB.holds?.found)
            assertEquals(5, recheckB.holds?.expected)
            assertEquals(RelayVerdict.MISSING_DATA, recheckB.verdict)

            // A fresh run reads b again and sees that a misses b's newest.
            val fresh = check(a, RelayRole.OUTBOX).role(RelayRole.OUTBOX)
            assertEquals(5, fresh.holds?.expected)
            assertEquals(RelayVerdict.MISSING_DATA, fresh.verdict)
        }
}
