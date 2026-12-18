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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf

/*
 * The shared result model of the Relay Checkup (plan §4). The engine fills it, the Checkup, Finder
 * and Move screens render it. Nothing here is a user-facing string: the UI maps every enum to a
 * `Res.string`. Relay messages (OK/CLOSED reasons) are kept verbatim as evidence.
 */

/** Traffic-light colour of a check, a verdict or a role. */
enum class CheckStatus(
    /** Higher is worse: what a summary of several statuses shows. */
    val severity: Int,
) {
    NOT_TESTED(0),
    GOOD(1),
    RUNNING(2),
    WARN(3),
    BAD(4),
}

/** How the relay answered a plain read. */
enum class RelayReach { CONNECTED, AUTH_REQUIRED, REFUSED, OFFLINE, TIMEOUT, BLOCKED, WAITING_FOR_TOR }

/** What the relay did with a probe event. */
enum class WriteOutcome { ACCEPTED, AUTH_REQUIRED, RATE_LIMITED, PAYMENT_REQUIRED, RESTRICTED, POW, REJECTED, NO_ANSWER, UNREACHABLE, NOT_TESTED }

/**
 * One relay's verdict in one role (plan §4, "Verdicts per relay and role"). A [note] verdict is a
 * working relay with something worth knowing (it only takes people it trusts, it is slow): its
 * status is GOOD, so it never counts as a problem, and the report shows it as a note.
 */
enum class RelayVerdict(
    val status: CheckStatus,
    val note: Boolean = false,
) {
    GOOD(CheckStatus.GOOD),

    /** Works, but answered slowly. */
    SLOW(CheckStatus.GOOD, note = true),
    MISSING_DATA(CheckStatus.WARN),
    STALE(CheckStatus.WARN),

    /** A private-storage relay that serves the user's drafts and app data to strangers. */
    LEAKY(CheckStatus.BAD),

    /**
     * A DM inbox that serves the user's gift wraps to strangers. They are encrypted and hide the
     * sender, and the relay does its job (takes DMs, hands them over), so it is only worth knowing.
     */
    NOT_PRIVATE(CheckStatus.GOOD, note = true),
    READ_ONLY(CheckStatus.BAD),
    PAID(CheckStatus.WARN),
    NEEDS_LOGIN(CheckStatus.WARN),
    OFFLINE(CheckStatus.BAD),

    /** Took the probe (a stranger's mention or DM, the user's private item) but never handed it to the user. */
    NOT_DELIVERED(CheckStatus.BAD),

    /**
     * An inbox that only takes events from people it trusts (web of trust, allow list). A choice
     * many users make to keep spam out, not a fault: strangers outside it can't reach the user here.
     */
    TRUSTED_ONLY(CheckStatus.GOOD, note = true),

    /** An inbox where strangers must pay to post: a spam filter the user may want, not a fault. */
    STRANGERS_PAY(CheckStatus.GOOD, note = true),

    /** A DM inbox that kept a gift wrap after its recipient asked to delete it (NIP-59, NIP-09): DMs still work. */
    NO_DELETE(CheckStatus.GOOD, note = true),

    /** A private-storage relay that serves other people's posts: a public relay. */
    PUBLIC(CheckStatus.WARN),

    /** An indexer missing some of the user's follows' relay lists (see [RoleExpectations.FOLLOWS_GOOD_RATIO]): still useful. */
    PARTIAL_INDEX(CheckStatus.GOOD, note = true),

    /** An indexer missing most of them (below [RoleExpectations.FOLLOWS_WARN_RATIO]). */
    POOR_INDEX(CheckStatus.BAD),

    NOT_TESTED(CheckStatus.NOT_TESTED),
}

/** Where a relay's check is right now, so the running screen can say what it is doing. */
enum class RelayCheckPhase {
    WAITING,
    CONNECTING,
    LOGGING_IN,
    READING_INFO,
    COMPARING_EVENTS,
    WRITING,
    WRITING_AS_STRANGER,
    READING_ANONYMOUSLY,
    SEARCHING,
    DONE,
}

