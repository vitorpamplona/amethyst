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

/*
 * The report as the user reads it: each relay once, in the group that says what to do about it.
 * The per-list detail stays in [RelayCheckupState]; this only sorts it, so every screen (phone,
 * wide, Finder) groups the same way.
 */

/** What the report asks of the user about a relay, most urgent first. */
enum class ReportTier {
    /** Something to fix: it leaks, refuses the user's posts, misses their data, never delivers. */
    FIX,

    /** It never answered (down, gone, or blocked on this network or Tor). Removing it is the fix. */
    NO_ANSWER,

    /** It works, with something worth knowing: only people it trusts reach the user here, it is slow. */
    NOTE,

    FINE,

    NOT_TESTED,
}

fun RelayVerdict.tier(): ReportTier =
    when {
        this == RelayVerdict.NOT_TESTED -> ReportTier.NOT_TESTED
        this == RelayVerdict.OFFLINE -> ReportTier.NO_ANSWER
        note -> ReportTier.NOTE
        status == CheckStatus.GOOD -> ReportTier.FINE
        else -> ReportTier.FIX
    }

/**
 * One relay in the report: its [tier] (the most urgent across its lists) and [issues], the lists
 * where it is at that tier, the worst first.
 */
@Immutable
data class ReportEntry(
    val result: RelayResult,
    val tier: ReportTier,
    val issues: List<RelayRoleResult>,
) {
    val relay: NormalizedRelayUrl get() = result.relay
}

/**
 * True when [this] role's only problem is the user's lists (profile, relay list, …) missing or old
 * on a relay the "Your profile and lists" row already covers: one "Send latest lists" fixes it.
 */
fun RelayRoleResult.onlyListsOutdated(): Boolean =
    role in RoleExpectations.FINDABILITY_ROLES &&
        (verdict == RelayVerdict.STALE || (verdict == RelayVerdict.MISSING_DATA && holds == null && checks.none { it is RelayCheck.Sample || it is RelayCheck.Search })) &&
        checks.any { check -> check is RelayCheck.Replaceables && check.kinds.values.any { it != ReplaceableState.CURRENT } }

/** True when the "Your profile and lists" row has something to send. */
val RelayCheckupState.listsOutdated: Boolean get() = findability.any { it.status == CheckStatus.WARN || it.status == CheckStatus.BAD }

/** The relays holding an old copy of the user's lists, or none: what "Send latest lists" reaches. */
val RelayCheckupState.listsOutdatedOn: Set<NormalizedRelayUrl>
    get() = findability.flatMapTo(LinkedHashSet()) { it.stale + it.missing }

/**
 * Where [role] of [relay] lands in the report. A problem the user kept, or one the lists row
 * already covers, is FINE here: it is said once, not on every list.
 */
fun RelayCheckupState.tierOf(
    relay: NormalizedRelayUrl,
    roleResult: RelayRoleResult,
): ReportTier {
    val tier = roleResult.verdict.tier()
    if (tier == ReportTier.FIX || tier == ReportTier.NO_ANSWER) {
        if (isSnoozed(relay, roleResult.role)) return ReportTier.FINE
        if (tier == ReportTier.FIX && listsOutdated && roleResult.onlyListsOutdated()) return ReportTier.FINE
    }
    return tier
}

/** Every relay of the report once, with its tier, in the Checkup's list order. */
fun RelayCheckupState.entries(): List<ReportEntry> {
    val order = RelayRole.CHECKUP_ORDER
    return relays.values
        .filter { it.perRole.isNotEmpty() }
        .map { result ->
            val tiers = result.perRole.values.map { it to tierOf(result.relay, it) }
            val tier = tiers.minOfOrNull { it.second } ?: ReportTier.NOT_TESTED
            val issues =
                tiers
                    .filter { it.second == tier }
                    .map { it.first }
                    .sortedWith(compareByDescending<RelayRoleResult> { it.verdict.status.severity }.thenBy { order.indexOf(it.role) })
            ReportEntry(result, tier, issues)
        }.sortedWith(compareBy<ReportEntry> { it.tier }.thenBy { e -> e.issues.minOfOrNull { order.indexOf(it.role) } ?: Int.MAX_VALUE })
}

/** The report's entries in [tier]. */
fun RelayCheckupState.entries(tier: ReportTier): List<ReportEntry> = entries().filter { it.tier == tier }

/** Lists the user has no relays in although the app needs some. */
fun RelayCheckupState.emptyRoles(): List<RoleSummary> = roles.filter { it.advice == RoleCountAdvice.EMPTY && !it.role.optional }

/** Empty lists the app works without, worth suggesting: what the user would gain by adding a relay. */
fun RelayCheckupState.optionalEmptyRoles(): List<RoleSummary> = roles.filter { it.advice == RoleCountAdvice.EMPTY && it.role.optional }

/** How many things the report asks the user to fix: relays to fix, empty lists, and the lists row. */
fun RelayCheckupState.fixCount(): Int = entries(ReportTier.FIX).size + emptyRoles().size + (if (listsOutdated) 1 else 0)

/**
 * What removing the relays that never answered would do: per list, the relays it drops. A list
 * those relays would leave empty keeps them ([keptLast]); removing them there would leave the
 * user with nothing, so they need a replacement first.
 */
@Immutable
data class RemovalPlan(
    val removals: Map<RelayRole, Set<NormalizedRelayUrl>>,
    val keptLast: Map<RelayRole, Set<NormalizedRelayUrl>>,
) {
    val relays: Set<NormalizedRelayUrl> get() = removals.values.flatMapTo(LinkedHashSet()) { it }
    val isEmpty: Boolean get() = removals.isEmpty()
}

/** What a removal did: the lists saved, and those the app could not save (signer refused, offline). */
@Immutable
data class RemovalResult(
    val plan: RemovalPlan,
    val failed: Set<RelayRole>,
) {
    val removed: Set<NormalizedRelayUrl>
        get() =
            plan.removals
                .filterKeys { it !in failed }
                .values
                .flatMapTo(LinkedHashSet()) { it }
}

/**
 * The plan to drop [relays] from every list of the user's they are in ([listsOf] reads a list),
 * never emptying a list that has relays now.
 */
fun removalPlan(
    relays: Set<NormalizedRelayUrl>,
    listsOf: (RelayRole) -> List<NormalizedRelayUrl>,
): RemovalPlan {
    val removals = LinkedHashMap<RelayRole, Set<NormalizedRelayUrl>>()
    val kept = LinkedHashMap<RelayRole, Set<NormalizedRelayUrl>>()
    RelayRole.CHECKUP_ORDER.forEach { role ->
        val current = listsOf(role)
        val drop = current.filterTo(LinkedHashSet()) { it in relays }
        if (drop.isEmpty()) return@forEach
        if (drop.size == current.distinct().size) kept[role] = drop else removals[role] = drop
    }
    return RemovalPlan(removals, kept)
}
