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

import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayReach
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.RoleExpectations
import com.vitorpamplona.amethyst.commons.relays.checkup.WriteOutcome
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * One thing a relay must do to suit a role (plan §5, "Role fit"). Each criterion reads the relay's
 * NIP-11 claims and NIP-66 reports first, and the Checkup's checks override them once the relay has
 * been tested: what the relay did beats what it says about itself.
 */
enum class FitCriterion(
    /** A soft criterion failing makes a relay a lesser fit (GOOD at best), not a POOR one. */
    val soft: Boolean = false,
) {
    /** The relay answers at all. Every role needs it. */
    REACHABLE,

    /** Takes the user's own events. */
    ACCEPTS_OWN_WRITE,

    /** Takes an event from someone the relay has never seen (people writing to the user). */
    ACCEPTS_STRANGER_WRITE,

    /** Free, or paid with a way to pay (`payments_url`). */
    FREE_OR_PAYABLE,

    /** Serves the user's events without a login, so other people's apps can read them. */
    OPEN_READ,

    /** Asks for a login (NIP-42) before it serves the user's events: DMs and private data stay private. */
    AUTH_TO_READ,

    /** Does not announce a short retention for regular notes. */
    KEEPS_HISTORY,

    /** Answers NIP-50 searches. */
    SEARCHABLE,

    /** Holds the relay lists (10002) of many people: of the user's follows, once tested. */
    INDEXES_RELAY_LISTS,

    /** Hands back what it accepted: a stranger's mention or DM to the user, the user's private item. */
    DELIVERS,

    /** Holds only the user's own data: no other people's posts (private storage). */
    KEEPS_OTHERS_OUT,

    /** Lets the user delete gift wraps sent to them (NIP-59). A lesser fit without it, not a poor one. */
    LETS_YOU_DELETE(soft = true),
}

/**
 * What a good relay for each role does, as data: the plan's §5 table. The Checkup's per-role
 * expectations (§4) test the same promises; this is the Finder's view of them, readable before a
 * relay has been tested.
 */
object RoleFitRules {
    /**
     * The write and privacy criteria come from the Checkup's [RoleExpectations], so the Finder rates
     * a relay on the same promises the Checkup tests; only the Finder's extras (price, retention,
     * indexing) are listed here.
     */
    fun criteria(role: RelayRole): List<FitCriterion> =
        buildList {
            add(FitCriterion.REACHABLE)
            // The Checkup also writes to local relays; nobody finds one through the Finder.
            if (RoleExpectations.writesOwn(role) && role != RelayRole.LOCAL) add(FitCriterion.ACCEPTS_OWN_WRITE)
            if (RoleExpectations.strangerWrite(role) != RoleExpectations.StrangerWrite.NONE) add(FitCriterion.ACCEPTS_STRANGER_WRITE)
            if (role == RelayRole.OUTBOX) add(FitCriterion.FREE_OR_PAYABLE)
            RoleExpectations.anonymousProbe(role, ANY_PUBKEY)?.let { add(if (it.shouldRefuse) FitCriterion.AUTH_TO_READ else FitCriterion.OPEN_READ) }
            if (role == RelayRole.OUTBOX) add(FitCriterion.KEEPS_HISTORY)
            if (RoleExpectations.searches(role)) add(FitCriterion.SEARCHABLE)
            if (role == RelayRole.INDEXER) add(FitCriterion.INDEXES_RELAY_LISTS)
            if (RoleExpectations.delivery(role) != RoleExpectations.Delivery.NONE) add(FitCriterion.DELIVERS)
            if (RoleExpectations.checksOthers(role)) add(FitCriterion.KEEPS_OTHERS_OUT)
            if (RoleExpectations.shouldDelete(role)) add(FitCriterion.LETS_YOU_DELETE)
        }

    /**
     * Only the shape of [RoleExpectations.anonymousProbe] is read here, never its filter. Still a
     * full-length key: a filter logs an error for each author that is not one.
     */
    const val ANY_PUBKEY = "0000000000000000000000000000000000000000000000000000000000000000"

    /** The NIP-66 hint that a discovered relay may suit [role], before its NIP-11 is read. */
    fun nip66Suits(
        role: RelayRole,
        report: Nip66RelayReport,
    ): Boolean =
        when (role) {
            RelayRole.SEARCH -> 50 in report.supportedNips

            RelayRole.DM_INBOX, RelayRole.PRIVATE_HOME -> 42 in report.supportedNips || report.requiresAuth == true

            // An outbox's readers log in when asked; a key package must be readable without.
            RelayRole.KEY_PACKAGE -> report.requiresAuth != true

            else -> true
        }

    /** Retention below this, for regular notes, does not count as "keeps history". */
    const val MIN_HISTORY_SECONDS = 90L * 24 * 60 * 60

