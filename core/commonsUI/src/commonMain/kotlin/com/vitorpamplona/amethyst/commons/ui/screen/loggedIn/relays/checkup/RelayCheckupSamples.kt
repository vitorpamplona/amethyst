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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup

import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckupFailure
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckupPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.Evidence
import com.vitorpamplona.amethyst.commons.relays.checkup.FindabilityRow
import com.vitorpamplona.amethyst.commons.relays.checkup.Progress
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayReach
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRoleResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.ReplaceableState
import com.vitorpamplona.amethyst.commons.relays.checkup.RoleCountAdvice
import com.vitorpamplona.amethyst.commons.relays.checkup.RoleSummary
import com.vitorpamplona.amethyst.commons.relays.checkup.SnoozedProblem
import com.vitorpamplona.amethyst.commons.relays.checkup.WriteOutcome
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.collections.immutable.toImmutableSet

/**
 * Realistic [RelayCheckupState]s for previews and render tests, modelled on the mockup
 * (`core/commons/plans/assets/2026-12-12-relay-checkup.html`): the screens are built against these
 * until the engine fills the real state.
 */
object RelayCheckupSamples {
    private const val NOTES = 1210
    private const val DMS = 64

    private fun url(host: String) = NormalizedRelayUrl("wss://$host/")

    private fun worst(statuses: Collection<CheckStatus>): CheckStatus = statuses.maxByOrNull { it.severity } ?: CheckStatus.NOT_TESTED

    private fun connects(ms: Int?) =
        if (ms != null) {
            RelayCheck.Connects(RelayReach.CONNECTED, ms, ms * 2L, CheckStatus.GOOD)
        } else {
            RelayCheck.Connects(RelayReach.OFFLINE, null, null, CheckStatus.BAD)
        }

    private fun info(
        name: String,
        paid: Boolean = false,
        auth: Boolean = false,
        paymentsUrl: String? = null,
    ) = RelayCheck.Info(
        info =
            Nip11RelayInformation(
                name = name,
                payments_url = paymentsUrl,
                limitation =
                    Nip11RelayInformation.RelayInformationLimitation(
                        auth_required = auth,
                        payment_required = paid,
                        max_message_length = 524288,
                        max_subscriptions = 20,
                    ),
            ),
        error = null,
        paid = paid,
        authRequired = auth,
        paymentsUrl = paymentsUrl,
        status = if (paid) CheckStatus.WARN else CheckStatus.GOOD,
    )

    private fun ownWrite(ms: Long) = RelayCheck.Write(false, WriteOutcome.ACCEPTED, null, ms, false, CheckStatus.GOOD)

    private fun allCurrent() =
        RelayCheck.Replaceables(
            listOf(0, 3, 10002, 10050, 10051).associateWith { ReplaceableState.CURRENT }.toImmutableMap(),
            CheckStatus.GOOD,
        )

    private fun holds(
        found: Int,
        expected: Int,
        oldest: Long? = null,
    ) = RelayCheck.Holds(found, expected, exact = true, oldestFound = oldest, status = if (expected - found > 10) CheckStatus.WARN else CheckStatus.GOOD)

    private fun role(
        role: RelayRole,
        verdict: RelayVerdict,
        vararg checks: RelayCheck,
    ) = RelayRoleResult(role, verdict, checks.toList().toImmutableList())

    private fun relay(
        host: String,
        ms: Int?,
        vararg roles: RelayRoleResult,
        common: List<RelayCheck> = listOfNotNull(connects(ms), if (ms != null) info(host) else null, if (ms != null) ownWrite(ms + 200L) else null),
        evidence: List<Evidence> = emptyList(),
        phase: RelayCheckPhase = RelayCheckPhase.DONE,
        progress: Progress? = null,
        checkedAt: Long = TimeUtils.now() - 120,
    ) = RelayResult(
        relay = url(host),
        roles = roles.map { it.role }.toImmutableSet(),
        phase = phase,
        progress = progress,
        common = common.toImmutableList(),
        perRole = if (phase == RelayCheckPhase.DONE) roles.associateBy { it.role }.toImmutableMap() else emptyMap<RelayRole, RelayRoleResult>().toImmutableMap(),
        evidence = evidence.toImmutableList(),
        checkedAt = checkedAt,
    )

