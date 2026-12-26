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

import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Tests one relay for the jobs in [roles]. The Finder and Move's preflight use it on relays not in any list yet. */
interface RelayChecker {
    /**
     * Streams [RelayResult]s as the checks progress; the last one has phase [RelayCheckPhase.DONE].
     * Cancelling the collection stops the checks and closes their connections.
     *
     * [compareEvents] false skips the last and slowest step, comparing what the relay holds with
     * the user's other relays (up to 45 s per list), so the
     * results carry no holds check.
     */
    fun check(
        relay: NormalizedRelayUrl,
        roles: Set<RelayRole>,
        compareEvents: Boolean = true,
    ): Flow<RelayResult>

    /**
     * Checks each relay [relays] names, [RelayCheckupEngine.PARALLEL_RELAYS] at a time, in order,
     * without comparing events, and emits each finished result. All share one run, so the user's
     * signer is asked for its probes once, not once per relay. Ends when [relays] does; cancelling
     * the collection stops every check.
     */
    fun checkEach(
        relays: Flow<NormalizedRelayUrl>,
        roles: Set<RelayRole>,
    ): Flow<RelayResult>
}

/**
 * The Relay Checkup (plan §4): every relay in every list, tested for the job the list asks of it.
 * Account-scoped (one per `BaseAccountViewModel`, like [com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync])
 * so a run survives leaving the screen and the last report is there when the screen opens again.
 * The report lives in memory only.
 *
 * The checks themselves are [RelayCheckupEngine]'s; this holder runs them over the account's
 * relays (at most [RelayCheckupEngine.PARALLEL_RELAYS] at once, [RelayCheckupEngine.MAX_RELAYS] in
 * all), streams each relay's result into [state], and derives the role summaries and the
 * "Can others find you?" rows from them.
 */
