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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/** A relay that fails the [job] the user gave it, as the last Relay Checkup found it. */
@Immutable
data class RelayIssue(
    val relay: NormalizedRelayUrl,
    val job: RelayJob,
    val verdict: RelayVerdict,
)

/** The one line the relay settings show under a job. */
@Immutable
sealed interface RelayJobStatus {
    /** [count] relays have a problem; [verdict] when it is the same one for all. */
    data class Problems(
        val count: Int,
        val verdict: RelayVerdict?,
    ) : RelayJobStatus

    /** Nobody does this job, and it needs someone. */
    data object Missing : RelayJobStatus

    /** The user has no list, so the app uses its own. */
    data object Defaults : RelayJobStatus

    /** Fewer relays than recommended. */
    data class RoomFor(
        val more: Int,
    ) : RelayJobStatus

    /** More relays than the job needs. */
    data class MoreThanNeeded(
        val count: Int,
        val enough: Int,
    ) : RelayJobStatus

    /** Every relay passed the last Checkup. */
    data object Working : RelayJobStatus

    /** Relays with nothing to say about them: not checked yet, or a job with no check. */
    data class Count(
        val count: Int,
    ) : RelayJobStatus

    /** Empty, and fine that way. */
    data object Optional : RelayJobStatus

    /** An empty special rule. */
    data object Off : RelayJobStatus
}

private fun RelayVerdict.isProblem() = status == CheckStatus.WARN || status == CheckStatus.BAD

/** The Checkup's verdict for [relay] in [job], or null when it has none. */
fun RelayCheckupState.verdictOf(
    relay: NormalizedRelayUrl,
    job: RelayJob,
): RelayVerdict? = job.role?.let { relays[relay]?.perRole?.get(it)?.verdict }?.takeIf { it != RelayVerdict.NOT_TESTED }

/** [relay]'s problem in [job], unless there is none or the user chose to keep it. */
fun RelayCheckupState.issueOf(
    relay: NormalizedRelayUrl,
    job: RelayJob,
): RelayIssue? {
    val role = job.role ?: return null
    val verdict = verdictOf(relay, job) ?: return null
    return if (verdict.isProblem() && !isSnoozed(relay, role)) RelayIssue(relay, job, verdict) else null
}

/** The user chose to keep [relay] in [job] despite its problem there. */
fun RelayCheckupState.isKept(
    relay: NormalizedRelayUrl,
    job: RelayJob,
): Boolean {
    val role = job.role ?: return false
    return verdictOf(relay, job)?.isProblem() == true && isSnoozed(relay, role)
}

private fun RelayCheckupState.passed(
    relay: NormalizedRelayUrl,
    job: RelayJob,
): Boolean = verdictOf(relay, job)?.status == CheckStatus.GOOD

/** Every relay still in [lists] that fails its job there, worst first. */
fun relayIssues(
    lists: RelaysByJob,
    checkup: RelayCheckupState,
): List<RelayIssue> =
    RelayJob.entries
        .flatMap { job -> lists[job].orEmpty().mapNotNull { checkup.issueOf(it, job) } }
        .sortedByDescending { it.verdict.status.severity }

/** The jobs that need a relay and have none, not even the app's defaults. */
fun missingJobs(
    lists: RelaysByJob,
    assumedDefaults: Map<RelayJob, Set<NormalizedRelayUrl>>,
): List<RelayJob> = RelayJob.entries.filter { it.required && lists[it].isNullOrEmpty() && assumedDefaults[it].isNullOrEmpty() }