/** One replaceable event of the user (0, 3, 10002, 10050, 10051, …) on one relay. */
enum class ReplaceableState { CURRENT, STALE, MISSING }

/** One line of a relay's report (plan screen C). */
@Immutable
sealed interface RelayCheck {
    val status: CheckStatus

    /** The connection: [reach], the socket's ping and how long the read took. */
    @Immutable
    data class Connects(
        val reach: RelayReach,
        val connectMs: Int?,
        val readMs: Long?,
        override val status: CheckStatus,
        /** The relay's own words when it refused the read (`restricted: members only`). */
        val message: String? = null,
    ) : RelayCheck

    /** What the NIP-11 document says; [info] null with [error] when it has none. */
    @Immutable
    data class Info(
        val info: Nip11RelayInformation?,
        val error: String?,
        val paid: Boolean,
        val authRequired: Boolean,
        val paymentsUrl: String?,
        override val status: CheckStatus,
    ) : RelayCheck

    /** A probe event: the user's own (ephemeral 20166) or, when [asStranger], a throwaway key's. */
    @Immutable
    data class Write(
        val asStranger: Boolean,
        val outcome: WriteOutcome,
        val message: String?,
        val elapsedMs: Long?,
        val afterLogin: Boolean,
        override val status: CheckStatus,
    ) : RelayCheck

    /** The user's replaceables on this relay compared with the newest the app knows, per kind. */
    @Immutable
    data class Replaceables(
        val kinds: ImmutableMap<Int, ReplaceableState>,
        override val status: CheckStatus,
        /** Kinds read as a bonus ([RoleExpectations.optionalKinds]): shown, never graded or sent. */
        val optional: ImmutableMap<Int, ReplaceableState> = persistentMapOf(),
    ) : RelayCheck

    /**
     * The role's events ([role]'s filter, e.g. `authors=[me]` for the outbox, `#p=[me]` kind 1059 for
     * DMs) this relay serves, compared with [expected]: the union of the role's other relays, or the
     * app's own copy when the role has a single relay. [exact] is true when ids were compared
     * (negentropy or a full page-through), false for a NIP-45 estimate. [oldestFound] is the oldest
     * `created_at` it served, a hint of retention.
     */
    @Immutable
    data class Holds(
        val found: Int,
        val expected: Int,
        val exact: Boolean,
        val oldestFound: Long?,
        override val status: CheckStatus,
        /** True for the NIP-45 count of history older than the exact window: always an estimate. */
        val olderHistory: Boolean = false,
    ) : RelayCheck {
        val missing: Int get() = (expected - found).coerceAtLeast(0)
    }

    /**
     * A read without logging in. [shouldRefuse] is true for DM and private relays (they must not
     * serve the user's events to strangers), false for outbox and key package relays (they must).
     * [served] is how many of the user's events the anonymous connection got.
     */
    @Immutable
    data class Anonymous(
        val shouldRefuse: Boolean,
        val served: Int,
        val refusedMessage: String?,
        override val status: CheckStatus,
        /** The reader logged in when asked (NIP-42): a refusal came after the login. */
        val loggedIn: Boolean = false,
    ) : RelayCheck

    /**
     * A NIP-50 search for the user's name (or [RoleExpectations.FALLBACK_SEARCH_TERM]). Graded on
     * whether the relay searches ([answered]); [foundUser] is a bonus.
     */
    @Immutable
    data class Search(
        val supportsNip50: Boolean,
        val foundUser: Boolean,
        override val status: CheckStatus,
        val answered: Boolean = true,
    ) : RelayCheck

    /**
     * A sample read for relays that hold nothing of the user (proxy, favorite feeds). With
     * [fromFollows] it asked for recent posts of the user's follows, [authors] of whom it served.
     */
    @Immutable
    data class Sample(
        val events: Int,
        override val status: CheckStatus,
        val authors: Int? = null,
        val fromFollows: Boolean = false,
    ) : RelayCheck