    /** The role summaries the engine would build: "aim for 3" counted on healthy relays (plan §4). */
    fun summarize(
        relays: Collection<RelayResult>,
        lists: Map<RelayRole, List<NormalizedRelayUrl>>,
    ): List<RoleSummary> {
        val byUrl = relays.associateBy { it.relay }
        return RelayRole.CHECKUP_ORDER.map { role ->
            val urls = lists[role].orEmpty()
            val verdicts = urls.mapNotNull { byUrl[it]?.perRole?.get(role)?.verdict }
            val healthy = verdicts.count { it == RelayVerdict.GOOD || it == RelayVerdict.SLOW }
            val ideal = role.idealCount
            val advice =
                when {
                    ideal == null -> RoleCountAdvice.OK
                    urls.isEmpty() -> RoleCountAdvice.EMPTY
                    urls.size < ideal -> RoleCountAdvice.TOO_FEW
                    role.warnAboveIdeal && urls.size > ideal -> RoleCountAdvice.MORE_THAN_IDEAL
                    else -> RoleCountAdvice.OK
                }
            val toAdd = if (ideal != null && (advice == RoleCountAdvice.TOO_FEW || advice == RoleCountAdvice.EMPTY)) ideal - urls.size else 0
            val adviceStatus =
                when (advice) {
                    RoleCountAdvice.EMPTY -> if (role.optional) CheckStatus.NOT_TESTED else CheckStatus.BAD
                    RoleCountAdvice.TOO_FEW -> CheckStatus.WARN
                    else -> CheckStatus.GOOD
                }
            RoleSummary(role, urls.toImmutableList(), healthy, advice, toAdd, worst(verdicts.map { it.status } + adviceStatus))
        }
    }

    private fun listsOf(relays: Collection<RelayResult>): Map<RelayRole, List<NormalizedRelayUrl>> = RelayRole.CHECKUP_ORDER.associateWith { role -> relays.filter { role in it.roles }.map { it.relay } }

    private val june2 = 1780358400L // 2026-06-02

