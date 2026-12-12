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
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayChecker
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayToolsDeps
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
    val sources: ImmutableList<MoveSourceProgress> = persistentListOf(),
    /** The Checkup's checks re-run on the destination after the copy. */
    val verify: RelayResult? = null,
    val failure: MoveFailure? = null,
)

/**
 * Relay Move (plan §6): copy a role's events to a new relay, verify, then switch the list.
 * Account-scoped so a copy keeps going when the user leaves the screen.
 *
 * FOUNDATION STUB: the public API is fixed; the engine is filled in by the Move work.
 */
@Stable
class RelayMove(
    private val deps: RelayToolsDeps,
    private val checker: RelayChecker,
) {
    private val _state = MutableStateFlow(RelayMoveState())
    val state: StateFlow<RelayMoveState> = _state.asStateFlow()

    /** Sets the plan and runs the preflight on [to]. Replaces a finished move; ignored while one is copying. */
    fun plan(
        from: NormalizedRelayUrl?,
        to: NormalizedRelayUrl,
        roles: Set<RelayRole>,
    ) {}

    fun startCopy() {}

    fun stop() {}

    /** Adds the destination to every planned role and, when [removeOld], removes [MovePlan.from], in one publish per list. */
    suspend fun switch(removeOld: Boolean): Boolean = false

    /** Back to PLAN with no plan, once DONE or after a failure. */
    fun reset() {}
}