    /**
     * Whether a probe the relay accepted reached the user: the stranger's mention on the user's own
     * live subscription ([live], inbox), or the stranger's gift wrap or the user's private item read
     * back by id as the logged-in user (DM inbox, private storage).
     */
    @Immutable
    data class Delivered(
        val live: Boolean,
        val delivered: Boolean,
        override val status: CheckStatus,
    ) : RelayCheck

    /**
     * A read of the user's DMs or private items by a stranger who logged in with its own key
     * (NIP-42). [served] above zero means anyone with an account can download them.
     */
    @Immutable
    data class LoggedInStranger(
        val served: Int,
        val refusedMessage: String?,
        override val status: CheckStatus,
    ) : RelayCheck

    /** Whether the probe was gone after the user's NIP-09 deletion request. */
    @Immutable
    data class Deletion(
        val deleted: Boolean,
        override val status: CheckStatus,
    ) : RelayCheck

    /** Recent events the logged-in user can see here from [authors] other people: a private relay has none. */
    @Immutable
    data class OthersVisible(
        val authors: Int,
        val events: Int,
        override val status: CheckStatus,
    ) : RelayCheck

    /**
     * The relay lists (10002) of [sampled] of the user's follows: [found] served, [stale] of them
     * older than the newest the app knows.
     */
    @Immutable
    data class FollowsLists(
        val sampled: Int,
        val found: Int,
        val stale: Int,
        override val status: CheckStatus,
    ) : RelayCheck {
        val current: Int get() = (found - stale).coerceAtLeast(0)
    }
}

/** One relay in one role: its verdict and the checks behind it. */
@Immutable
data class RelayRoleResult(
    val role: RelayRole,
    val verdict: RelayVerdict,
    val checks: ImmutableList<RelayCheck> = persistentListOf(),
) {
    val holds: RelayCheck.Holds? get() = checks.firstNotNullOfOrNull { it as? RelayCheck.Holds }
}

/** The raw exchange behind a check, for the report's "Evidence" section. Verbatim protocol text. */
@Immutable
data class Evidence(
    val sent: String,
    val received: String,
)

/** Everything the Checkup learned about one relay, across every role it holds. */
@Immutable
data class RelayResult(
    val relay: NormalizedRelayUrl,
    val roles: ImmutableSet<RelayRole>,
    val phase: RelayCheckPhase = RelayCheckPhase.WAITING,
    /** Progress inside [phase] when it has one, e.g. 640 of 1,210 events compared. */
    val progress: Progress? = null,
    /** Checks that do not depend on the role: connection, NIP-11, the user's own write. */
    val common: ImmutableList<RelayCheck> = persistentListOf(),
    val perRole: ImmutableMap<RelayRole, RelayRoleResult> = persistentMapOf(),
    val evidence: ImmutableList<Evidence> = persistentListOf(),
    val checkedAt: Long? = null,
) {
    val connectMs: Int? get() = common.firstNotNullOfOrNull { (it as? RelayCheck.Connects)?.connectMs }

    /** The worst verdict across roles, what a single pill shows. */
    val worst: RelayVerdict
        get() = perRole.values.map { it.verdict }.maxWithOrNull(VERDICT_ORDER) ?: RelayVerdict.NOT_TESTED
}

/** Worse first by status; at the same status a note outranks a plain verdict, so it gets said. */
val VERDICT_ORDER: Comparator<RelayVerdict> = compareBy<RelayVerdict> { it.status.severity }.thenBy { it.note }

@Immutable
data class Progress(
    val done: Int,
    val total: Int,
)

/** Role-level advice about how many relays the role has (plan §4, "Relay count per role"). */
enum class RoleCountAdvice { OK, EMPTY, TOO_FEW, MORE_THAN_IDEAL }

@Immutable
data class RoleSummary(
    val role: RelayRole,
    val relays: ImmutableList<NormalizedRelayUrl>,
    /** Relays whose verdict in this role is GOOD or only SLOW. */
    val healthy: Int,
    val advice: RoleCountAdvice,
    /** How many more relays [advice] asks for; 0 unless TOO_FEW or EMPTY. */
    val toAdd: Int,
    val status: CheckStatus,
)

