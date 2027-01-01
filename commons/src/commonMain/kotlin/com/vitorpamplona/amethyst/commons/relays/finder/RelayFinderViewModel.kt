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
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayChecker
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupEngine
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayToolsDeps
import com.vitorpamplona.amethyst.commons.relays.checkup.relaysIn
import com.vitorpamplona.amethyst.commons.relays.checkup.replaceRelay
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAll
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.utils.Log
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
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
    /** The latest finished check of this candidate for the role; null when not checked yet. */
    val result: RelayResult?,
    /** Being checked, or waiting for its turn. */
    val testing: Boolean,
    /** The relay's NIP-11 document once read: icon, fees, payments url. */
    val info: Nip11RelayInformation? = null,
    /** Who runs it, by its own NIP-11, when the user follows them. */
    val operator: HexKey? = null,
    /** The role's criteria this relay fails, worst first: why its fit is POOR. */
    val failing: ImmutableList<FitCriterion> = persistentListOf(),
) {
    /** The one follow who uses it is the one who runs it: naming them once says both. */
    val usedOnlyByOperator: Boolean
        get() = operator != null && followsUsing == 1 && followSample.singleOrNull() == operator
}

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
    /** The first checks are in and the list took its order: the top pick can be trusted. */
    val settled: Boolean = false,
)