    /** The mockup's report (A1, A2, C): a missing outbox, a leaky DM relay, a stale indexer, an offline search relay. */
    fun doneWithProblems(now: Long = TimeUtils.now()): RelayCheckupState {
        val anonymousRefused = RelayCheck.Anonymous(shouldRefuse = true, served = 0, refusedMessage = "auth-required: please log in", status = CheckStatus.GOOD)
        val strangerOk = RelayCheck.Write(true, WriteOutcome.ACCEPTED, null, 380, false, CheckStatus.GOOD)
        val relays =
            listOf(
                relay(
                    "nos.lol",
                    180,
                    role(
                        RelayRole.OUTBOX,
                        RelayVerdict.GOOD,
                        allCurrent(),
                        holds(NOTES, NOTES),
                        RelayCheck.Holds(4870, 4912, exact = false, oldestFound = null, status = CheckStatus.GOOD),
                    ),
                    role(RelayRole.INBOX, RelayVerdict.GOOD, holds(3402, 3410), strangerOk),
                    role(RelayRole.KEY_PACKAGE, RelayVerdict.GOOD, holds(1, 1)),
                ),
                relay(
                    "nostr.mom",
                    240,
                    role(RelayRole.OUTBOX, RelayVerdict.GOOD, allCurrent(), holds(1208, NOTES)),
                    role(RelayRole.INBOX, RelayVerdict.GOOD, holds(3410, 3410), strangerOk),
                    role(RelayRole.KEY_PACKAGE, RelayVerdict.GOOD, holds(1, 1)),
                ),
                relay(
                    "relay.bitcoiner.social",
                    610,
                    role(RelayRole.OUTBOX, RelayVerdict.MISSING_DATA, allCurrent(), holds(798, NOTES, oldest = june2)),
                    evidence =
                        listOf(
                            Evidence("NEG-OPEN {\"authors\":[\"3bf0…\"]}", "798 ids · 412 missing (negentropy, 1.2 s)"),
                            Evidence("NIP-11 retention", "[{\"kinds\":[1],\"time\":15552000}]"),
                        ),
                ),
                relay(
                    "relay.primal.net",
                    95,
                    role(RelayRole.OUTBOX, RelayVerdict.GOOD, allCurrent(), holds(NOTES, NOTES)),
                    role(RelayRole.KEY_PACKAGE, RelayVerdict.GOOD, holds(1, 1)),
                ),
                relay(
                    "nostr.wine",
                    140,
                    role(
                        RelayRole.INBOX,
                        RelayVerdict.PAID,
                        RelayCheck.Write(true, WriteOutcome.PAYMENT_REQUIRED, "blocked: paid relay, see https://nostr.wine", 220, false, CheckStatus.WARN),
                    ),
                    common = listOf(connects(140), info("nostr.wine", paid = true, paymentsUrl = "https://nostr.wine/join"), ownWrite(300)),
                ),
                relay(
                    "auth.nostr1.com",
                    320,
                    role(
                        RelayRole.DM_INBOX,
                        RelayVerdict.GOOD,
                        holds(DMS, DMS),
                        strangerOk,
                        RelayCheck.Delivered(live = false, delivered = true, status = CheckStatus.GOOD),
                        anonymousRefused,
                        RelayCheck.LoggedInStranger(served = 0, refusedMessage = "restricted: only for the recipient", status = CheckStatus.GOOD),
                        RelayCheck.Deletion(deleted = true, status = CheckStatus.GOOD),
                    ),
                    role(
                        RelayRole.PRIVATE_HOME,
                        RelayVerdict.GOOD,
                        holds(37, 37),
                        RelayCheck.Delivered(live = false, delivered = true, status = CheckStatus.GOOD),
                        anonymousRefused,
                        RelayCheck.LoggedInStranger(served = 0, refusedMessage = "restricted: only for the author", status = CheckStatus.GOOD),
                        RelayCheck.Deletion(deleted = true, status = CheckStatus.GOOD),
                        RelayCheck.OthersVisible(authors = 0, events = 0, status = CheckStatus.GOOD),
                    ),
                    common = listOf(connects(320), info("auth.nostr1.com", auth = true), ownWrite(510)),
                ),
                relay(
                    "inbox.nostr.wine",
                    260,
                    role(RelayRole.DM_INBOX, RelayVerdict.GOOD, holds(DMS, DMS), strangerOk, anonymousRefused),
                    common = listOf(connects(260), info("inbox.nostr.wine", auth = true), ownWrite(420)),
                ),
                relay(
                    "relay.example.net",
                    210,
                    role(
                        RelayRole.DM_INBOX,
                        RelayVerdict.NOT_PRIVATE,
                        holds(DMS, DMS),
                        strangerOk,
                        RelayCheck.Anonymous(shouldRefuse = true, served = DMS, refusedMessage = null, status = CheckStatus.NOT_TESTED),
                    ),
                    common = listOf(connects(210), info("relay.example.net"), ownWrite(330)),
                    evidence =
                        listOf(
                            Evidence("REQ {\"kinds\":[1059],\"#p\":[\"3bf0…\"]} (no AUTH)", "64 EVENT · EOSE in 380 ms"),
                        ),
                ),
                relay(
                    "private.example.com",
                    400,
                    role(
                        RelayRole.PRIVATE_HOME,
                        RelayVerdict.NEEDS_LOGIN,
                        RelayCheck.Write(false, WriteOutcome.AUTH_REQUIRED, "auth-required: we only accept events from members", 400, false, CheckStatus.WARN),
                    ),
                ),
                relay(
                    "purplepag.es",
                    150,
                    role(
                        RelayRole.INDEXER,
                        RelayVerdict.STALE,
                        RelayCheck.Replaceables(
                            mapOf(
                                0 to ReplaceableState.CURRENT,
                                3 to ReplaceableState.CURRENT,
                                10002 to ReplaceableState.STALE,
                                10050 to ReplaceableState.CURRENT,
                            ).toImmutableMap(),
                            CheckStatus.WARN,
                        ),
                    ),
                ),
                relay("user.kindpag.es", 190, role(RelayRole.INDEXER, RelayVerdict.GOOD, allCurrent())),
                relay("indexer.coracle.social", 230, role(RelayRole.INDEXER, RelayVerdict.GOOD, allCurrent())),
                relay("relay.nostr.band", null, role(RelayRole.SEARCH, RelayVerdict.OFFLINE)),
                relay("search.nos.today", 280, role(RelayRole.SEARCH, RelayVerdict.GOOD, RelayCheck.Search(true, true, CheckStatus.GOOD))),
                relay("relay.damus.io", 120, role(RelayRole.FAVORITE, RelayVerdict.GOOD, RelayCheck.Sample(50, CheckStatus.GOOD))),
                relay(
                    "localhost:4869",
                    2,
                    role(RelayRole.LOCAL, RelayVerdict.GOOD, holds(NOTES, NOTES)),
                    common = listOf(connects(2), ownWrite(3)),
                ),
            )
        val indexersAndOutboxes = relays.filter { RelayRole.INDEXER in it.roles || RelayRole.OUTBOX in it.roles }
        val total = indexersAndOutboxes.size
        return RelayCheckupState(
            phase = CheckupPhase.DONE,
            startedAt = now - 180,
            finishedAt = now - 120,
            // The user kept the paid inbox relay: it keeps its verdict but leaves the count.
            snoozed = persistentSetOf(SnoozedProblem(url("nostr.wine"), RelayRole.INBOX, RelayVerdict.PAID)),
            relays = relays.associateBy { it.relay }.toImmutableMap(),
            roles = summarize(relays, listsOf(relays)).toImmutableList(),
            findability =
                persistentListOf(
                    FindabilityRow(0, total, total, persistentListOf(), persistentListOf(), CheckStatus.GOOD),
                    FindabilityRow(3, total, total, persistentListOf(), persistentListOf(), CheckStatus.GOOD),
                    FindabilityRow(10002, total - 1, total, persistentListOf(url("purplepag.es")), persistentListOf(), CheckStatus.WARN),
                    FindabilityRow(10050, total, total, persistentListOf(), persistentListOf(), CheckStatus.GOOD),
                ),
        )
    }

