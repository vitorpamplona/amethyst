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
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayChecker
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayToolsDeps
import com.vitorpamplona.amethyst.commons.relays.checkup.relaysIn
import com.vitorpamplona.amethyst.commons.relays.checkup.replaceRelay
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAll
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip66RelayMonitor.reachability.RelayProber
import com.vitorpamplona.quartz.utils.Log
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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
    /** The relay's NIP-11 document once read: icon, fees, payments url. */
    val info: Nip11RelayInformation? = null,
    /** The automatic liveness probe's answer; null when not probed. */
    val liveness: Liveness? = null,
    /** The role's criteria this relay fails, worst first: why its fit is POOR. */
    val failing: ImmutableList<FitCriterion> = persistentListOf(),
)

@Immutable
data class RelayFinderState(
    val role: RelayRole,
    val replacing: NormalizedRelayUrl?,
    /** The candidates the [filters] keep, best fit first, the user's own relays last. */
    val candidates: ImmutableList<RelayCandidate> = persistentListOf(),
    val filters: ImmutableSet<FinderFilter> = persistentSetOf(FinderFilter.USED_BY_FOLLOWS),
    val loading: Boolean = true,
    /** NIP-66 discovery still running in the background. */
    val discovering: Boolean = false,
    /** Every candidate found, before the filters. */
    val totalCandidates: Int = 0,
    /** How many relays the role has now, the replaced one included. */
    val inRole: Int = 0,
)

/**
 * The Relay Finder (plan §5) for one [role]. [replacing] is the relay a Checkup problem wants gone,
 * or null when the user is adding.
 *
 * On start it lists the follows' relays for the role and the relays the app knows, reads their
 * NIP-11, probes the top [PROBE_TOP] for liveness and runs NIP-66 discovery (cached for a day),
 * streaming each answer into [state]. Every network step runs on clients from
 * [RelayToolsDeps.crawlClient], closed when the step ends.
 */
