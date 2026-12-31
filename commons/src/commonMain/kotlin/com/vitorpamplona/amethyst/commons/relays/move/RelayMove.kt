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
package com.vitorpamplona.amethyst.commons.relays.move

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayChecker
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayReach
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayToolsDeps
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.WriteOutcome
import com.vitorpamplona.amethyst.commons.relays.checkup.relaysIn
import com.vitorpamplona.amethyst.commons.relays.checkup.replaceRelay
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyObserver
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyResult
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopySpec
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyTargets
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventCopier
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageRelayListEvent
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The Move wizard's steps (plan §6). FILL_ONLY moves skip SWITCH ("Copy missing" from the Checkup). */
enum class MoveStep { PLAN, PREFLIGHT, COPYING, VERIFYING, SWITCH, DONE }

@Immutable
data class MovePlan(
    /** The relay being left, or null when only filling [to] ("Copy missing"). */
    val from: NormalizedRelayUrl?,
    val to: NormalizedRelayUrl,
    val roles: ImmutableSet<RelayRole>,
)

@Immutable
data class MoveSourceProgress(
    val relay: NormalizedRelayUrl,
    val status: CheckStatus,
    /** Events this source had that [MovePlan.to] accepted as new. */
    val newEvents: Int,
    /** The `until` of the page being read, for "page 6 · 2025-03". */
    val pageUntil: Long?,
    /** Pages read so far. */
    val pages: Int = 0,
    /** Events of the plan's roles this source served. */
    val found: Int = 0,
    /** True while this source is read over NIP-77. */
    val negentropy: Boolean = false,
)

enum class MoveFailure { DESTINATION_REFUSES_WRITES, DESTINATION_OFFLINE, NO_SOURCES, LIST_NOT_SAVED }

@Immutable
data class RelayMoveState(
    val step: MoveStep = MoveStep.PLAN,
    val plan: MovePlan? = null,
    val preflight: RelayResult? = null,
    /** Events the destination accepted as new. */
    val copied: Int = 0,
    /** Events found across the sources for the plan's roles. */
    val total: Int = 0,
    /** Events the destination already had (`duplicate:`). */
    val alreadyThere: Int = 0,
    val refused: Int = 0,
    /** True while the copy uses NIP-77 negentropy with at least one source. */
    val negentropy: Boolean = false,
    /** A source the copy is reconciling over NIP-77 right now, for "Using fast sync (NIP-77) with …". */
    val negentropyWith: NormalizedRelayUrl? = null,
    val sources: ImmutableList<MoveSourceProgress> = persistentListOf(),
    /** The Checkup's checks re-run on the destination after the copy. */
    val verify: RelayResult? = null,
    val failure: MoveFailure? = null,
    /** True while the preflight or the verify checks run. */
    val checking: Boolean = false,
    /** True when [stop] paused a copy; [RelayMove.startCopy] resumes it. */
    val paused: Boolean = false,
    /** The destination stopped answering during the copy, and lacks events. */
    val isDestinationBehind: Boolean = false,
    /** Sources that stopped before they had sent everything. */
    val unfinishedSources: Int = 0,
    /** No source could be reached. */
    val isOffline: Boolean = false,
) {
    /** The last copy got to the end of everything it was to copy. */
    val isCopyComplete: Boolean get() = !isDestinationBehind && unfinishedSources == 0 && !isOffline

    /** Answered events: what the progress bar shows against [total]. */
    val processed: Int get() = copied + alreadyThere + refused

    /** True when the preflight finished without a blocking problem. */
    val canStartCopy: Boolean get() = step == MoveStep.PREFLIGHT && !checking && failure == null && plan != null
}

/** What [RelayMove] needs from the account. [AccountRelayMoveHost] is the app's; tests give their own. */
interface RelayMoveHost {
    val pubKey: String

    /** Lives as long as the account: a copy keeps going when the screen closes. */
    val scope: CoroutineScope

    val copier: EventCopier

    /** Runs one copy; [copier]'s unless a test stands in for the relays. */
    suspend fun copy(
        spec: CopySpec,
        observer: CopyObserver,
    ): CopyResult = copier.copy(spec, observer)

    fun relaysIn(role: RelayRole): List<NormalizedRelayUrl>

    /** Every relay the app has seen worth reading, busiest first. */
    fun knownRelays(): List<NormalizedRelayUrl>