/**
 * The Relay Finder (plan §5) for one [role]. [replacing] is the relay a Checkup problem wants gone,
 * or null when the user is adding.
 *
 * On start it lists the follows' relays for the role and the relays the app knows, reads their
 * NIP-11 and runs NIP-66 discovery (cached for a day), streaming each answer into [state]. It
 * checks the top [CHECK_TOP] for the role by itself, and the rest as the user scrolls to them
 * ([shown]). Once the first checks are in the list is sorted by them, once; after that a result
 * changes its card in place and never moves it.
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

    /** The order the list took once the first checks were in; null before. See [keepOrder]. */
    private val order = MutableStateFlow<List<NormalizedRelayUrl>?>(null)

    /** The relays waiting for a check, in the order they were asked for. */
    private val wanted = Channel<NormalizedRelayUrl>(Channel.UNLIMITED)

    /** Every relay a check was asked for: each is checked by itself once. */
    private val asked = MutableStateFlow<Set<NormalizedRelayUrl>>(emptySet())

    /** Whether the top of the list is on screen: sorting it under a user who scrolled away would lose their place. */
    private val atTop = MutableStateFlow(true)

    private val tests = mutableMapOf<NormalizedRelayUrl, Job>()

    val state: StateFlow<RelayFinderState> =
        combine(inputs, filters, loading, discovering, order) { inputs, filters, loading, discovering, order ->
            val all = inOrder(inputs, order)
            RelayFinderState(
                role = role,
                replacing = replacing,
                candidates = applyFilters(all, filters).toImmutableList(),
                filters = filters.toImmutableSet(),
                loading = loading,
                discovering = discovering,
                totalCandidates = all.size,
                inRole = inputs.myRelays.size + if (replacing != null && replacing in deps.account.relaysIn(role)) 1 else 0,
                settled = order != null,
            )
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, RelayFinderState(role, replacing, filters = filters.value.toImmutableSet()))

    init {
        viewModelScope.launch(Dispatchers.IO) { gather() }
        viewModelScope.launch(Dispatchers.IO) {
            checker.checkEach(wanted.receiveAsFlow(), setOf(role)).collect { result ->
                inputs.update { it.copy(results = it.results + (result.relay to result), testing = it.testing - result.relay) }
            }
        }
    }

    /** Every candidate in [order], or by what is known without the checks while there is none yet. */
    private fun inOrder(
        inputs: FinderInputs,
        order: List<NormalizedRelayUrl>?,
    ): List<RelayCandidate> = keepOrder(buildCandidates(inputs), order ?: buildCandidates(inputs.copy(results = emptyMap())).map { it.relay })

    /** The card of [relay] came on screen: it is checked, unless it was already. */
    fun shown(relay: NormalizedRelayUrl) = askFor(listOf(relay))

    fun onAtTop(top: Boolean) {
        atTop.value = top
    }

    private fun askFor(relays: List<NormalizedRelayUrl>) {
        val fresh = relays.filter { relay -> relay !in asked.getAndUpdate { it + relay } }
        if (fresh.isEmpty()) return
        inputs.update { it.copy(testing = it.testing + fresh) }
        fresh.forEach { wanted.trySend(it) }
    }

    /** Asks for the first [CHECK_TOP] candidates on the list that have had no check yet. */
    private fun checkTop() =
        askFor(
            applyFilters(inOrder(inputs.value, order.value), filters.value)
                .filter { !it.inMyList && it.relay !in asked.value }
                .take(CHECK_TOP)
                .map { it.relay },
        )

    /**
     * Checks the top of the list, and more of it while too few turn out good, then sorts the list by
     * what the checks found. Waits for [sources], which may still bring better relays, but never
     * longer than [SETTLE_MS] in all.
     */
    private suspend fun settle(sources: List<Job>) {
        withTimeoutOrNull(SETTLE_MS) {
            checkTop()
            sources.joinAll()
            repeat(SETTLE_ROUNDS) {
                checkTop()
                val done = inputs.first { it.testing.isEmpty() }
                val good = applyFilters(buildCandidates(done), filters.value).count { !it.inMyList && it.result != null && (it.fit == RoleFit.GREAT || it.fit == RoleFit.GOOD) }
                if (good >= ENOUGH_GOOD) return@withTimeoutOrNull
            }
        }
        atTop.first { it }
        sortByChecks()
    }

    private fun sortByChecks() {
        order.value = buildCandidates(inputs.value).map { it.relay }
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
                following =
                    account.kind3FollowList.flow.value.authors
                        .toSet(),
                nip66 = cachedNip66 ?: emptyMap(),
                info = (known + follows.keys).mapNotNull { relay -> nip11.peek(relay)?.let { relay to it } }.toMap(),
            )
        }
        // Few follows, or follows who only use the user's own relays: "used by follows" would hide
        // almost every candidate, so it starts off and stays one tap away.
        filters.value = defaultFilters(role, buildCandidates(inputs.value))
        loading.value = false

        coroutineScope {
            val sources =
                listOf(
                    launch { fetchFollowLists() },
                    launch { loadInfo() },
                    launch { if (cachedNip66 == null) discover() },
                )
            launch { settle(sources) }
        }
    }

    private suspend fun discover() {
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
        loadInfo()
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
        // The rest would wait for a connection while the read below gives up on them.
        val asked = sources.take(deps.relaysAtOnce(sources.size))
        val filters = follows.chunked(AUTHORS_PER_FILTER).map { Filter(kinds = listOf(kind), authors = it) }
        val client = deps.crawlClient()
        try {
            val events = withTimeoutOrNull(FOLLOW_LISTS_TIMEOUT_MS) { client.fetchAll(filters = asked.associateWith { filters }, idleTimeoutMs = FOLLOW_LISTS_IDLE_MS) }.orEmpty()
            val newest = HashMap<HexKey, Event>()
            events.forEach { event -> if (event.kind == kind && (newest[event.pubKey]?.createdAt ?: -1) < event.createdAt) newest[event.pubKey] = event }
            if (newest.isEmpty()) return
            val counted = account.followsPerRelayFor(role, newest)
            inputs.update { it.copy(follows = counted) }
            // Lists that just arrived name relays the first pass could not.
            loadInfo()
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

    fun toggle(filter: FinderFilter) {
        filters.update { if (filter in it) it - filter else it + filter }
        // The user changed what the list shows: it may take a new order too.
        if (order.value != null) sortByChecks()
    }

    /** Runs the role's full check on [relay] again, comparing events too; the last result shows until it ends. */
    fun test(relay: NormalizedRelayUrl) {
        if (tests[relay]?.isActive == true) return
        if (!deps.canDial(relay)) return
        tests[relay] =
            viewModelScope.launch(Dispatchers.IO) {
                inputs.update { it.copy(testing = it.testing + relay) }
                try {
                    checker.check(relay, setOf(role)).collect { result ->
                        if (result.phase == RelayCheckPhase.DONE) inputs.update { it.copy(results = it.results + (relay to result)) }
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

        /** Candidates checked without being scrolled to: as many as run at once. */
        const val CHECK_TOP = RelayCheckupEngine.PARALLEL_RELAYS

        /** The list takes its order by then, whatever is still being checked. */
        const val SETTLE_MS = 25_000L

        /** How many times it checks [CHECK_TOP] more while fewer than [ENOUGH_GOOD] turned out good. */
        const val SETTLE_ROUNDS = 3
        const val ENOUGH_GOOD = 3
        const val NIP11_PARALLEL = 12

        /** How many known relays the merge looks at; it keeps [CandidateLimits.KNOWN] of them. */
        const val KNOWN_SCAN = 300

        /** The follows' busiest outboxes also asked for their lists. */
        const val FOLLOW_OUTBOXES = 10
        const val AUTHORS_PER_FILTER = 300
        const val FOLLOW_LISTS_IDLE_MS = 5_000L
        const val FOLLOW_LISTS_TIMEOUT_MS = 20_000L
    }
}