class RelayFinderViewModel(
    val role: RelayRole,
    val replacing: NormalizedRelayUrl?,
    private val deps: RelayToolsDeps,
    private val checker: RelayChecker,
) : ViewModel() {
    private val inputs = MutableStateFlow(FinderInputs(role, replacing = replacing))
    private val filters = MutableStateFlow(if (role.hasFollowSource()) setOf(FinderFilter.USED_BY_FOLLOWS) else emptySet())
    private val loading = MutableStateFlow(true)
    private val discovering = MutableStateFlow(false)

    /** Where each relay the user checked sat when they tapped Check: its card stays there. */
    private val held = MutableStateFlow<Map<NormalizedRelayUrl, Int>>(emptyMap())

    private val tests = mutableMapOf<NormalizedRelayUrl, Job>()

    val state: StateFlow<RelayFinderState> =
        combine(inputs, filters, loading, discovering, held) { inputs, filters, loading, discovering, held ->
            val all = buildCandidates(inputs)
            RelayFinderState(
                role = role,
                replacing = replacing,
                candidates = holdPositions(applyFilters(all, filters), held).toImmutableList(),
                filters = filters.toImmutableSet(),
                loading = loading,
                discovering = discovering,
                totalCandidates = all.size,
                inRole = inputs.myRelays.size + if (replacing != null && replacing in deps.account.relaysIn(role)) 1 else 0,
            )
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, RelayFinderState(role, replacing, filters = filters.value.toImmutableSet()))

    init {
        viewModelScope.launch(Dispatchers.IO) { gather() }
    }

    private suspend fun gather() {
        val account = deps.account
        val nip11 = account.cache.appHost.nip11Cache
        val known = deps.knownRelays().take(KNOWN_SCAN)
        val follows = account.followsPerRelayFor(role)
        val cachedNip66 = Nip66Discovery.cachedOrNull()

        inputs.update {
            it.copy(
                myRelays = account.relaysIn(role).filter { relay -> relay != replacing },
                blocked = account.blockedRelayList.flow.value,
                follows = follows,
                known = known,
                nip66 = cachedNip66 ?: emptyMap(),
                info = (known + follows.keys).mapNotNull { relay -> nip11.peek(relay)?.let { relay to it } }.toMap(),
            )
        }
        // Few follows, or follows who only use the user's own relays: "used by follows" would hide
        // almost every candidate, so it starts off and stays one tap away.
        filters.value = defaultFilters(role, buildCandidates(inputs.value))
        loading.value = false

        coroutineScope {
            launch { fetchFollowLists() }
            launch { loadInfo() }
            launch { probeTop() }
            if (cachedNip66 == null) {
                launch {
                    discovering.value = true
                    try {
                        val discovered = Nip66Discovery.discoverCached(deps.crawlClient)
                        inputs.update { it.copy(nip66 = discovered) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "NIP-66 discovery failed", e)
                    } finally {
                        discovering.value = false
                    }
                    launch { loadInfo() }
                    probeTop()
                }
            }
        }
    }

    /**
     * Reads the follows' lists of the role's kind from relays (the cache holds only the ones the
     * app needed so far, so few DM, key package or search lists), then recounts the follows per
     * relay. Asked where such lists live: the user's indexers and own relays, and the relays most
     * follows post to.
     */
    private suspend fun fetchFollowLists() {
        val kind = role.followListKind() ?: return
        val account = deps.account
        val follows =
            account.kind3FollowList.flow.value.authors
                .toList()
        if (follows.isEmpty()) return
        val sources =
            (
                account.relaysIn(RelayRole.INDEXER) +
                    account.relaysIn(RelayRole.OUTBOX) +
                    account.relaysIn(RelayRole.INBOX) +
                    account.followsPerRelayFor(RelayRole.OUTBOX).keys.take(FOLLOW_OUTBOXES)
            ).distinct()
        if (sources.isEmpty()) return
        val filters = follows.chunked(AUTHORS_PER_FILTER).map { Filter(kinds = listOf(kind), authors = it) }
        val client = deps.crawlClient()
        try {
            val events = withTimeoutOrNull(FOLLOW_LISTS_TIMEOUT_MS) { client.fetchAll(filters = sources.associateWith { filters }, idleTimeoutMs = FOLLOW_LISTS_IDLE_MS) }.orEmpty()
            val newest = HashMap<HexKey, Event>()
            events.forEach { event -> if (event.kind == kind && (newest[event.pubKey]?.createdAt ?: -1) < event.createdAt) newest[event.pubKey] = event }
            if (newest.isEmpty()) return
            val counted = account.followsPerRelayFor(role, newest)
            inputs.update { it.copy(follows = counted) }
            // Lists that just arrived name relays the first pass could not: their NIP-11 and liveness.
            loadInfo()
            probeTop()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Reading the follows' lists failed", e)
        } finally {
            client.close()
        }
    }

    /** Reads the NIP-11 document of every candidate that has none yet, a few at a time. */
    private suspend fun loadInfo() {
        val nip11 = deps.account.cache.appHost.nip11Cache
        val current = inputs.value
        val missing = buildCandidates(current).map { it.relay }.filter { it !in current.info && deps.canDial(it) }
        val permits = Semaphore(NIP11_PARALLEL)
        coroutineScope {
            missing.forEach { relay ->
                launch {
                    permits.withPermit {
                        nip11.loadRelayInfo(
                            relay = relay,
                            onInfo = { info -> inputs.update { it.copy(info = it.info + (relay to info)) } },
                            onError = { _, _, _ -> },
                        )
                    }
                }
            }
        }
    }

    /**
     * Relays a probe is already dialing. Filter toggles and the discovery pass each start a probe;
     * without this, quick toggles would dial the same top relays from several clients at once.
     */
    private val probing = MutableStateFlow<Set<NormalizedRelayUrl>>(emptySet())

    /** Probes the liveness of the top [PROBE_TOP] candidates not probed or being probed yet. */
    private suspend fun probeTop() {
        val current = inputs.value
        var top: List<NormalizedRelayUrl> = emptyList()
        probing.update { busy ->
            top =
                applyFilters(buildCandidates(current), filters.value)
                    .map { it.relay }
                    .filter { it !in current.liveness && it !in busy && deps.canDial(it) }
                    .take(PROBE_TOP)
            busy + top
        }
        if (top.isEmpty()) return

        val client = deps.crawlClient()
        try {
            RelayProber(client).probeFlow(top, timeoutMs = PROBE_TIMEOUT_MS).collect { verdict ->
                val liveness = Liveness(verdict.reachable, verdict.rttOpenMs.takeIf { it >= 0 })
                inputs.update { it.copy(liveness = it.liveness + (verdict.relay to liveness)) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Liveness probe failed", e)
        } finally {
            client.close()
            probing.update { it - top.toSet() }
        }
    }

    fun toggle(filter: FinderFilter) {
        filters.update { if (filter in it) it - filter else it + filter }
        viewModelScope.launch(Dispatchers.IO) { probeTop() }
    }

    /** Runs the role's full check on [relay]; its candidate row streams the result. */
    fun test(relay: NormalizedRelayUrl) {
        if (tests[relay]?.isActive == true) return
        if (!deps.canDial(relay)) return
        val at = state.value.candidates.indexOfFirst { it.relay == relay }
        if (at >= 0) held.update { if (relay in it) it else it + (relay to at) }
        tests[relay] =
            viewModelScope.launch(Dispatchers.IO) {
                inputs.update { it.copy(testing = it.testing + relay) }
                try {
                    checker.check(relay, setOf(role)).collect { result ->
                        inputs.update { it.copy(results = it.results + (relay to result)) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Check of ${relay.url} failed", e)
                } finally {
                    inputs.update { it.copy(testing = it.testing - relay) }
                }
            }
    }

    /**
     * Adds [relay] to the role (and removes [replacing], in one publish, when set). Returns false
     * when the list could not be saved.
     */
    suspend fun use(relay: NormalizedRelayUrl): Boolean =
        withContext(Dispatchers.IO) {
            val saved = deps.account.replaceRelay(role, relay, replacing)
            if (saved) {
                inputs.update { if (relay in it.myRelays) it else it.copy(myRelays = it.myRelays + relay) }
            }
            saved
        }

    override fun onCleared() {
        tests.values.forEach { it.cancel() }
        super.onCleared()
    }

    companion object {
        private const val TAG = "RelayFinder"

        /** Candidates probed for liveness as soon as they are listed. */
        const val PROBE_TOP = 12
        const val PROBE_TIMEOUT_MS = 10_000L
        const val NIP11_PARALLEL = 6

        /** How many known relays the merge looks at; it keeps [CandidateLimits.KNOWN] of them. */
        const val KNOWN_SCAN = 300

        /** The follows' busiest outboxes also asked for their lists. */
        const val FOLLOW_OUTBOXES = 10
        const val AUTHORS_PER_FILTER = 300
        const val FOLLOW_LISTS_IDLE_MS = 5_000L
        const val FOLLOW_LISTS_TIMEOUT_MS = 20_000L
    }
}