/** "Can others find you?": one of the user's replaceables across the indexers and outboxes. */
@Immutable
data class FindabilityRow(
    val kind: Int,
    val upToDate: Int,
    val total: Int,
    /** Relays that hold an older copy, or none. */
    val stale: ImmutableList<NormalizedRelayUrl>,
    val missing: ImmutableList<NormalizedRelayUrl>,
    val status: CheckStatus,
)

enum class CheckupPhase { IDLE, RUNNING, DONE }

/** The whole Checkup screen's state. */
@Immutable
data class RelayCheckupState(
    val phase: CheckupPhase = CheckupPhase.IDLE,
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    val relays: ImmutableMap<NormalizedRelayUrl, RelayResult> = persistentMapOf(),
    val roles: ImmutableList<RoleSummary> = persistentListOf(),
    val findability: ImmutableList<FindabilityRow> = persistentListOf(),
    /** Set when the run could not start or stopped early. */
    val failure: CheckupFailure? = null,
    /** Problems the user snoozed: they keep their verdict but leave [problemCount] until the verdict changes. */
    val snoozed: ImmutableSet<SnoozedProblem> = persistentSetOf(),
    /** The lists the running (or last) run checks; the report may cover more, from earlier runs. */
    val scope: ImmutableSet<RelayRole> = persistentSetOf(),
    /** When each list the report covers was last checked: lists checked on their own differ. */
    val roleCheckedAt: ImmutableMap<RelayRole, Long> = persistentMapOf(),
    /** What the last "Send latest lists" of one relay did, per relay, until the next run. */
    val sent: ImmutableMap<NormalizedRelayUrl, SendListsResult> = persistentMapOf(),
) {
    /** True when the running (or last) run checked only some of the lists. */
    val isPartialRun: Boolean get() = scope.isNotEmpty() && !scope.containsAll(RelayRole.CHECKUP_ORDER)

    val relaysDone: Int get() = relays.values.count { it.phase == RelayCheckPhase.DONE }

    fun isSnoozed(
        relay: NormalizedRelayUrl,
        role: RelayRole,
    ): Boolean = snoozed.any { it.relay == relay && it.role == role }

    /**
     * Problems the hero counts: every non-good (relay, role) pair not snoozed, every role with no
     * relays (but the [RelayRole.optional] ones), every stale index row. A role with relays but fewer than the ideal is advice
     * ([RoleCountAdvice.TOO_FEW]), not a problem: it does not count here.
     */
    val problemCount: Int
        get() =
            relays.values.sumOf { r ->
                r.perRole.values.count { (it.verdict.status == CheckStatus.WARN || it.verdict.status == CheckStatus.BAD) && !isSnoozed(r.relay, it.role) }
            } +
                roles.count { it.advice == RoleCountAdvice.EMPTY && !it.role.optional } +
                findability.count { it.status == CheckStatus.WARN || it.status == CheckStatus.BAD }

    /** Relays with at least one problem not snoozed, in any list: the unit of the ring's "6 of 16". */
    val problemRelayCount: Int
        get() =
            relays.values.count { r ->
                r.perRole.values.any { (it.verdict.status == CheckStatus.WARN || it.verdict.status == CheckStatus.BAD) && !isSnoozed(r.relay, it.role) }
            }
}

enum class CheckupFailure { NO_RELAYS, OFFLINE, SIGNER_CANNOT_SIGN }

/** A problem the user chose to hide: [relay]'s [verdict] in [role]. A different verdict brings it back. */
@Immutable
data class SnoozedProblem(
    val relay: NormalizedRelayUrl,
    val role: RelayRole,
    val verdict: RelayVerdict,
)

/**
 * What "Send latest lists" did: the relays it [tried], those that [took] the lists and now serve
 * them, and those that accepted them yet still serve an old copy or none ([notKept]). The rest
 * refused; [refusal] holds a single relay's own words for it.
 */
@Immutable
data class SendListsResult(
    val tried: Int,
    val took: Int,
    val notKept: Int,
    val refusal: String? = null,
) {
    val refused: Int get() = tried - took - notKept
}