    /** Below this many events kept, a retention rule does not count as "keeps history". */
    const val MIN_HISTORY_COUNT = 1000
}

/** What the Finder knows about one relay when it rates it. */
data class FitEvidence(
    val info: Nip11RelayInformation? = null,
    val nip66: Nip66RelayReport? = null,
    val result: RelayResult? = null,
    /** Someone else reached it lately; null when nobody told us. The user's own check outweighs it. */
    val reachable: Boolean? = null,
    /** True when the app ships this relay as a default for the role (search, indexer). */
    val roleDefault: Boolean = false,
)

/** Each of [role]'s criteria with true (meets it), false (fails it) or null (not known yet). */
fun evaluateFit(
    role: RelayRole,
    evidence: FitEvidence,
): List<Pair<FitCriterion, Boolean?>> = RoleFitRules.criteria(role).map { it to (evidence.verdictSays(it, role) ?: evidence.meets(it, role)) }

/**
 * The Checkup's verdict for the role, where it settles a criterion: a leaky DM or private relay, a
 * refused write the role needs, an outbox that will not serve anonymous readers, an offline relay.
 */
private fun FitEvidence.verdictSays(
    criterion: FitCriterion,
    role: RelayRole,
): Boolean? {
    val verdict = result?.perRole?.get(role)?.verdict ?: return null
    return when {
        verdict == RelayVerdict.OFFLINE && criterion == FitCriterion.REACHABLE -> false

        (verdict == RelayVerdict.LEAKY || verdict == RelayVerdict.NOT_PRIVATE) && criterion == FitCriterion.AUTH_TO_READ -> false

        verdict == RelayVerdict.NEEDS_LOGIN && criterion == FitCriterion.OPEN_READ -> false

        verdict == RelayVerdict.READ_ONLY && (criterion == FitCriterion.ACCEPTS_OWN_WRITE || criterion == FitCriterion.ACCEPTS_STRANGER_WRITE) -> false

        // A web-of-trust or paid inbox is a choice the user may make, but a poor fit: not everyone reaches them.
        (verdict == RelayVerdict.TRUSTED_ONLY || verdict == RelayVerdict.STRANGERS_PAY) && criterion == FitCriterion.ACCEPTS_STRANGER_WRITE -> false

        verdict == RelayVerdict.NOT_DELIVERED && criterion == FitCriterion.DELIVERS -> false

        verdict == RelayVerdict.PUBLIC && criterion == FitCriterion.KEEPS_OTHERS_OUT -> false

        verdict == RelayVerdict.NO_DELETE && criterion == FitCriterion.LETS_YOU_DELETE -> false

        verdict == RelayVerdict.POOR_INDEX && criterion == FitCriterion.INDEXES_RELAY_LISTS -> false

        else -> null
    }
}

/**
 * Folds [evaluateFit] into a [RoleFit]: POOR when any criterion fails, GREAT when all are met,
 * GOOD when at least one besides reachability is met and none fails (or only a
 * [FitCriterion.soft] one), UNKNOWN otherwise.
 */
fun roleFit(
    role: RelayRole,
    evidence: FitEvidence,
): RoleFit = foldFit(evaluateFit(role, evidence))

fun foldFit(ticks: List<Pair<FitCriterion, Boolean?>>): RoleFit =
    when {
        ticks.any { it.second == false && !it.first.soft } -> RoleFit.POOR
        ticks.any { it.second == false } -> RoleFit.GOOD
        ticks.isNotEmpty() && ticks.all { it.second == true } -> RoleFit.GREAT
        ticks.any { it.first != FitCriterion.REACHABLE && it.second == true } -> RoleFit.GOOD
        else -> RoleFit.UNKNOWN
    }

private fun FitEvidence.checks(role: RelayRole): List<RelayCheck> {
    val r = result ?: return emptyList()
    return r.common + (r.perRole[role]?.checks ?: emptyList())
}

private inline fun <reified T : RelayCheck> FitEvidence.check(
    role: RelayRole,
    crossinline predicate: (T) -> Boolean = { true },
): T? = checks(role).firstOrNull { it is T && predicate(it) } as T?