    /**
     * The delivery, privacy and indexing checks: a web-of-trust inbox, a paid one, one that never
     * delivers, a DM relay that keeps deleted wraps and one that serves any login, a public
     * "private" relay, two weak indexers, a proxy rated on the follows' posts, and estimated history.
     */
    fun doneWithDeliveryProblems(now: Long = TimeUtils.now()): RelayCheckupState {
        val strangerOk = RelayCheck.Write(true, WriteOutcome.ACCEPTED, null, 280, false, CheckStatus.GOOD)
        val anonymousRefused = RelayCheck.Anonymous(shouldRefuse = true, served = 0, refusedMessage = "auth-required: please log in", status = CheckStatus.GOOD)
        val deliveredById = RelayCheck.Delivered(live = false, delivered = true, status = CheckStatus.GOOD)
        val relays =
            listOf(
                relay(
                    "nos.lol",
                    180,
                    role(
                        RelayRole.OUTBOX,
                        RelayVerdict.GOOD,
                        allCurrent(),
                        RelayCheck.Holds(2000, 2000, exact = false, oldestFound = null, status = CheckStatus.GOOD),
                        RelayCheck.Holds(1200, 1214, exact = false, oldestFound = null, status = CheckStatus.WARN),
                    ),
                    role(RelayRole.INBOX, RelayVerdict.GOOD, holds(3410, 3410), strangerOk, RelayCheck.Delivered(live = true, delivered = true, status = CheckStatus.GOOD)),
                ),
                relay(
                    "wot.example.com",
                    210,
                    role(RelayRole.INBOX, RelayVerdict.TRUSTED_ONLY, RelayCheck.Write(true, WriteOutcome.RESTRICTED, "restricted: not in web of trust", 150, false, CheckStatus.BAD)),
                ),
                relay(
                    "paid-inbox.example.com",
                    230,
                    role(RelayRole.INBOX, RelayVerdict.STRANGERS_PAY, RelayCheck.Write(true, WriteOutcome.PAYMENT_REQUIRED, "restricted: payment required to post here", 160, false, CheckStatus.WARN)),
                ),
                relay(
                    "blackhole.example.com",
                    190,
                    role(RelayRole.INBOX, RelayVerdict.NOT_DELIVERED, strangerOk, RelayCheck.Delivered(live = true, delivered = false, status = CheckStatus.BAD)),
                    evidence = listOf(Evidence("live [\"REQ\",\"checkup\",{\"kinds\":[20166],\"#p\":[\"3bf0…\"]}]", "not delivered within 5000 ms")),
                ),
                relay(
                    "dm.nodelete.example.com",
                    260,
                    role(
                        RelayRole.DM_INBOX,
                        RelayVerdict.NO_DELETE,
                        holds(DMS, DMS),
                        strangerOk,
                        deliveredById,
                        anonymousRefused,
                        RelayCheck.LoggedInStranger(served = 0, refusedMessage = "restricted: only for the recipient", status = CheckStatus.GOOD),
                        RelayCheck.Deletion(deleted = false, status = CheckStatus.NOT_TESTED),
                    ),
                    common = listOf(connects(260), info("dm.nodelete.example.com", auth = true), ownWrite(420)),
                ),
                relay(
                    "dm.anylogin.example.com",
                    240,
                    role(
                        RelayRole.DM_INBOX,
                        RelayVerdict.NOT_PRIVATE,
                        holds(DMS, DMS),
                        strangerOk,
                        deliveredById,
                        anonymousRefused,
                        RelayCheck.LoggedInStranger(served = 3, refusedMessage = null, status = CheckStatus.NOT_TESTED),
                    ),
                    common = listOf(connects(240), info("dm.anylogin.example.com", auth = true), ownWrite(380)),
                ),
                relay(
                    "public.example.com",
                    170,
                    role(
                        RelayRole.PRIVATE_HOME,
                        RelayVerdict.PUBLIC,
                        holds(37, 37),
                        deliveredById,
                        anonymousRefused,
                        RelayCheck.Deletion(deleted = true, status = CheckStatus.GOOD),
                        RelayCheck.OthersVisible(authors = 14, events = 20, status = CheckStatus.WARN),
                    ),
                ),
                relay("index-partial.example.com", 200, role(RelayRole.INDEXER, RelayVerdict.PARTIAL_INDEX, allCurrent(), RelayCheck.FollowsLists(20, 14, 1, CheckStatus.WARN))),
                relay("index-poor.example.com", 220, role(RelayRole.INDEXER, RelayVerdict.POOR_INDEX, allCurrent(), RelayCheck.FollowsLists(20, 6, 0, CheckStatus.BAD))),
                relay("purplepag.es", 150, role(RelayRole.INDEXER, RelayVerdict.GOOD, allCurrent(), RelayCheck.FollowsLists(20, 19, 0, CheckStatus.GOOD))),
                relay("proxy.example.com", 130, role(RelayRole.PROXY, RelayVerdict.GOOD, RelayCheck.Sample(18, CheckStatus.GOOD, authors = 7, fromFollows = true))),
                relay("empty-proxy.example.com", 140, role(RelayRole.PROXY, RelayVerdict.MISSING_DATA, RelayCheck.Sample(0, CheckStatus.WARN, authors = 0, fromFollows = true))),
            )
        return RelayCheckupState(
            phase = CheckupPhase.DONE,
            startedAt = now - 180,
            finishedAt = now - 120,
            relays = relays.associateBy { it.relay }.toImmutableMap(),
            roles = summarize(relays, listsOf(relays)).toImmutableList(),
        )
    }

