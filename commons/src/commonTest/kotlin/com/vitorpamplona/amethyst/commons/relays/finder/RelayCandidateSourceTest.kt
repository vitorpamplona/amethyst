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
package com.vitorpamplona.amethyst.commons.relays.finder

import com.vitorpamplona.amethyst.commons.defaults.DefaultIndexerRelayList
import com.vitorpamplona.amethyst.commons.defaults.DefaultSearchRelayList
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRoleResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.WriteOutcome
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation.RelayInformationLimitation
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation.RelayInformationRetentionData
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RelayCandidateSourceTest {
    private fun relay(url: String): NormalizedRelayUrl = RelayUrlNormalizer.normalize(url)

    private val damus = relay("wss://relay.damus.io")
    private val wine = relay("wss://inbox.nostr.wine")
    private val chat = relay("wss://relay.0xchat.com")
    private val auth = relay("wss://auth.example.com")
    private val spam = relay("wss://spam.example.com")
    private val local = relay("ws://127.0.0.1:4869")

    private val alice = "a".repeat(64)
    private val bob = "b".repeat(64)
    private val carol = "c".repeat(64)

    @Test
    fun followsAreCountedPerRelayMostUsedFirst() {
        val lists =
            mapOf(
                alice to listOf(damus, wine),
                bob to listOf(wine, wine),
                carol to listOf(wine, chat),
            )
        val counts = followsPerRelay(listOf(alice, bob, carol, "d".repeat(64))) { lists[it] }

        assertEquals(listOf(wine, chat, damus), counts.keys.toList())
        // A relay listed twice by one follow counts that follow once.
        assertEquals(listOf(alice, bob, carol), counts[wine])
        assertEquals(listOf(carol), counts[chat])
    }

    @Test
    fun blockedRelaysAreRemovedFromEverySource() {
        val candidates =
            buildCandidates(
                FinderInputs(
                    role = RelayRole.BROADCAST,
                    blocked = setOf(spam),
                    follows = mapOf(spam to listOf(alice), wine to listOf(bob)),
                    known = listOf(spam, damus),
                    nip66 = mapOf(spam to Nip66RelayReport(spam)),
                ),
            )
        assertFalse(candidates.any { it.relay == spam })
        assertEquals(listOf(wine, damus), candidates.map { it.relay })
    }

    @Test
    fun localRelaysAreDroppedForNip65RolesOnly() {
        val outbox = buildCandidates(FinderInputs(RelayRole.OUTBOX, follows = mapOf(local to listOf(alice), damus to listOf(bob))))
        assertEquals(listOf(damus), outbox.map { it.relay })

        val privateHome = buildCandidates(FinderInputs(RelayRole.PRIVATE_HOME, known = listOf(local, damus)))
        assertEquals(listOf(local, damus), privateHome.map { it.relay })
    }

    @Test
    fun theRelayBeingReplacedIsNeverOffered() {
        val candidates =
            buildCandidates(
                FinderInputs(RelayRole.DM_INBOX, replacing = damus, follows = mapOf(damus to listOf(alice), wine to listOf(bob))),
            )
        assertEquals(listOf(wine), candidates.map { it.relay })
    }

    @Test
    fun relaysInTheRoleComeLastAndAreMarked() {
        val candidates =
            buildCandidates(
                FinderInputs(
                    role = RelayRole.DM_INBOX,
                    myRelays = listOf(auth),
                    follows = mapOf(wine to listOf(alice, bob), auth to listOf(carol)),
                    known = listOf(damus),
                ),
            )
        assertEquals(auth, candidates.last().relay)
        assertTrue(candidates.last().inMyList)
        assertEquals(1, candidates.last().followsUsing)
        assertTrue(CandidateSource.FOLLOWS in candidates.last().sources)
        assertFalse(candidates.dropLast(1).any { it.inMyList })
    }

    @Test
    fun candidatesSortGreatGoodUntestedPoor() {
        val dmInfo = Nip11RelayInformation(supported_nips = listOf("1", "11", "42"), limitation = RelayInformationLimitation(auth_required = true))
        val publicInfo = Nip11RelayInformation(supported_nips = listOf("1", "11"))
        val candidates =
            buildCandidates(
                FinderInputs(
                    role = RelayRole.DM_INBOX,
                    follows = mapOf(damus to listOf(alice, bob, carol), chat to listOf(alice, bob), wine to listOf(alice)),
                    info = mapOf(damus to publicInfo, wine to dmInfo),
                ),
            )
        val fits = candidates.map { it.fit }
        assertEquals(fits.sortedBy { listOf(RoleFit.GREAT, RoleFit.GOOD, RoleFit.UNKNOWN, RoleFit.POOR).indexOf(it) }, fits)
        assertEquals(damus, candidates.last().relay)
        assertEquals(RoleFit.POOR, candidates.last().fit)
        assertTrue(candidates.first().fit == RoleFit.GREAT || candidates.first().fit == RoleFit.GOOD, "wine should rise above the untested: $fits")
    }

    @Test
    fun followsCountsAndSamplesReachTheCandidate() {
        val many = (0 until 9).map { it.toString().repeat(64) }
        val candidates = buildCandidates(FinderInputs(RelayRole.OUTBOX, follows = mapOf(wine to many), known = listOf(wine)))
        val wineRow = candidates.single()
        assertEquals(9, wineRow.followsUsing)
        assertEquals(CandidateLimits.FOLLOW_SAMPLE, wineRow.followSample.size)
        assertEquals(setOf(CandidateSource.FOLLOWS), wineRow.sources, "an outbox is recommended from the follows' outboxes only")
    }

    @Test
    fun aListTheFollowsPublishIsRecommendedOnlyFromThatList() {
        for (role in listOf(RelayRole.OUTBOX, RelayRole.INBOX, RelayRole.DM_INBOX, RelayRole.KEY_PACKAGE)) {
            val candidates =
                buildCandidates(
                    FinderInputs(
                        role = role,
                        follows = mapOf(wine to listOf(alice)),
                        known = listOf(damus),
                        nip66 = mapOf(auth to Nip66RelayReport(auth, supportedNips = setOf(1, 42))),
                    ),
                )
            assertEquals(listOf(wine), candidates.map { it.relay }, "$role: only the follows' own list of that kind")
        }
        // A list no one publishes still takes the relays the app knows and NIP-66's.
        val broadcast = buildCandidates(FinderInputs(RelayRole.BROADCAST, known = listOf(damus), nip66 = mapOf(auth to Nip66RelayReport(auth)))).map { it.relay }
        assertEquals(listOf(damus, auth), broadcast)
    }

    @Test
    fun sourcesKeepTheirPriorityOrder() {
        val candidates =
            buildCandidates(
                FinderInputs(
                    role = RelayRole.BROADCAST,
                    follows = mapOf(chat to listOf(alice)),
                    known = listOf(damus),
                    nip66 = mapOf(auth to Nip66RelayReport(auth)),
                ),
            )
        assertEquals(listOf(chat, damus, auth), candidates.map { it.relay })
    }

    @Test
    fun searchIsRecommendedFromTheFollowsSearchListsAndTheDefaults() {
        val nip50 = relay("wss://search.example.com")
        val followed = relay("wss://search.follow.example.com")
        val candidates =
            buildCandidates(
                FinderInputs(
                    role = RelayRole.SEARCH,
                    follows = mapOf(followed to listOf(alice)),
                    known = listOf(damus),
                    nip66 = mapOf(nip50 to Nip66RelayReport(nip50, supportedNips = setOf(1, 50)), chat to Nip66RelayReport(chat, supportedNips = setOf(1))),
                ),
            ).map { it.relay }
        assertTrue(followed in candidates)
        assertTrue(candidates.containsAll(DefaultSearchRelayList))
        assertFalse(nip50 in candidates, "a NIP-66 listing is not a follow's search list")
        assertFalse(chat in candidates)
        assertFalse(damus in candidates)
    }

    @Test
    fun poorFitsSinkBelowTheRest() {
        val candidates =
            buildCandidates(
                FinderInputs(
                    role = RelayRole.DM_INBOX,
                    follows = mapOf(damus to listOf(alice, bob, carol), wine to listOf(alice)),
                    info = mapOf(damus to Nip11RelayInformation(supported_nips = listOf("1", "11"))),
                ),
            )
        assertEquals(listOf(wine, damus), candidates.map { it.relay })
        assertEquals(RoleFit.POOR, candidates.last().fit)
        assertEquals(listOf(FitCriterion.AUTH_TO_READ), candidates.last().failing)
    }

    @Test
    fun aPublicRelayWithoutAuthIsAPoorDmInbox() {
        val public = FitEvidence(info = Nip11RelayInformation(supported_nips = listOf("1", "11", "40")), reachable = true)
        assertEquals(RoleFit.POOR, roleFit(RelayRole.DM_INBOX, public))
        // The same relay is fine for posts.
        assertTrue(roleFit(RelayRole.OUTBOX, public) != RoleFit.POOR)

        val withAuth = FitEvidence(info = Nip11RelayInformation(supported_nips = listOf("1", "42"), limitation = RelayInformationLimitation(auth_required = true)))
        assertTrue(roleFit(RelayRole.DM_INBOX, withAuth) != RoleFit.POOR)

        val monitorSaysNoAuth = FitEvidence(nip66 = Nip66RelayReport(damus, supportedNips = setOf(1, 11)))
        assertEquals(RoleFit.POOR, roleFit(RelayRole.DM_INBOX, monitorSaysNoAuth))
    }

    @Test
    fun testedChecksOverrideTheRelaysClaims() {
        // NIP-11 says AUTH is required, but the anonymous read got the user's DMs: leaky.
        val leaky =
            FitEvidence(
                info = Nip11RelayInformation(supported_nips = listOf("42"), limitation = RelayInformationLimitation(auth_required = true)),
                result = resultOf(RelayRole.DM_INBOX, RelayCheck.Anonymous(shouldRefuse = true, served = 3, refusedMessage = null, status = CheckStatus.BAD)),
            )
        assertEquals(RoleFit.POOR, roleFit(RelayRole.DM_INBOX, leaky))

        val great =
            FitEvidence(
                info = Nip11RelayInformation(supported_nips = listOf("42")),
                reachable = true,
                result =
                    resultOf(
                        RelayRole.DM_INBOX,
                        RelayCheck.Write(asStranger = true, outcome = WriteOutcome.ACCEPTED, message = null, elapsedMs = 300, afterLogin = false, status = CheckStatus.GOOD),
                        RelayCheck.Anonymous(shouldRefuse = true, served = 0, refusedMessage = "auth-required: log in", status = CheckStatus.GOOD),
                        RelayCheck.Delivered(live = false, delivered = true, status = CheckStatus.GOOD),
                        RelayCheck.Deletion(deleted = true, status = CheckStatus.GOOD),
                    ),
            )
        assertEquals(RoleFit.GREAT, roleFit(RelayRole.DM_INBOX, great))
    }

    private val strangerAccepted = RelayCheck.Write(asStranger = true, outcome = WriteOutcome.ACCEPTED, message = null, elapsedMs = 300, afterLogin = false, status = CheckStatus.GOOD)
    private val anonymousRefused = RelayCheck.Anonymous(shouldRefuse = true, served = 0, refusedMessage = "auth-required: log in", status = CheckStatus.GOOD)

    @Test
    fun aDmInboxThatKeepsDeletedWrapsIsALesserFitNotAPoorOne() {
        val noDelete =
            FitEvidence(
                info = Nip11RelayInformation(supported_nips = listOf("42")),
                reachable = true,
                result =
                    resultOf(
                        RelayRole.DM_INBOX,
                        strangerAccepted,
                        anonymousRefused,
                        RelayCheck.Delivered(live = false, delivered = true, status = CheckStatus.GOOD),
                        RelayCheck.Deletion(deleted = false, status = CheckStatus.WARN),
                    ),
            )
        assertEquals(RoleFit.GOOD, roleFit(RelayRole.DM_INBOX, noDelete))
        assertEquals(listOf(FitCriterion.LETS_YOU_DELETE), evaluateFit(RelayRole.DM_INBOX, noDelete).filter { it.second == false }.map { it.first })
    }

    @Test
    fun aDmInboxThatNeverDeliversOrServesAnyLoginIsPoor() {
        val lost = FitEvidence(reachable = true, result = resultOf(RelayRole.DM_INBOX, strangerAccepted, RelayCheck.Delivered(live = false, delivered = false, status = CheckStatus.BAD)))
        assertEquals(listOf(FitCriterion.DELIVERS), evaluateFit(RelayRole.DM_INBOX, lost).filter { it.second == false }.map { it.first })
        assertEquals(RoleFit.POOR, roleFit(RelayRole.DM_INBOX, lost))

        val anyLogin = FitEvidence(reachable = true, result = resultOf(RelayRole.DM_INBOX, strangerAccepted, anonymousRefused, RelayCheck.LoggedInStranger(served = 1, refusedMessage = null, status = CheckStatus.BAD)))
        assertEquals(listOf(FitCriterion.AUTH_TO_READ), evaluateFit(RelayRole.DM_INBOX, anyLogin).filter { it.second == false }.map { it.first })
    }

    @Test
    fun webOfTrustAndPaidInboxesArePoorFits() {
        listOf(RelayVerdict.TRUSTED_ONLY, RelayVerdict.STRANGERS_PAY).forEach { verdict ->
            listOf(RelayRole.INBOX, RelayRole.DM_INBOX).forEach { role ->
                val evidence = FitEvidence(reachable = true, result = RelayResult(wine, persistentSetOf(role), RelayCheckPhase.DONE, perRole = persistentMapOf(role to RelayRoleResult(role, verdict))))
                assertEquals(RoleFit.POOR, roleFit(role, evidence), "$verdict in $role")
                assertTrue(FitCriterion.ACCEPTS_STRANGER_WRITE in evaluateFit(role, evidence).filter { it.second == false }.map { it.first })
            }
        }
    }

    @Test
    fun aPublicRelayIsAPoorPrivateHome() {
        val public = FitEvidence(reachable = true, result = resultOf(RelayRole.PRIVATE_HOME, RelayCheck.OthersVisible(authors = 4, events = 20, status = CheckStatus.WARN)))
        assertEquals(RoleFit.POOR, roleFit(RelayRole.PRIVATE_HOME, public))
        assertEquals(listOf(FitCriterion.KEEPS_OTHERS_OUT), evaluateFit(RelayRole.PRIVATE_HOME, public).filter { it.second == false }.map { it.first })
    }

    @Test
    fun anIndexerIsRatedOnTheFollowsListsItHolds() {
        val good = FitEvidence(reachable = true, result = resultOf(RelayRole.INDEXER, RelayCheck.FollowsLists(sampled = 20, found = 19, stale = 1, status = CheckStatus.GOOD)))
        assertEquals(RoleFit.GREAT, roleFit(RelayRole.INDEXER, good))
        val poor = FitEvidence(reachable = true, roleDefault = true, result = resultOf(RelayRole.INDEXER, RelayCheck.FollowsLists(sampled = 20, found = 5, stale = 0, status = CheckStatus.BAD)))
        assertEquals(RoleFit.POOR, roleFit(RelayRole.INDEXER, poor))
    }

    @Test
    fun aStrangerCannotPayForTheUsersInbox() {
        val paywalled =
            FitEvidence(
                result = resultOf(RelayRole.INBOX, RelayCheck.Write(asStranger = true, outcome = WriteOutcome.PAYMENT_REQUIRED, message = "pay", elapsedMs = 10, afterLogin = false, status = CheckStatus.BAD)),
            )
        assertEquals(RoleFit.POOR, roleFit(RelayRole.INBOX, paywalled))

        // The user paying for their own outbox is fine when there is a way to pay.
        val payable = FitEvidence(info = Nip11RelayInformation(limitation = RelayInformationLimitation(payment_required = true), payments_url = "https://pay.example.com"))
        assertTrue(roleFit(RelayRole.OUTBOX, payable) != RoleFit.POOR)
        val noWayToPay = FitEvidence(info = Nip11RelayInformation(limitation = RelayInformationLimitation(payment_required = true)))
        assertEquals(RoleFit.POOR, roleFit(RelayRole.OUTBOX, noWayToPay))
    }

    @Test
    fun outboxReadersMayLogInButNeedHistory() {
        val authWalled = FitEvidence(info = Nip11RelayInformation(limitation = RelayInformationLimitation(auth_required = true)))
        // Readers of an outbox log in when the relay asks, so a relay that wants AUTH still fits.
        assertTrue(evaluateFit(RelayRole.OUTBOX, authWalled).none { it.second == false })
        // A relay that only serves people it pays or trusts still turns readers away.
        val paid = FitEvidence(info = Nip11RelayInformation(limitation = RelayInformationLimitation(payment_required = true)))
        assertEquals(RoleFit.POOR, roleFit(RelayRole.OUTBOX, paid))

        val forgetful = FitEvidence(info = Nip11RelayInformation(retention = listOf(RelayInformationRetentionData(time = 7 * 24 * 3600))))
        assertEquals(listOf(FitCriterion.KEEPS_HISTORY), evaluateFit(RelayRole.OUTBOX, forgetful).filter { it.second == false }.map { it.first })

        // A short retention for DMs only does not touch the notes.
        val dmOnly = FitEvidence(info = Nip11RelayInformation(retention = listOf(RelayInformationRetentionData(kinds = arrayListOf(4), time = 3600))))
        assertTrue(evaluateFit(RelayRole.OUTBOX, dmOnly).none { it.second == false })
    }

    @Test
    fun anOfflineRelayIsPoorForAnyRole() {
        RelayRole.entries.filter { it.findable }.forEach { role ->
            assertEquals(RoleFit.POOR, roleFit(role, FitEvidence(reachable = false)), role.name)
        }
    }

    @Test
    fun nothingKnownIsUnknown() {
        assertEquals(RoleFit.UNKNOWN, roleFit(RelayRole.DM_INBOX, FitEvidence()))
        assertEquals(RoleFit.UNKNOWN, roleFit(RelayRole.DM_INBOX, FitEvidence(reachable = true)))
    }

    @Test
    fun searchDefaultsAreGreatOnceAlive() {
        assertEquals(RoleFit.GREAT, roleFit(RelayRole.SEARCH, FitEvidence(reachable = true, roleDefault = true)))
        assertEquals(RoleFit.POOR, roleFit(RelayRole.SEARCH, FitEvidence(info = Nip11RelayInformation(supported_nips = listOf("1")))))
    }

    @Test
    fun filtersKeepWhatTheySayAndAlwaysTheUsersRelays() {
        val candidates =
            buildCandidates(
                FinderInputs(
                    role = RelayRole.BROADCAST,
                    myRelays = listOf(auth),
                    follows = mapOf(wine to listOf(alice), chat to listOf(bob)),
                    known = listOf(damus),
                    info =
                        mapOf(
                            wine to Nip11RelayInformation(limitation = RelayInformationLimitation(payment_required = true)),
                            chat to Nip11RelayInformation(limitation = RelayInformationLimitation(payment_required = false)),
                        ),
                ),
            )

        fun kept(vararg filters: FinderFilter) = applyFilters(candidates, filters.toSet()).map { it.relay }

        assertEquals(listOf(wine, chat, damus, auth), kept())
        assertEquals(listOf(wine, chat, auth), kept(FinderFilter.USED_BY_FOLLOWS))
        assertEquals(listOf(wine, auth), kept(FinderFilter.PAID))
        // A relay that does not say it is paid counts as free.
        assertEquals(listOf(chat, damus, auth), kept(FinderFilter.FREE))
        assertEquals(listOf(wine, chat, damus, auth), kept(FinderFilter.FREE, FinderFilter.PAID))
        assertEquals(listOf(chat, auth), kept(FinderFilter.USED_BY_FOLLOWS, FinderFilter.FREE))
    }

    @Test
    fun nip66ReportsMergeAcrossMonitors() {
        val tags =
            arrayOf(
                arrayOf("d", "wss://inbox.nostr.wine/"),
                arrayOf("N", "42"),
                arrayOf("R", "auth"),
                arrayOf("R", "!payment"),
                arrayOf("rtt-open", "180"),
            )
        val first = Nip66Discovery.reportOf(tags)!!
        assertEquals(wine, first.relay)
        assertEquals(true, first.requiresAuth)
        assertEquals(false, first.requiresPayment)

        val merged = first.merge(Nip66RelayReport(wine, supportedNips = setOf(50), rttOpenMs = 90))
        assertEquals(setOf(42, 50), merged.supportedNips)
        assertEquals(90L, merged.rttOpenMs)
        assertEquals(2, merged.reports)
    }

    @Test
    fun criteriaFollowTheCheckupsExpectations() {
        assertEquals(
            listOf(FitCriterion.REACHABLE, FitCriterion.ACCEPTS_OWN_WRITE, FitCriterion.FREE_OR_PAYABLE, FitCriterion.OPEN_READ, FitCriterion.KEEPS_HISTORY),
            RoleFitRules.criteria(RelayRole.OUTBOX),
        )
        assertEquals(listOf(FitCriterion.REACHABLE, FitCriterion.ACCEPTS_STRANGER_WRITE, FitCriterion.DELIVERS), RoleFitRules.criteria(RelayRole.INBOX))
        assertEquals(
            listOf(FitCriterion.REACHABLE, FitCriterion.ACCEPTS_STRANGER_WRITE, FitCriterion.AUTH_TO_READ, FitCriterion.DELIVERS, FitCriterion.LETS_YOU_DELETE),
            RoleFitRules.criteria(RelayRole.DM_INBOX),
        )
        assertEquals(listOf(FitCriterion.REACHABLE, FitCriterion.ACCEPTS_OWN_WRITE, FitCriterion.OPEN_READ), RoleFitRules.criteria(RelayRole.KEY_PACKAGE))
        assertEquals(
            listOf(FitCriterion.REACHABLE, FitCriterion.ACCEPTS_OWN_WRITE, FitCriterion.AUTH_TO_READ, FitCriterion.DELIVERS, FitCriterion.KEEPS_OTHERS_OUT),
            RoleFitRules.criteria(RelayRole.PRIVATE_HOME),
        )
        assertEquals(listOf(FitCriterion.REACHABLE, FitCriterion.SEARCHABLE), RoleFitRules.criteria(RelayRole.SEARCH))
        assertEquals(listOf(FitCriterion.REACHABLE, FitCriterion.INDEXES_RELAY_LISTS), RoleFitRules.criteria(RelayRole.INDEXER))
    }

    @Test
    fun aLeakyVerdictIsAPoorDmInboxEvenWhenNip11ClaimsAuth() {
        val claimsAuth = Nip11RelayInformation(supported_nips = listOf("42"), limitation = RelayInformationLimitation(auth_required = true))
        val leaky =
            FitEvidence(
                info = claimsAuth,
                result =
                    RelayResult(
                        relay = wine,
                        roles = persistentSetOf(RelayRole.DM_INBOX),
                        phase = RelayCheckPhase.DONE,
                        perRole = persistentMapOf(RelayRole.DM_INBOX to RelayRoleResult(RelayRole.DM_INBOX, RelayVerdict.LEAKY)),
                    ),
            )
        assertEquals(listOf(FitCriterion.AUTH_TO_READ), evaluateFit(RelayRole.DM_INBOX, leaky).filter { it.second == false }.map { it.first })
    }

    private fun resultOf(
        role: RelayRole,
        vararg checks: RelayCheck,
    ) = RelayResult(
        relay = wine,
        roles = persistentSetOf(role),
        phase = RelayCheckPhase.DONE,
        perRole = persistentMapOf(role to RelayRoleResult(role, RelayVerdict.GOOD, persistentListOf(*checks))),
    )

    @Test
    fun theFollowsFilterStartsOffWhenItWouldLeaveTooFewCandidates() {
        // Two follows who only use the user's own relays: "used by follows" would hide every candidate.
        val few =
            buildCandidates(
                FinderInputs(RelayRole.OUTBOX, myRelays = listOf(damus), follows = mapOf(damus to listOf(alice, bob)), known = listOf(wine, chat, auth)),
            )
        assertEquals(emptySet<FinderFilter>(), defaultFilters(RelayRole.OUTBOX, few))

        val three = listOf(wine, chat, auth)
        val many = buildCandidates(FinderInputs(RelayRole.OUTBOX, follows = three.associateWith { listOf(alice) }, known = listOf(spam)))
        assertEquals(setOf(FinderFilter.USED_BY_FOLLOWS), defaultFilters(RelayRole.OUTBOX, many))
        // Roles the follows publish nothing for never start filtered.
        assertEquals(emptySet<FinderFilter>(), defaultFilters(RelayRole.BROADCAST, many))
    }

    @Test
    fun indexersAreNeverOfferedForTheListsThatHoldTheUsersData() {
        val indexer = DefaultIndexerRelayList.first()
        for (role in listOf(RelayRole.OUTBOX, RelayRole.INBOX, RelayRole.DM_INBOX, RelayRole.KEY_PACKAGE, RelayRole.PRIVATE_HOME)) {
            val inputs =
                if (role.hasFollowSource()) {
                    FinderInputs(role, follows = mapOf(indexer to listOf(alice), damus to listOf(bob)))
                } else {
                    FinderInputs(role, known = listOf(indexer, damus))
                }
            val offered = buildCandidates(inputs).map { it.relay }
            assertFalse(indexer in offered, "$role offered the indexer $indexer")
            assertTrue(damus in offered, "$role dropped a general relay")
        }
        // An indexer already in the user's list still shows, as context.
        val mine = buildCandidates(FinderInputs(RelayRole.OUTBOX, myRelays = listOf(indexer)))
        assertEquals(listOf(indexer), mine.map { it.relay })
        // And it is exactly what the indexer list wants.
        assertTrue(indexer in buildCandidates(FinderInputs(RelayRole.INDEXER, known = listOf(indexer))).map { it.relay })
    }

    @Test
    fun resultsNeverMoveACardOnceTheListHasItsOrder() {
        val order = listOf(wine, damus, chat)
        val inputs = FinderInputs(RelayRole.PRIVATE_HOME, myRelays = listOf(auth), known = listOf(damus, chat, wine, spam))
        // damus turns out bad, spam was found after the order was set.
        val checked = inputs.copy(results = mapOf(damus to resultOf(RelayRole.PRIVATE_HOME, RelayCheck.OthersVisible(authors = 4, events = 20, status = CheckStatus.WARN))))
        assertEquals(damus, buildCandidates(checked).last { !it.inMyList }.relay)
        assertEquals(listOf(wine, damus, chat, spam, auth), keepOrder(buildCandidates(checked), order).map { it.relay })
    }

    @Test
    fun relaysRunByAFollowComeFirstUnlessTheyFail() {
        fun runBy(pubkey: String) = Nip11RelayInformation(pubkey = pubkey, supported_nips = listOf("42"))
        val inputs =
            FinderInputs(
                RelayRole.PRIVATE_HOME,
                known = listOf(damus, chat, wine),
                // chat's operator is nobody the user follows.
                info = mapOf(chat to runBy(bob), wine to runBy(alice.uppercase())),
                following = setOf(alice),
            )
        val candidates = buildCandidates(inputs)
        assertEquals(wine, candidates.first().relay)
        assertEquals(alice, candidates.first().operator)
        assertEquals(null, candidates.first { it.relay == chat }.operator)

        val failed = inputs.copy(results = mapOf(wine to resultOf(RelayRole.PRIVATE_HOME, RelayCheck.OthersVisible(authors = 4, events = 20, status = CheckStatus.WARN))))
        assertEquals(wine, buildCandidates(failed).last().relay)
    }

    @Test
    fun aQuietRelayRunByAFollowMakesTheCut() {
        val busy = (1..CandidateLimits.KNOWN + 5).map { relay("wss://busy$it.example.com") }
        val inputs = FinderInputs(RelayRole.PRIVATE_HOME, known = busy + wine, info = mapOf(wine to Nip11RelayInformation(pubkey = alice, supported_nips = listOf("42"))), following = setOf(alice))
        assertEquals(wine, buildCandidates(inputs).first().relay)
    }

    @Test
    fun aRelayOnlyItsOperatorUsesNamesThemOnce() {
        val info = mapOf(wine to Nip11RelayInformation(pubkey = alice))

        fun usedBy(vararg users: String) = buildCandidates(FinderInputs(RelayRole.OUTBOX, follows = mapOf(wine to users.toList()), info = info, following = setOf(alice, bob))).first { it.relay == wine }
        assertTrue(usedBy(alice).usedOnlyByOperator)
        assertFalse(usedBy(bob).usedOnlyByOperator)
        assertFalse(usedBy(alice, bob).usedOnlyByOperator)
    }

    @Test
    fun theOperatorKeyIsReadInHexAndNpubAndNothingElse() {
        val hex = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
        assertEquals(hex, Nip11RelayInformation(pubkey = " ${hex.uppercase()} ").operatorKey())
        assertEquals(hex, Nip11RelayInformation(pubkey = hex.hexToByteArray().toNpub()).operatorKey())
        assertEquals(null, Nip11RelayInformation(pubkey = "admin").operatorKey())
        assertEquals(null, Nip11RelayInformation(pubkey = "").operatorKey())
        assertEquals(null, Nip11RelayInformation().operatorKey())
    }
}