private fun FitEvidence.meets(
    criterion: FitCriterion,
    role: RelayRole,
): Boolean? =
    when (criterion) {
        FitCriterion.REACHABLE -> {
            when (check<RelayCheck.Connects>(role)?.reach) {
                RelayReach.CONNECTED, RelayReach.AUTH_REQUIRED -> true
                RelayReach.OFFLINE, RelayReach.TIMEOUT, RelayReach.REFUSED -> false
                else -> reachable
            }
        }

        FitCriterion.ACCEPTS_OWN_WRITE -> {
            check<RelayCheck.Write>(role) { !it.asStranger }?.outcome?.let { writeFit(it, payableCounts = true) }
        }

        FitCriterion.ACCEPTS_STRANGER_WRITE -> {
            check<RelayCheck.Write>(role) { it.asStranger }?.outcome?.let { writeFit(it, payableCounts = false) }
        }

        FitCriterion.FREE_OR_PAYABLE -> {
            val paid = info?.limitation?.payment_required ?: nip66?.requiresPayment
            when {
                paid == null -> if (info != null) true else null
                !paid -> true
                else -> info?.let { !it.payments_url.isNullOrBlank() }
            }
        }

        FitCriterion.OPEN_READ -> {
            val anonymous = check<RelayCheck.Anonymous>(role) { !it.shouldRefuse }
            // Readers who log in when asked (an outbox's): a relay that wants AUTH is still open to them.
            val readersLogIn = RoleExpectations.anonymousProbe(role, RoleFitRules.ANY_PUBKEY)?.loggedIn == true
            when {
                anonymous != null && anonymous.served > 0 -> true
                anonymous != null && anonymous.refusedMessage != null -> false
                readersLogIn -> if (info != null || nip66 != null) true else null
                check<RelayCheck.Connects>(role)?.reach == RelayReach.AUTH_REQUIRED -> false
                info?.limitation?.auth_required == true -> false
                nip66?.requiresAuth == true -> false
                info != null -> true
                else -> null
            }
        }

        FitCriterion.AUTH_TO_READ -> {
            val anonymous = check<RelayCheck.Anonymous>(role) { it.shouldRefuse }
            val stranger = check<RelayCheck.LoggedInStranger>(role)
            when {
                anonymous != null && anonymous.served > 0 -> false

                stranger != null && stranger.served > 0 -> false

                anonymous != null && anonymous.refusedMessage != null -> true

                info?.limitation?.auth_required == true -> true

                nip66?.requiresAuth == true -> true

                // A relay that does not speak NIP-42 cannot ask anyone to log in: it serves to all.
                info != null && !info.supports(42) -> false

                info == null && nip66 != null && nip66.supportedNips.isNotEmpty() && 42 !in nip66.supportedNips -> false

                else -> null
            }
        }

        FitCriterion.KEEPS_HISTORY -> {
            val holds = check<RelayCheck.Holds>(role)
            val oldest = holds?.oldestFound
            when {
                oldest != null && oldest < TimeUtils.now() - RoleFitRules.MIN_HISTORY_SECONDS -> true
                info == null -> null
                info.retention.orEmpty().any { it.coversNotes() && it.isShort() } -> false
                else -> true
            }
        }

        FitCriterion.SEARCHABLE -> {
            val search = check<RelayCheck.Search>(role)
            when {
                search != null -> search.supportsNip50
                roleDefault -> true
                info != null -> info.supports(50)
                nip66 != null && 50 in nip66.supportedNips -> true
                else -> null
            }
        }

        FitCriterion.INDEXES_RELAY_LISTS -> {
            when (check<RelayCheck.FollowsLists>(role)?.status) {
                CheckStatus.GOOD -> true
                CheckStatus.BAD -> false
                else -> if (roleDefault) true else null
            }
        }

        FitCriterion.DELIVERS -> {
            check<RelayCheck.Delivered>(role)?.delivered
        }

        FitCriterion.KEEPS_OTHERS_OUT -> {
            check<RelayCheck.OthersVisible>(role)?.let { it.authors == 0 }
        }

        FitCriterion.LETS_YOU_DELETE -> {
            check<RelayCheck.Deletion>(role)?.deleted
        }
    }

private fun writeFit(
    outcome: WriteOutcome,
    payableCounts: Boolean,
): Boolean? =
    when (outcome) {
        WriteOutcome.ACCEPTED -> true

        // The user can pay for their own relay; a stranger writing to them cannot.
        WriteOutcome.PAYMENT_REQUIRED -> if (payableCounts) null else false

        WriteOutcome.AUTH_REQUIRED, WriteOutcome.RESTRICTED, WriteOutcome.POW, WriteOutcome.REJECTED -> false

        WriteOutcome.RATE_LIMITED, WriteOutcome.NO_ANSWER, WriteOutcome.UNREACHABLE, WriteOutcome.NOT_TESTED -> null
    }

private fun Nip11RelayInformation.supports(nip: Int): Boolean = supported_nips.orEmpty().any { it.trim() == nip.toString() }

private fun Nip11RelayInformation.RelayInformationRetentionData.coversNotes(): Boolean {
    val plain = kinds
    val ranges = kindRanges
    if (plain.isNullOrEmpty() && ranges.isNullOrEmpty()) return true
    return plain?.contains(1) == true || ranges?.any { 1 in it } == true
}

private fun Nip11RelayInformation.RelayInformationRetentionData.isShort(): Boolean {
    val seconds = time
    val max = count
    return (seconds != null && seconds < RoleFitRules.MIN_HISTORY_SECONDS) || (max != null && max < RoleFitRules.MIN_HISTORY_COUNT)
}