    /** Every relay does its job and every role has 3. */
    fun doneAllGood(now: Long = TimeUtils.now()): RelayCheckupState {
        val strangerOk = RelayCheck.Write(true, WriteOutcome.ACCEPTED, null, 310, false, CheckStatus.GOOD)
        val anonymousRefused = RelayCheck.Anonymous(shouldRefuse = true, served = 0, refusedMessage = "auth-required", status = CheckStatus.GOOD)
        val relays =
            listOf(
                relay(
                    "nos.lol",
                    180,
                    role(RelayRole.OUTBOX, RelayVerdict.GOOD, allCurrent(), holds(NOTES, NOTES)),
                    role(RelayRole.INBOX, RelayVerdict.GOOD, holds(3410, 3410), strangerOk),
                    role(RelayRole.KEY_PACKAGE, RelayVerdict.GOOD, holds(1, 1)),
                    role(RelayRole.INDEXER, RelayVerdict.GOOD, allCurrent()),
                    checkedAt = now - 3 * TimeUtils.ONE_DAY,
                ),
                relay(
                    "nostr.mom",
                    240,
                    role(RelayRole.OUTBOX, RelayVerdict.GOOD, allCurrent(), holds(1208, NOTES)),
                    role(RelayRole.INBOX, RelayVerdict.GOOD, holds(3410, 3410), strangerOk),
                    role(RelayRole.KEY_PACKAGE, RelayVerdict.GOOD, holds(1, 1)),
                    role(RelayRole.INDEXER, RelayVerdict.GOOD, allCurrent()),
                ),
                relay(
                    "relay.primal.net",
                    95,
                    role(RelayRole.OUTBOX, RelayVerdict.GOOD, allCurrent(), holds(NOTES, NOTES)),
                    role(RelayRole.INBOX, RelayVerdict.GOOD, holds(3409, 3410), strangerOk),
                    role(RelayRole.KEY_PACKAGE, RelayVerdict.GOOD, holds(1, 1)),
                    role(RelayRole.INDEXER, RelayVerdict.GOOD, allCurrent()),
                ),
                relay(
                    "auth.nostr1.com",
                    320,
                    role(RelayRole.DM_INBOX, RelayVerdict.GOOD, holds(DMS, DMS), strangerOk, anonymousRefused),
                    role(RelayRole.PRIVATE_HOME, RelayVerdict.GOOD, holds(37, 37), anonymousRefused),
                ),
                relay(
                    "inbox.nostr.wine",
                    260,
                    role(RelayRole.DM_INBOX, RelayVerdict.GOOD, holds(DMS, DMS), strangerOk, anonymousRefused),
                    role(RelayRole.PRIVATE_HOME, RelayVerdict.GOOD, holds(37, 37), anonymousRefused),
                ),
                relay(
                    "relay.0xchat.com",
                    310,
                    role(RelayRole.DM_INBOX, RelayVerdict.GOOD, holds(DMS, DMS), strangerOk, anonymousRefused),
                    role(RelayRole.PRIVATE_HOME, RelayVerdict.GOOD, holds(37, 37), anonymousRefused),
                ),
                relay("search.nos.today", 280, role(RelayRole.SEARCH, RelayVerdict.GOOD, RelayCheck.Search(true, true, CheckStatus.GOOD))),
                relay("relay.ditto.pub", 210, role(RelayRole.SEARCH, RelayVerdict.GOOD, RelayCheck.Search(true, true, CheckStatus.GOOD))),
                relay("antiprimal.net", 330, role(RelayRole.SEARCH, RelayVerdict.GOOD, RelayCheck.Search(true, true, CheckStatus.GOOD))),
            )
        val total = 3
        return RelayCheckupState(
            phase = CheckupPhase.DONE,
            startedAt = now - 3 * TimeUtils.ONE_DAY - 60,
            finishedAt = now - 3 * TimeUtils.ONE_DAY,
            relays = relays.associateBy { it.relay }.toImmutableMap(),
            roles = summarize(relays, listsOf(relays)).toImmutableList(),
            findability =
                listOf(0, 3, 10002, 10050)
                    .map { FindabilityRow(it, total, total, persistentListOf(), persistentListOf(), CheckStatus.GOOD) }
                    .toImmutableList(),
        )
    }