@Stable
class RelayCheckup(
    private val subject: RelayCheckupSubject,
    private val scope: CoroutineScope,
    timeouts: RelayCheckupTimeouts = RelayCheckupTimeouts.DEFAULT,
) : RelayChecker {
    constructor(deps: RelayToolsDeps) : this(AccountCheckupSubject(deps), deps.scope)

    private val engine = RelayCheckupEngine(subject, timeouts)
    private val lock = KmpLock()
    private var job: Job? = null
    private val rechecks = HashMap<NormalizedRelayUrl, Job>()

    // The lists the report covers: every list a run checked since the last full one.
    private var roles: Set<RelayRole> = RelayRole.CHECKUP_ORDER.toSet()

    // What the running check carries over from the report for lists it does not check, per relay.
    private var carried: Map<NormalizedRelayUrl, RelayResult> = emptyMap()

    private val _state = MutableStateFlow(RelayCheckupState())
    val state: StateFlow<RelayCheckupState> = _state.asStateFlow()

    /**
     * Runs the checks on every relay of [roles]. Ignored while a run is going. A run of some lists
     * only replaces those lists' results: the report keeps every other list as the last run left
     * it, so checking the DM relays alone does not wipe the outbox's verdicts.
     */
    fun start(roles: Set<RelayRole> = RelayRole.CHECKUP_ORDER.toSet()) {
        lock.withLock {
            val previous = _state.value
            // Saying DONE is the last thing a run does, a moment before its job ends: a start in
            // between is a new run, not one to drop.
            if (job?.isActive == true && previous.phase != CheckupPhase.DONE) return
            val hasReport = previous.phase == CheckupPhase.DONE && previous.relays.isNotEmpty()
            this.roles = if (hasReport) this.roles + roles else roles
            carried = if (hasReport) carryOver(previous.relays, roles) else emptyMap()
            val checkedAt = if (hasReport) previous.roleCheckedAt.filterKeys { it !in roles } else emptyMap()
            val targets = targetsOf(roles)
            val now = TimeUtils.now()
            val snoozed = previous.snoozed
            if (targets.isEmpty()) {
                val kept = carried
                carried = emptyMap()
                _state.value =
                    RelayCheckupState(
                        CheckupPhase.DONE,
                        now,
                        now,
                        relays = kept.toImmutableMap(),
                        failure = if (kept.isEmpty()) CheckupFailure.NO_RELAYS else null,
                        snoozed = snoozed,
                        scope = roles.toImmutableSet(),
                        roleCheckedAt = (checkedAt + roles.associateWith { now }).toImmutableMap(),
                    ).let { it.copy(roles = summaries(it.relays), findability = findability(it.relays)) }
                return
            }
            val tested = targets.entries.take(RelayCheckupEngine.MAX_RELAYS)
            val fresh =
                targets.entries.associate { (relay, rs) ->
                    relay to merged(relay, if (tested.any { it.key == relay }) RelayResult(relay, rs.toImmutableSet()) else RelayCheckupEngine.notTested(relay, rs))
                }
            val relays = carried + fresh
            _state.value =
                RelayCheckupState(
                    CheckupPhase.RUNNING,
                    startedAt = now,
                    relays = relays.toImmutableMap(),
                    roles = summaries(relays),
                    findability = findability(relays),
                    snoozed = snoozed,
                    scope = roles.toImmutableSet(),
                    roleCheckedAt = checkedAt.toImmutableMap(),
                )
            // Off the main thread: the checks scan LocalCache and rebuild the report on every update.
            job =
                scope.launch(Dispatchers.IO) {
                    var signFailed = false
                    try {
                        engine.newRun().use { run ->
                            val permits = Semaphore(RelayCheckupEngine.PARALLEL_RELAYS)
                            coroutineScope {
                                tested.forEach { (relay, rs) ->
                                    launch { permits.withPermit { engine.checkRelay(run, relay, rs) { publish(merged(relay, it)) } } }
                                }
                            }
                            signFailed = run.signFailed
                        }
                    } finally {
                        withContext(NonCancellable) { finish(if (signFailed) CheckupFailure.SIGNER_CANNOT_SIGN else null) }
                    }
                }
        }
    }

    /** Stops the run; what finished stays in the report. */
    fun stop() {
        lock.withLock { job }?.cancel()
    }

    /** Re-runs the checks on one relay only, in every role it holds. */
    fun recheck(relay: NormalizedRelayUrl) {
        lock.withLock {
            // A recheck is busy until its result shows; after that its job only closes its clients,
            // so a new tap replaces it instead of being dropped.
            val previous = rechecks[relay]
            if (previous?.isActive == true && _state.value.relays[relay]?.phase != RelayCheckPhase.DONE) return
            previous?.cancel()
            val rs = subject.rolesOf(relay, roles).ifEmpty { _state.value.relays[relay]?.roles ?: return }
            // The last verdicts stay while the relay is checked again, so the report does not flip to
            // healthy (and back) mid-recheck; the dot shows it running.
            val before =
                _state.value.relays[relay]
                    ?.takeIf { it.phase == RelayCheckPhase.DONE }
                    ?.perRole ?: persistentMapOf()
            publish(RelayResult(relay, rs.toImmutableSet(), perRole = before))
            rechecks[relay] =
                scope.launch(Dispatchers.IO) {
                    engine.newRun(reuseRecent = true).use { run ->
                        engine.checkRelay(run, relay, rs) { publish(if (it.phase == RelayCheckPhase.DONE) it else it.copy(perRole = before)) }
                    }
                }
        }
    }

    /**
     * Sends the user's latest lists to every relay the findability check found stale or missing,
     * then reads those relays again: how many it sent to, how many took them, and how many took
     * them yet still serve an old copy or none.
     */
    suspend fun republishLatestLists(): SendListsResult = withContext(Dispatchers.IO) { republishLatestListsNow() }

    private suspend fun republishLatestListsNow(): SendListsResult {
        val kindsPerRelay = LinkedHashMap<NormalizedRelayUrl, MutableSet<Int>>()
        _state.value.findability.forEach { row ->
            (row.stale + row.missing).forEach { kindsPerRelay.getOrPut(it) { mutableSetOf() }.add(row.kind) }
        }
        val outcomes = coroutineScope { kindsPerRelay.map { (relay, kinds) -> async { sendAndReread(relay, kinds) } }.awaitAll() }
        return SendListsResult(
            tried = outcomes.count { it != SendOutcome.NOTHING },
            took = outcomes.count { it == SendOutcome.TOOK },
            notKept = outcomes.count { it == SendOutcome.NOT_KEPT },
        )
    }

    /**
     * The fix of one relay missing the user's lists in [role] (an indexer without the profile, a
     * search relay that cannot find the user): sends it the latest of the kinds it lacks, then
     * reads it again, so the report shows whether the fix worked.
     */
    suspend fun sendLatestLists(
        relay: NormalizedRelayUrl,
        role: RelayRole,
    ): SendListsResult =
        withContext(Dispatchers.IO) {
            val kinds =
                _state.value.relays[relay]
                    ?.perRole
                    ?.get(role)
                    ?.checks
                    ?.firstNotNullOfOrNull { it as? RelayCheck.Replaceables }
                    ?.kinds
                    ?.filterValues { it != ReplaceableState.CURRENT }
                    ?.keys
                    .orEmpty()
            var refusal: String? = null
            val outcome = sendAndReread(relay, kinds) { refusal = it }
            val result =
                SendListsResult(
                    tried = if (outcome == SendOutcome.NOTHING) 0 else 1,
                    took = if (outcome == SendOutcome.TOOK) 1 else 0,
                    notKept = if (outcome == SendOutcome.NOT_KEPT) 1 else 0,
                    refusal = refusal,
                )
            // Kept in the report, so the relay's row says how the fix went even once it is good.
            _state.update { it.copy(sent = (it.sent + (relay to result)).toImmutableMap()) }
            result
        }

    private enum class SendOutcome { NOTHING, TOOK, NOT_KEPT, REFUSED }

    private suspend fun sendAndReread(
        relay: NormalizedRelayUrl,
        kinds: Collection<Int>,
        onRefused: (String) -> Unit = {},
    ): SendOutcome {
        val events = kinds.mapNotNull { subject.latestOwn(it) }
        if (events.isEmpty()) return SendOutcome.NOTHING
        val refused = subject.republishTo(events, relay)
        if (refused != null) {
            onRefused(refused)
            return SendOutcome.REFUSED
        }
        val previous = _state.value.relays[relay] ?: return SendOutcome.TOOK
        val fresh = engine.newRun().use { run -> engine.refreshReplaceables(run, previous) }
        publish(fresh)
        val stillOld =
            fresh.perRole.values.any { roleResult ->
                roleResult.checks.any { check -> check is RelayCheck.Replaceables && events.any { check.kinds[it.kind]?.let { s -> s != ReplaceableState.CURRENT } == true } }
            }
        return if (stillOld) SendOutcome.NOT_KEPT else SendOutcome.TOOK
    }

    /** What [removeNotAnswering] would remove: every relay that never answered, unless the user kept it. */
    fun notAnsweringPlan(): RemovalPlan = removalPlanFor(_state.value.entries(ReportTier.NO_ANSWER).mapTo(LinkedHashSet()) { it.relay })

    /** What removing [relays] from every list of the user's would do, never emptying a list. */
    fun removalPlanFor(relays: Set<NormalizedRelayUrl>): RemovalPlan = removalPlan(relays) { subject.relaysIn(it) }

    /**
     * Removes the relays that never answered from every list of the user's they are in (one
     * publish per list), except where they are all the list has, then takes them out of the report.
     */
    suspend fun removeNotAnswering(): RemovalResult = removeRelays(notAnsweringPlan())

    /** Saves the lists without [plan]'s relays, then drops them from the report's lists that saved. */
    suspend fun removeRelays(plan: RemovalPlan): RemovalResult =
        withContext(Dispatchers.IO) {
            if (plan.isEmpty) return@withContext RemovalResult(plan, emptySet())
            val lists = plan.removals.mapValues { (role, drop) -> subject.relaysIn(role).filter { it !in drop } }
            val saved = subject.saveLists(lists)
            val failed = plan.removals.keys - saved
            lock.withLock {
                _state.update { s ->
                    val relays =
                        s.relays
                            .mapNotNull { (relay, result) ->
                                val gone =
                                    plan.removals
                                        .filterKeys { it in saved }
                                        .filterValues { relay in it }
                                        .keys
                                if (gone.isEmpty()) {
                                    relay to result
                                } else {
                                    val left = result.roles.filterTo(LinkedHashSet()) { it !in gone }
                                    if (left.isEmpty()) null else relay to result.copy(roles = left.toImmutableSet(), perRole = result.perRole.filterKeys { it in left }.toImmutableMap())
                                }
                            }.toMap()
                    s.copy(
                        relays = relays.toImmutableMap(),
                        roles = summaries(relays),
                        findability = findability(relays),
                        snoozed = s.snoozed.filter { it.relay in relays }.toImmutableSet(),
                    )
                }
            }
            RemovalResult(plan, failed)
        }

    /** Hides [relay]'s problem in [role] until its verdict changes. In memory, per account. */
    fun snooze(
        relay: NormalizedRelayUrl,
        role: RelayRole,
    ) {
        _state.update { s ->
            val verdict =
                s.relays[relay]
                    ?.perRole
                    ?.get(role)
                    ?.verdict ?: return@update s
            s.copy(snoozed = (s.snoozed.filterNot { it.relay == relay && it.role == role } + SnoozedProblem(relay, role, verdict)).toImmutableSet())
        }
    }

    override fun check(
        relay: NormalizedRelayUrl,
        roles: Set<RelayRole>,
        compareEvents: Boolean,
    ): Flow<RelayResult> =
        channelFlow {
            engine.newRun(reuseRecent = true).use { run ->
                engine.checkRelay(run, relay, roles, compareEvents) {
                    send(it)
                    if (compareEvents && it.phase == RelayCheckPhase.DONE) adopt(it)
                }
            }
        }

    override fun checkEach(
        relays: Flow<NormalizedRelayUrl>,
        roles: Set<RelayRole>,
    ): Flow<RelayResult> =
        channelFlow {
            engine.newRun(reuseRecent = true).use { run ->
                val permits = Semaphore(RelayCheckupEngine.PARALLEL_RELAYS)
                coroutineScope {
                    relays.collect { relay ->
                        permits.acquire()
                        launch {
                            try {
                                send(engine.checkRelay(run, relay, roles, compareEvents = false))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                // One relay's failure must not stop the others.
                                Log.w(TAG, "Check of ${relay.url} failed", e)
                                send(RelayCheckupEngine.notTested(relay, roles))
                            } finally {
                                permits.release()
                            }
                        }
                    }
                }
            }
        }

    /**
     * Puts a full check another tool ran ([check]: the Move's verify, a Finder test) into the
     * report, for the lists the report already covers that relay in, so the report does not keep
     * showing what the Move just copied as missing. Ignored for a relay the report does not cover
     * or while a run or a recheck is checking it.
     */
    private fun adopt(fresh: RelayResult) {
        lock.withLock {
            val current = _state.value
            if (current.phase != CheckupPhase.DONE) return
            val existing = current.relays[fresh.relay]?.takeIf { it.phase == RelayCheckPhase.DONE } ?: return
            val shared = fresh.perRole.filterKeys { it in existing.roles }
            if (shared.isEmpty()) return
            publish(
                existing.copy(
                    common = fresh.common,
                    perRole = (existing.perRole + shared).toImmutableMap(),
                    evidence = if (shared.keys.containsAll(existing.roles)) fresh.evidence else existing.evidence,
                    checkedAt = fresh.checkedAt,
                ),
            )
        }
    }

    /**
     * What the report keeps of [relays] when a run checks [checking] again: each relay's verdicts in
     * the other lists. A relay that is only in the checked lists is left out; the run brings it back.
     */
    private fun carryOver(
        relays: Map<NormalizedRelayUrl, RelayResult>,
        checking: Set<RelayRole>,
    ): Map<NormalizedRelayUrl, RelayResult> =
        relays
            .mapNotNull { (relay, result) ->
                val others = result.roles.filterTo(LinkedHashSet()) { it !in checking }
                if (others.isEmpty()) {
                    null
                } else {
                    relay to
                        result.copy(
                            roles = others.toImmutableSet(),
                            phase = RelayCheckPhase.DONE,
                            progress = null,
                            perRole = result.perRole.filterKeys { it in others }.toImmutableMap(),
                        )
                }
            }.toMap()

    /** [fresh], what the run found so far, over what the report carries for [relay]'s other lists. */
    private fun merged(
        relay: NormalizedRelayUrl,
        fresh: RelayResult,
    ): RelayResult {
        val base = carried[relay] ?: return fresh
        return fresh.copy(
            roles = (base.roles + fresh.roles).toImmutableSet(),
            perRole = (base.perRole.filterKeys { it !in fresh.roles } + fresh.perRole).toImmutableMap(),
            evidence = if (fresh.phase == RelayCheckPhase.DONE) fresh.evidence else base.evidence,
        )
    }

    private fun targetsOf(roles: Set<RelayRole>): Map<NormalizedRelayUrl, Set<RelayRole>> {
        val map = LinkedHashMap<NormalizedRelayUrl, MutableSet<RelayRole>>()
        RelayRole.CHECKUP_ORDER.filter { it in roles }.forEach { role ->
            subject.relaysIn(role).forEach { map.getOrPut(it) { mutableSetOf() }.add(role) }
        }
        return map
    }

    private fun RelayCheckupSubject.rolesOf(
        relay: NormalizedRelayUrl,
        roles: Set<RelayRole>,
    ): Set<RelayRole> = roles.filterTo(LinkedHashSet()) { relay in relaysIn(it) }

    private fun publish(result: RelayResult) {
        _state.update { s ->
            val relays = s.relays + (result.relay to result)
            s.copy(
                relays = relays.toImmutableMap(),
                roles = summaries(relays),
                findability = findability(relays),
                snoozed = s.snoozed.filterNot { stillSnoozed(it, result) == false }.toImmutableSet(),
            )
        }
    }

    /** Null when [result] says nothing about [snooze]; false when its verdict changed. */
    private fun stillSnoozed(
        snooze: SnoozedProblem,
        result: RelayResult,
    ): Boolean? {
        if (snooze.relay != result.relay || result.phase != RelayCheckPhase.DONE) return null
        val verdict = result.perRole[snooze.role]?.verdict ?: return null
        return verdict == snooze.verdict
    }

    private fun finish(failure: CheckupFailure?) {
        _state.update { s ->
            // Every relay the run reached answered nothing: the device is offline, not the relays.
            // A stopped run (some relays unfinished) never claims that.
            // Only a socket that never answered counts: a relay refusing the read is alive. One or two
            // dead relays can be just those relays, so it takes a few.
            val unfinished = s.relays.values.any { it.phase != RelayCheckPhase.DONE }
            val checked = targetsOf(s.scope).keys
            val reaches =
                s.relays.values
                    .filter { it.relay in checked }
                    .mapNotNull { result -> result.common.firstNotNullOfOrNull { (it as? RelayCheck.Connects)?.reach } }
                    .filter { it != RelayReach.BLOCKED && it != RelayReach.WAITING_FOR_TOR }
            val offline = !unfinished && reaches.size >= OFFLINE_MIN_RELAYS && reaches.all { it == RelayReach.OFFLINE || it == RelayReach.TIMEOUT }
            // Relays the run did not get to keep their roles, with no verdict in the lists it was
            // checking, and what the report already had for the others.
            val relays =
                s.relays.mapValues { (relay, result) ->
                    if (result.phase == RelayCheckPhase.DONE) {
                        result
                    } else {
                        val untested = RelayCheckupEngine.notTested(relay, result.roles)
                        untested.copy(perRole = (untested.perRole + result.perRole).toImmutableMap(), common = result.common)
                    }
                }
            val now = TimeUtils.now()
            s.copy(
                phase = CheckupPhase.DONE,
                finishedAt = now,
                roleCheckedAt = (s.roleCheckedAt + s.scope.associateWith { now }).toImmutableMap(),
                relays = relays.toImmutableMap(),
                roles = summaries(relays),
                findability = findability(relays),
                failure = failure ?: if (offline) CheckupFailure.OFFLINE else null,
            )
        }
    }

    private fun summaries(relays: Map<NormalizedRelayUrl, RelayResult>): ImmutableList<RoleSummary> =
        RelayRole.CHECKUP_ORDER
            .filter { it in roles }
            .map { role ->
                RelayCheckClassifier.roleSummaryOf(role, subject.relaysIn(role)) { relay ->
                    val result = relays[relay] ?: return@roleSummaryOf RelayVerdict.NOT_TESTED
                    // A relay checked again keeps its last verdict until the new one is in.
                    result.perRole[role]?.verdict ?: if (result.phase == RelayCheckPhase.DONE) RelayVerdict.NOT_TESTED else null
                }
            }.toImmutableList()

    private fun findability(relays: Map<NormalizedRelayUrl, RelayResult>): ImmutableList<FindabilityRow> {
        val lookedAt = RoleExpectations.FINDABILITY_ROLES.filter { it in roles }
        if (lookedAt.isEmpty()) return persistentListOf()
        val readable =
            lookedAt
                .flatMap { subject.relaysIn(it) }
                .distinct()
                .mapNotNull { relays[it] }
                .filter { r -> r.phase == RelayCheckPhase.DONE && r.common.any { it is RelayCheck.Connects && it.reach == RelayReach.CONNECTED } }
        return RoleExpectations.FINDABILITY_KINDS
            .filter { subject.latestOwn(it) != null }
            .map { kind ->
                val states =
                    readable
                        .mapNotNull { r ->
                            lookedAt
                                .firstNotNullOfOrNull { role ->
                                    r.perRole[role]?.checks?.firstNotNullOfOrNull { (it as? RelayCheck.Replaceables)?.kinds?.get(kind) }
                                }?.let { r.relay to it }
                        }.toMap()
                RelayCheckClassifier.findabilityRowOf(kind, states)
            }.toImmutableList()
    }

    companion object {
        private const val TAG = "RelayCheckup"

        /** A run claims the device is offline only when at least this many relays never answered. */
        const val OFFLINE_MIN_RELAYS = 2
    }
}
