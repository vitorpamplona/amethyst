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
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf

/** Tests one relay for the jobs in [roles]. The Finder and Move's preflight use it on relays not in any list yet. */
interface RelayChecker {
    /**
     * Streams [RelayResult]s as the checks progress; the last one has phase [RelayCheckPhase.DONE].
     * Cancelling the collection stops the checks and closes their connections.
     */
    fun check(
        relay: NormalizedRelayUrl,
        roles: Set<RelayRole>,
    ): Flow<RelayResult>
}

/**
 * The Relay Checkup (plan §4): every relay in every list, tested for the job the list asks of it.
 * Account-scoped (one per `BaseAccountViewModel`, like [com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync])
 * so a run survives leaving the screen and the last report is there when the screen opens again.
 *
 * FOUNDATION STUB: the public API is fixed; the engine behind it is filled in by the engine work.
 */
@Stable
class RelayCheckup(
    private val deps: RelayToolsDeps,
) : RelayChecker {
    private val _state = MutableStateFlow(RelayCheckupState())
    val state: StateFlow<RelayCheckupState> = _state.asStateFlow()

    /** Runs the checks on every relay of [roles]. Ignored while a run is going. */
    fun start(roles: Set<RelayRole> = RelayRole.CHECKUP_ORDER.toSet()) {}

    /** Stops the run; what finished stays in the report. */
    fun stop() {}

    /** Re-runs the checks on one relay only, in every role it holds. */
    fun recheck(relay: NormalizedRelayUrl) {}

    /**
     * Sends the user's latest 0, 3, 10002, 10050 and 10051 to every relay the findability check
     * found stale or missing, then rechecks findability. Returns how many relays it sent to.
     */
    suspend fun republishLatestLists(): Int = 0

    /** Hides [relay]'s problem in [role] until it changes (reuses `RelayHealthStore`'s snooze where it can). */
    fun snooze(
        relay: NormalizedRelayUrl,
        role: RelayRole,
    ) {}

    override fun check(
        relay: NormalizedRelayUrl,
        roles: Set<RelayRole>,
    ): Flow<RelayResult> = flowOf(RelayResult(relay, roles.toImmutableSet(), RelayCheckPhase.DONE))
}