    /** Screen B: 9 of 14 relays done, three mid-check, two waiting. */
    fun running(now: Long = TimeUtils.now()): RelayCheckupState {
        val done = doneWithProblems(now).relays.values.toList()
        val doneHosts = setOf("nos.lol", "nostr.mom", "relay.primal.net", "purplepag.es", "relay.nostr.band", "user.kindpag.es", "search.nos.today", "relay.damus.io", "localhost:4869")
        val finished =
            done.filter {
                it.relay.url
                    .removePrefix("wss://")
                    .removeSuffix("/") in doneHosts
            }
        val inProgress =
            listOf(
                relay(
                    "relay.bitcoiner.social",
                    610,
                    role(RelayRole.OUTBOX, RelayVerdict.NOT_TESTED),
                    phase = RelayCheckPhase.COMPARING_EVENTS,
                    progress = Progress(1, 2),
                ),
                relay("auth.nostr1.com", 320, role(RelayRole.DM_INBOX, RelayVerdict.NOT_TESTED), role(RelayRole.PRIVATE_HOME, RelayVerdict.NOT_TESTED), phase = RelayCheckPhase.WRITING),
                relay("relay.example.net", 210, role(RelayRole.DM_INBOX, RelayVerdict.NOT_TESTED), phase = RelayCheckPhase.READING_ANONYMOUSLY),
                relay("inbox.nostr.wine", null, role(RelayRole.DM_INBOX, RelayVerdict.NOT_TESTED), common = emptyList(), phase = RelayCheckPhase.WAITING),
                relay("private.example.com", null, role(RelayRole.PRIVATE_HOME, RelayVerdict.NOT_TESTED), common = emptyList(), phase = RelayCheckPhase.WAITING),
            )
        val all = finished + inProgress
        return RelayCheckupState(
            phase = CheckupPhase.RUNNING,
            startedAt = now - 20,
            relays = all.associateBy { it.relay }.toImmutableMap(),
        )
    }

    /** Never run: the explainer and the big button. */
    fun idle(): RelayCheckupState = RelayCheckupState()

    /** The run could not start: the device is offline. */
    fun failure(): RelayCheckupState = RelayCheckupState(phase = CheckupPhase.DONE, failure = CheckupFailure.OFFLINE)
}