    /** One publish of [role]'s list with [relay] added, taking [replacing]'s place when given. */
    suspend fun replaceRelay(
        role: RelayRole,
        relay: NormalizedRelayUrl,
        replacing: NormalizedRelayUrl?,
    ): Boolean
}

/**
 * Relay Move (plan §6): copy a role's events to a new relay, verify, then switch the list.
 * Account-scoped so a copy keeps going when the user leaves the screen.
 *
 * PLAN → PREFLIGHT ([plan] runs [RelayChecker.check] on the destination, without the event comparison) → COPYING ([startCopy]:
 * [com.vitorpamplona.amethyst.commons.relays.eventsync.EventCopier] from `from` + the roles'
 * other relays + every known relay, to `to` only, over NIP-77 where both ends speak it) →
 * VERIFYING (the checks again) → SWITCH ([switch]) → DONE. A plan without `from` ("Copy missing")
 * goes from VERIFYING straight to DONE.
 */
@Stable
class RelayMove(
    private val host: RelayMoveHost,
    private val checker: RelayChecker,
    /** Where the checks and the copy run; tests pass their virtual-time dispatcher. */
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    constructor(deps: RelayToolsDeps, checker: RelayChecker) : this(AccountRelayMoveHost(deps), checker)

    companion object {
        private const val TAG = "RelayMove"

        /** How often the copy's counters reach [state]. */
        const val PROGRESS_TICK_MS = 250L

        /** Roles whose relays should hold what the user authored. */
        val AUTHORED_ROLES = setOf(RelayRole.OUTBOX, RelayRole.PRIVATE_HOME, RelayRole.KEY_PACKAGE, RelayRole.LOCAL)

        /** Roles the Move can fill: the ones whose relays hold the user's events. */
        val MOVABLE_ROLES = listOf(RelayRole.OUTBOX, RelayRole.INBOX, RelayRole.DM_INBOX, RelayRole.PRIVATE_HOME, RelayRole.KEY_PACKAGE)

        val KEY_PACKAGE_KINDS = listOf(KeyPackageEvent.KIND, KeyPackageRelayListEvent.KIND)

        private val OFFLINE_REACH = setOf(RelayReach.OFFLINE, RelayReach.TIMEOUT, RelayReach.BLOCKED)
        private val REFUSING_VERDICTS = setOf(RelayVerdict.READ_ONLY, RelayVerdict.PAID, RelayVerdict.NEEDS_LOGIN)
        private val REFUSED_WRITES = setOf(WriteOutcome.PAYMENT_REQUIRED, WriteOutcome.RESTRICTED, WriteOutcome.POW, WriteOutcome.REJECTED, WriteOutcome.AUTH_REQUIRED)

        /** Why the destination cannot take the move, from the preflight; null when it can or nothing says otherwise. */
        fun preflightFailure(result: RelayResult?): MoveFailure? {
            if (result == null) return null
            val connects = result.common.firstNotNullOfOrNull { it as? RelayCheck.Connects }
            if (connects != null && connects.reach in OFFLINE_REACH) return MoveFailure.DESTINATION_OFFLINE
            val verdicts = result.perRole.values.map { it.verdict }
            if (RelayVerdict.OFFLINE in verdicts) return MoveFailure.DESTINATION_OFFLINE
            if (verdicts.any { it in REFUSING_VERDICTS }) return MoveFailure.DESTINATION_REFUSES_WRITES
            // A missing write check (not run yet, or not run for these roles) is "unknown, allow".
            val write = result.common.firstNotNullOfOrNull { (it as? RelayCheck.Write)?.takeIf { w -> !w.asStranger } } ?: return null
            return when (write.outcome) {
                in REFUSED_WRITES -> MoveFailure.DESTINATION_REFUSES_WRITES
                WriteOutcome.UNREACHABLE -> MoveFailure.DESTINATION_OFFLINE
                else -> null
            }
        }

        /** The destination per event category: `to` for every category one of [roles] holds. */
        fun targetsFor(plan: MovePlan): CopyTargets {
            val to = setOf(plan.to)
            return CopyTargets(
                authored = if (plan.roles.any { it in AUTHORED_ROLES }) to else emptySet(),
                mentions = if (RelayRole.INBOX in plan.roles) to else emptySet(),
                dms = if (RelayRole.DM_INBOX in plan.roles) to else emptySet(),
            )
        }

        /** Narrows the copy when the only role is the key package one: only key packages and their list. */
        fun kindsFor(roles: Set<RelayRole>): List<Int>? = if (roles == setOf(RelayRole.KEY_PACKAGE)) KEY_PACKAGE_KINDS else null
    }

    private val _state = MutableStateFlow(RelayMoveState())
    val state: StateFlow<RelayMoveState> = _state.asStateFlow()

    private var job: Job? = null

    private val copyRunning: Boolean
        get() = _state.value.step == MoveStep.COPYING && !_state.value.paused && job?.isActive == true

    /** Sets the plan and runs the preflight on [to]. Replaces a finished move; ignored while one is copying. */
    fun plan(
        from: NormalizedRelayUrl?,
        to: NormalizedRelayUrl,
        roles: Set<RelayRole>,
    ) {
        if (copyRunning) return
        job?.cancel()
        val plan = MovePlan(from, to, roles.ifEmpty { defaultRoles(from) }.toImmutableSet())
        val sources = sourcesFor(plan)
        _state.value =
            RelayMoveState(
                step = MoveStep.PREFLIGHT,
                plan = plan,
                checking = true,
                sources = sources.map { MoveSourceProgress(it, CheckStatus.NOT_TESTED, 0, null) }.toImmutableList(),
            )
        job =
            host.scope.launch(dispatcher) {
                // Not the event comparison: the copy itself finds what is missing, and waiting up to
                // a minute to count it held the Start button with nothing to show for it.
                val result = runChecks(plan, compareEvents = false) { r -> _state.update { if (it.plan == plan) it.copy(preflight = r) else it } }
                val failure =
                    preflightFailure(result)
                        ?: if (sources.isEmpty() && !targetsFor(plan).isEmpty()) MoveFailure.NO_SOURCES else null
                _state.update { if (it.plan == plan) it.copy(checking = false, failure = failure) else it }
            }
    }

    /** Starts the copy after a good preflight, resumes a paused one, or copies again after the verify. */
    fun startCopy() {
        val current = _state.value
        val plan = current.plan ?: return
        if (copyRunning || current.checking) return
        if (current.step == MoveStep.PLAN || (current.step == MoveStep.PREFLIGHT && current.failure != null)) return
        job?.cancel()
        job = host.scope.launch(dispatcher) { copyThenVerify(plan) }
    }

    /** Pauses the copy ([startCopy] resumes it), or cancels a check that is running. */
    fun stop() {
        job?.cancel()
        _state.update {
            when (it.step) {
                MoveStep.COPYING -> it.copy(paused = true, negentropy = false, negentropyWith = null)
                else -> it.copy(checking = false)
            }
        }
    }

    /**
     * Adds the destination to every planned role and, when [removeOld], removes [MovePlan.from],
     * in one publish per list. Runs in the account's scope, so it finishes if the screen closes.
     */
    suspend fun switch(removeOld: Boolean): Boolean {
        val plan = _state.value.plan ?: return false
        if (_state.value.step != MoveStep.SWITCH) return false
        return host.scope
            .async(dispatcher) {
                var saved = true
                plan.roles.forEach { role ->
                    val replacing = if (removeOld) plan.from else null
                    if (!host.replaceRelay(role, plan.to, replacing)) saved = false
                }
                _state.update {
                    if (it.plan != plan) {
                        it
                    } else if (saved) {
                        it.copy(step = MoveStep.DONE, failure = null)
                    } else {
                        it.copy(failure = MoveFailure.LIST_NOT_SAVED)
                    }
                }
                saved
            }.await()
    }

    /** Back to PLAN with no plan, once DONE or after a failure. */
    fun reset() {
        job?.cancel()
        job = null
        _state.value = RelayMoveState()
    }

    private fun defaultRoles(from: NormalizedRelayUrl?): Set<RelayRole> {
        val held = from?.let { relay -> MOVABLE_ROLES.filterTo(mutableSetOf()) { relay in host.relaysIn(it) } }
        return if (held.isNullOrEmpty()) setOf(RelayRole.OUTBOX) else held
    }

    /** `from`, then the roles' other relays, then every relay the app knows; never the destination. */
    private fun sourcesFor(plan: MovePlan): List<NormalizedRelayUrl> =
        buildList {
            plan.from?.let { add(it) }
            plan.roles.forEach { addAll(host.relaysIn(it)) }
            addAll(host.knownRelays())
        }.distinct() - plan.to

    /** Collects [RelayChecker.check] on the destination, reporting each step; null when it fails. */
    private suspend fun runChecks(
        plan: MovePlan,
        compareEvents: Boolean = true,
        onResult: (RelayResult) -> Unit,
    ): RelayResult? {
        var last: RelayResult? = null
        try {
            checker.check(plan.to, plan.roles, compareEvents).collect {
                last = it
                onResult(it)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Checks on ${plan.to.url} failed", e)
        }
        return last
    }

    private suspend fun copyThenVerify(plan: MovePlan) {
        val targets = targetsFor(plan)
        if (!targets.isEmpty()) {
            val sources = sourcesFor(plan)
            if (sources.isEmpty()) {
                _state.update { it.copy(failure = MoveFailure.NO_SOURCES) }
                return
            }
            val spec =
                CopySpec(
                    pubKey = host.pubKey,
                    sources = sources,
                    targets = targets,
                    kinds = kindsFor(plan.roles),
                    useNegentropy = true,
                )
            val tracker = MoveCopyTracker(plan.to, sources)
            var failed = false
            _state.update {
                it.copy(
                    step = MoveStep.COPYING,
                    paused = false,
                    failure = null,
                    verify = null,
                    copied = 0,
                    alreadyThere = 0,
                    refused = 0,
                    total = 0,
                    sources = tracker.sources(),
                    isDestinationBehind = false,
                    unfinishedSources = 0,
                    isOffline = false,
                )
            }
            coroutineScope {
                val ticker =
                    launch {
                        while (true) {
                            delay(PROGRESS_TICK_MS)
                            publish(tracker)
                        }
                    }
                try {
                    val result = host.copy(spec, tracker)
                    _state.update {
                        it.copy(
                            isDestinationBehind = plan.to in result.missedTargets,
                            unfinishedSources = result.unfinishedSources.size,
                            isOffline = result.nothingAnswered,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A relay misbehaving must not crash the app or strand the move in COPYING with no
                    // job: stop as a pause, so what was copied stays counted and Resume tries again.
                    Log.w(TAG, "Copy to ${plan.to.url} failed", e)
                    failed = true
                } finally {
                    ticker.cancel()
                    publish(tracker)
                }
            }
            if (failed) {
                _state.update { it.copy(paused = true) }
                return
            }
        }

        _state.update { it.copy(step = MoveStep.VERIFYING, checking = true, negentropy = false, negentropyWith = null) }
        val verify = runChecks(plan) { r -> _state.update { it.copy(verify = r) } }
        _state.update {
            it.copy(
                step = if (plan.from == null) MoveStep.DONE else MoveStep.SWITCH,
                checking = false,
                verify = verify ?: it.verify,
            )
        }
    }

    private fun publish(tracker: MoveCopyTracker) {
        val sources = tracker.sources()
        val reconciling = tracker.reconcilingSource()
        _state.update {
            it.copy(
                copied = tracker.copied(),
                alreadyThere = tracker.alreadyThere(),
                refused = tracker.refused(),
                total = tracker.total(),
                sources = sources,
                negentropy = reconciling != null,
                negentropyWith = reconciling,
            )
        }
    }
}

/** [RelayMoveHost] over the account's [RelayToolsDeps]. */
class AccountRelayMoveHost(
    private val deps: RelayToolsDeps,
) : RelayMoveHost {
    override val pubKey: String get() = deps.account.signer.pubKey
    override val scope: CoroutineScope get() = deps.scope

    override val copier =
        EventCopier(
            clientBuilder = deps.copyClient,
            nip77Hint = { relay ->
                deps.account.cache.appHost
                    .relayInfo(relay)
                    ?.supported_nips
                    ?.let { "77" in it }
            },
            relaysAtOnce = deps.relaysAtOnce,
        )

    override fun relaysIn(role: RelayRole) = deps.account.relaysIn(role)

    override fun knownRelays() = deps.knownRelays()

    override suspend fun replaceRelay(
        role: RelayRole,
        relay: NormalizedRelayUrl,
        replacing: NormalizedRelayUrl?,
    ) = deps.account.replaceRelay(role, relay, replacing)
}