fun relayJobStatus(
    job: RelayJob,
    relays: List<NormalizedRelayUrl>,
    assumedDefaults: Set<NormalizedRelayUrl>,
    checkup: RelayCheckupState,
): RelayJobStatus {
    if (relays.isEmpty()) {
        return when {
            assumedDefaults.isNotEmpty() -> RelayJobStatus.Defaults
            job.required -> RelayJobStatus.Missing
            job.group == RelayJobGroup.SPECIAL -> RelayJobStatus.Off
            else -> RelayJobStatus.Optional
        }
    }

    val issues = relays.mapNotNull { checkup.issueOf(it, job) }
    if (issues.isNotEmpty()) {
        return RelayJobStatus.Problems(issues.size, issues.map { it.verdict }.distinct().singleOrNull())
    }

    val ideal = job.idealCount
    return when {
        ideal != null && relays.size < ideal -> RelayJobStatus.RoomFor(ideal - relays.size)
        ideal != null && relays.size > ideal && job.role?.warnAboveIdeal == true -> RelayJobStatus.MoreThanNeeded(relays.size, ideal)
        relays.all { checkup.passed(it, job) } -> RelayJobStatus.Working
        else -> RelayJobStatus.Count(relays.size)
    }
}

/** A relay to offer for a job. */
@Immutable
data class RelaySuggestion(
    val relay: NormalizedRelayUrl,
    /** It already does another job for the user. */
    val alreadyYours: Boolean,
)

/** Jobs that ask the same of a relay: public, and open to everyone. One of these relays can do the others. */
private val PUBLIC_JOBS = listOf(RelayJob.OUTBOX, RelayJob.INBOX, RelayJob.KEY_PACKAGE)

private const val MAX_SUGGESTIONS = 4

/**
 * Relays to offer for [job]: the app's defaults and, for the public jobs, relays the user already
 * has in another of them. Never one that is in the list, is blocked, or has a problem in any job.
 */
fun relaySuggestions(
    job: RelayJob,
    lists: RelaysByJob,
    checkup: RelayCheckupState,
): List<RelaySuggestion> {
    val taken = lists[job].orEmpty().toSet() + lists[RelayJob.BLOCKED].orEmpty()
    val broken = relayIssues(lists, checkup).mapTo(mutableSetOf()) { it.relay }
    val yours = lists.filterKeys { it != RelayJob.BLOCKED }.values.flatMapTo(mutableSetOf()) { it }
    val shared = if (job in PUBLIC_JOBS) PUBLIC_JOBS.flatMap { lists[it].orEmpty() } else emptyList()

    return (job.defaults + shared)
        .filter { it !in taken && it !in broken && job.offers(it) && checkup.issueOf(it, job) == null }
        .map { RelaySuggestion(it, it in yours) }
        .sortedByDescending { it.alreadyYours }
        .take(MAX_SUGGESTIONS)
}

/** A relay the user has, with the jobs it does and its problems. */
@Immutable
data class RelayInUse(
    val relay: NormalizedRelayUrl,
    val jobs: List<RelayJob>,
    val issues: List<RelayIssue>,
    /** At least one of its jobs was checked. */
    val checked: Boolean,
    /** Every job of it that was checked is fine. */
    val working: Boolean,
    /** In the blocked list too: the app never connects to it, whatever its jobs. */
    val blocked: Boolean,
)

/** Every relay that has a job, the ones with problems first, then the ones with most jobs. */
fun relaysInUse(
    lists: RelaysByJob,
    checkup: RelayCheckupState,
): List<RelayInUse> {
    val jobs = LinkedHashMap<NormalizedRelayUrl, MutableList<RelayJob>>()
    RelayJob.entries.filter { it != RelayJob.BLOCKED }.forEach { job ->
        lists[job].orEmpty().forEach { jobs.getOrPut(it) { mutableListOf() }.add(job) }
    }
    val blocked = lists[RelayJob.BLOCKED].orEmpty().toSet()
    return jobs
        .map { (relay, does) ->
            val checked = does.filter { checkup.verdictOf(relay, it) != null }
            RelayInUse(
                relay = relay,
                jobs = does,
                issues = does.mapNotNull { checkup.issueOf(relay, it) },
                checked = checked.isNotEmpty(),
                working = checked.isNotEmpty() && checked.all { checkup.passed(relay, it) },
                blocked = relay in blocked,
            )
        }.sortedWith(compareByDescending<RelayInUse> { it.issues.isNotEmpty() }.thenByDescending { it.jobs.size })
}
