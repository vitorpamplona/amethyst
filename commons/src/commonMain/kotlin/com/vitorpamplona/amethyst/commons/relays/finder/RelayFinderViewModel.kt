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

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayChecker
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayToolsDeps
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where a candidate came from (plan §5, in priority order). */
enum class CandidateSource { FOLLOWS, KNOWN, NIP66 }

/** How well a candidate suits the role, from its NIP-11 and, once tested, its checks. */
enum class RoleFit { GREAT, GOOD, POOR, UNKNOWN }

enum class FinderFilter { USED_BY_FOLLOWS, FREE, PAID }

@Immutable
data class RelayCandidate(
    val relay: NormalizedRelayUrl,
    val sources: ImmutableSet<CandidateSource>,
    /** How many of the user's follows declare this relay for the role. */
    val followsUsing: Int,
    /** A few of those follows, for the avatar stack. */
    val followSample: ImmutableList<HexKey>,
    val inMyList: Boolean,
    /** NIP-11 `payment_required`; null until read. */
    val paid: Boolean?,
    val fit: RoleFit,
    /** The latest check of this candidate for the role; null when not tested yet. */
    val result: RelayResult?,
    val testing: Boolean,
)

@Immutable
data class RelayFinderState(
    val role: RelayRole,
    val replacing: NormalizedRelayUrl?,
    val candidates: ImmutableList<RelayCandidate> = persistentListOf(),
    val filters: ImmutableSet<FinderFilter> = persistentSetOf(FinderFilter.USED_BY_FOLLOWS),
    val loading: Boolean = true,
    /** NIP-66 discovery still running in the background. */
    val discovering: Boolean = false,
)

/**
 * The Relay Finder (plan §5) for one [role]. [replacing] is the relay a Checkup problem wants gone,
 * or null when the user is adding.
 *
 * FOUNDATION STUB: the public API is fixed; the candidate sourcing and testing are filled in by the
 * Finder work.
 */
class RelayFinderViewModel(
    val role: RelayRole,
    val replacing: NormalizedRelayUrl?,
    private val deps: RelayToolsDeps,
    private val checker: RelayChecker,
) : ViewModel() {
    private val _state = MutableStateFlow(RelayFinderState(role, replacing))
    val state: StateFlow<RelayFinderState> = _state.asStateFlow()

    fun toggle(filter: FinderFilter) {}

    /** Runs the role's full check on [relay]; its candidate row streams the result. */
    fun test(relay: NormalizedRelayUrl) {}

    /**
     * Adds [relay] to the role (and removes [replacing], in one publish, when set). Returns false
     * when the list could not be saved.
     */
    suspend fun use(relay: NormalizedRelayUrl): Boolean = false
}
