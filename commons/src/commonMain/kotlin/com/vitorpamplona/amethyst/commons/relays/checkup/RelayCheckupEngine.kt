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

import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.core.isReplaceable
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.count
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllPages
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropyReconcileIds
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthenticator
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The Relay Checkup's engine (plan §4): runs the checks each [RelayRole] asks of a relay and turns
 * the answers into a [RelayResult]. [RelayCheckup] drives it for every relay of the account, the
 * Finder and Move through [RelayChecker.check], `amy relay checkup` from the CLI.
 *
 * A relay in several roles is connected once: every probe of one [Run] shares its clients, and the
 * role's id sets ([Run.ids]) are fetched once per relay and role however many relays compare
 * against them.
 */
class RelayCheckupEngine(
    private val subject: RelayCheckupSubject,
) {
    /** Opens a run: its clients, its memoized NIP-11 answers and id sets. Close it when done. */
    fun newRun(): Run = Run()

    /** The id set of one relay for one role's Holds filter. [served] false when the relay never answered it. */
    class IdSet(
        val ids: Set<HexKey>,
        val oldest: Long?,
        val complete: Boolean,
        val served: Boolean,
        val evidence: Evidence,
    )

    /**
     * The clients and memoized answers one check shares across relays: the crawl client (logs in),
     * the anonymous one (never does), and the stranger's (logs in as a throwaway key).
     */
    inner class Run : AutoCloseable {
        private val lock = KmpLock()
        private val pings = HashMap<NormalizedRelayUrl, Int>()
        private val listener =
            object : RelayConnectionListener {
                override fun onConnected(
                    relay: IRelayClient,
                    pingMillis: Int,
                    compressed: Boolean,
                ) {
                    lock.withLock { pings[relay.url] = pingMillis }
                }
            }

        // The stranger's client answers AUTH as the throwaway key, launched in a scope of its own
        // so a run's structured scope never waits on the authenticator's collectors.
        private val authScope = CoroutineScope(SupervisorJob())
        private val opened = ArrayList<AutoCloseable>()

        val crawl: INostrClient = subject.crawlClient().also { it.addConnectionListener(listener) }
        val anonymous: INostrClient by lazy { subject.anonymousClient().also { lock.withLock { opened += it } } }

        val stranger = NostrSignerInternal(KeyPair())
        val strangerClient: INostrClient by lazy {
            val client = subject.anonymousClient()
            val auth = RelayAuthenticator(client, authScope) { _, template, _ -> listOf(stranger.sign(template)) }
            lock.withLock {
                opened += client
                opened += AutoCloseable { auth.destroy() }
            }
            client
        }

        private val since = TimeUtils.now() - RoleExpectations.HOLDS_WINDOW_SECONDS
        private val idPermits = Semaphore(PARALLEL_RELAYS)
        private val infos = HashMap<NormalizedRelayUrl, Deferred<Nip11Answer>>()
        private val idSets = HashMap<Pair<NormalizedRelayUrl, RelayRole>, Deferred<IdSet>>()
        private val counts = HashMap<Pair<NormalizedRelayUrl, RelayRole>, Deferred<Int?>>()

        private val ownProbeLock = Mutex()
        private var ownProbe: Result<Event>? = null

        fun pingOf(relay: NormalizedRelayUrl): Int? = lock.withLock { pings[relay] }

        // The stranger probes this run published: never part of what a relay "should hold".
        private val probeIds = HashSet<HexKey>()

        fun addProbe(id: HexKey) = lock.withLock { probeIds.add(id) }

        fun probes(): Set<HexKey> = lock.withLock { probeIds.toSet() }

        /** True once the user's signer refused to sign the write probe. */
        val signFailed: Boolean get() = ownProbe?.isFailure == true

        /** The relay's NIP-11, fetched once per run; starts loading on the first ask. */
        fun infoAsync(relay: NormalizedRelayUrl): Deferred<Nip11Answer> = memo(infos, relay) { subject.relayInfo(relay) }

        suspend fun info(relay: NormalizedRelayUrl): Nip11Answer = infoAsync(relay).await()

        /** The user's write probe, signed once per run (a remote signer is asked once, not per relay). */
        suspend fun ownProbe(): Result<Event> =
            ownProbeLock.withLock {
                ownProbe ?: runCatching { subject.signer.sign(StrangerProbes.ownWrite()) }
                    .onFailure { if (it is CancellationException) throw it }
                    .also { ownProbe = it }
            }

        /** [relay]'s ids for [role]'s Holds filter over the window, fetched once per run. */
        fun idsAsync(
            relay: NormalizedRelayUrl,
            role: RelayRole,
        ): Deferred<IdSet> = memo(idSets, relay to role) { idPermits.withPermit { fetchIds(relay, role) } }

        suspend fun ids(
            relay: NormalizedRelayUrl,
            role: RelayRole,
        ): IdSet = idsAsync(relay, role).await()

        /** [relay]'s NIP-45 count of [role]'s events before the window, fetched once per run. */
        fun olderCountAsync(
            relay: NormalizedRelayUrl,
            role: RelayRole,
        ): Deferred<Int?> =
            memo(counts, relay to role) {
                val filter = RoleExpectations.holdsFilter(role, subject.pubKey, since = null, until = since, limit = null) ?: return@memo null
                idPermits.withPermit {
                    try {
                        withTimeoutOrNull(COUNT_DEADLINE_MS) { crawl.count(relay, filter, COUNT_IDLE_MS) }?.count
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.d(TAG) { "COUNT on ${relay.url} failed: ${e.message}" }
                        null
                    }
                }
            }

        private fun <K, V> memo(
            map: HashMap<K, Deferred<V>>,
            key: K,
            compute: suspend () -> V,
        ): Deferred<V> =
            lock.withLock {
                map.getOrPut(key) { authScope.async { compute() } }
            }

        private suspend fun fetchIds(
            relay: NormalizedRelayUrl,
            role: RelayRole,
        ): IdSet {
            val me = subject.pubKey
            val onlyRegular = RoleExpectations.comparesOnlyRegularEvents(role)
            val supportsNegentropy = info(relay).info?.supported_nips?.contains("77") == true
            if (supportsNegentropy) {
                val filter = RoleExpectations.holdsFilter(role, me, since, limit = null)!!
                val diff =
                    try {
                        withTimeoutOrNull(IDS_DEADLINE_MS) { crawl.negentropyReconcileIds(relay, filter, emptyList(), idleTimeoutMs = IDS_IDLE_MS) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.d(TAG) { "NIP-77 on ${relay.url} failed, paging instead: ${e.message}" }
                        null
                    }
                if (diff != null) {
                    // Negentropy hands back ids only: replaceables are left out by what the app knows of them.
                    val ids = diff.needIds.filterTo(HashSet()) { id -> !onlyRegular || subject.knownKindOf(id)?.let { isVersioned(it) } != true }
                    return IdSet(ids, oldest = null, complete = true, served = true, evidence = Evidence("[\"NEG-OPEN\",\"checkup\"," + filter.toJson() + ",…]", "${diff.needIds.size} ids · ${diff.windows} windows"))
                }
            }
            val filter = RoleExpectations.holdsFilter(role, me, since)!!
            val ids = HashSet<HexKey>()
            var oldest: Long? = null
            var error: String? = null
            val start = TimeUtils.now()
            val result =
                try {
                    withTimeoutOrNull(IDS_DEADLINE_MS) {
                        crawl.fetchAllPages(relay, listOf(filter), idleTimeoutMs = IDS_IDLE_MS) { event ->
                            if ((!onlyRegular || !isVersioned(event.kind)) && !isLeftoverProbe(event)) {
                                ids += event.id
                                oldest = minOf(oldest ?: event.createdAt, event.createdAt)
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = e.message ?: e::class.simpleName
                    null
                }
            val end = result?.end
            val served = end == PagedFetchResult.End.DRAINED || end == PagedFetchResult.End.LIMIT_REACHED || ids.isNotEmpty()
            val received =
                error?.let { "error: $it" }
                    ?: result?.let { "${it.downloaded} EVENT · ${it.end.name.lowercase()}" + (it.message?.let { m -> ": $m" } ?: "") + " in ${TimeUtils.now() - start} s" }
                    ?: "${ids.size} EVENT · no end within ${IDS_DEADLINE_MS / 1000} s"
            return IdSet(ids, oldest, complete = end == PagedFetchResult.End.DRAINED, served = served, evidence = Evidence(RelayProbes.reqText(listOf(filter)), received))
        }

        override fun close() {
            crawl.removeConnectionListener(listener)
            val toClose = lock.withLock { opened.toList().also { opened.clear() } }
            toClose.forEach {
                try {
                    it.close()
                } catch (e: Exception) {
                    Log.w(TAG, "Closing a checkup client failed", e)
                }
            }
            crawl.close()
            authScope.cancel()
        }
    }

    /**
     * Runs every check [roles] asks of [relay] on [run], calling [emit] each time its phase changes
     * and once more when it is DONE. Returns the finished result.
     */
    suspend fun checkRelay(
        run: Run,
        relay: NormalizedRelayUrl,
        roles: Set<RelayRole>,
        emit: suspend (RelayResult) -> Unit = {},
    ): RelayResult {
        var result = RelayResult(relay, roles.toImmutableSet(), RelayCheckPhase.WAITING)
        val evidence = ArrayList<Evidence>()
        val common = ArrayList<RelayCheck>()
        val perRole = LinkedHashMap<RelayRole, MutableList<RelayCheck>>()
        roles.forEach { perRole[it] = mutableListOf() }

        suspend fun phase(
            phase: RelayCheckPhase,
            progress: Progress? = null,
        ) {
            result = result.copy(phase = phase, progress = progress, common = common.toImmutableList(), evidence = evidence.toImmutableList())
            emit(result)
        }

        suspend fun finish(): RelayResult {
            val verdicts =
                perRole.mapValues { (role, checks) ->
                    RelayRoleResult(role, RelayCheckClassifier.verdictOf(role, common, checks), checks.toImmutableList())
                }
            result =
                result.copy(
                    phase = RelayCheckPhase.DONE,
                    progress = null,
                    common = common.toImmutableList(),
                    perRole = verdicts.toImmutableMap(),
                    evidence = evidence.toImmutableList(),
                    checkedAt = TimeUtils.now(),
                )
            emit(result)
            return result
        }

        if (subject.isBlocked(relay)) {
            common += RelayCheck.Connects(RelayReach.BLOCKED, null, null, CheckStatus.NOT_TESTED)
            return finish()
        }
        // A socket the builder will not dial (Tor not up yet) never answers: it would read as dead.
        if (!subject.canDial(relay)) {
            common += RelayCheck.Connects(RelayReach.WAITING_FOR_TOR, null, null, CheckStatus.NOT_TESTED)
            return finish()
        }

        val me = subject.pubKey
        phase(RelayCheckPhase.CONNECTING)
        // NIP-11 loads while the socket connects.
        val info = run.infoAsync(relay)

        // The connect read: the replaceables any of the roles compares, plus a few of the user's events.
        val replaceableKinds = roles.flatMap { RoleExpectations.replaceableKinds(it) }.distinct()
        val newest = HashMap<Int, Long>()
        val connectFilters =
            buildList {
                val plain = replaceableKinds.filter { it != KeyPackageEvent.KIND }
                if (plain.isNotEmpty()) add(Filter(kinds = plain, authors = listOf(me), limit = plain.size * 4))
                if (KeyPackageEvent.KIND in replaceableKinds) add(Filter(kinds = listOf(KeyPackageEvent.KIND), authors = listOf(me), limit = 10))
                add(Filter(authors = listOf(me), limit = 5))
            }
        var mine = 0
        val read =
            RelayProbes.read(run.crawl, relay, connectFilters) { event ->
                if (event.pubKey == me) {
                    mine++
                    if (event.kind in replaceableKinds) newest[event.kind] = maxOf(newest[event.kind] ?: 0, event.createdAt)
                }
            }
        evidence += Evidence(RelayProbes.reqText(connectFilters), read.summary())
        val reach = read.reach
        val connectMs = run.pingOf(relay)
        common += RelayCheck.Connects(reach, connectMs, read.elapsedMs.takeIf { reach == RelayReach.CONNECTED }, RelayCheckClassifier.connectsStatus(reach, connectMs, read.elapsedMs))

        phase(RelayCheckPhase.READING_INFO)
        val nip11 = info.await()
        val limits = nip11.info?.limitation
        common +=
            RelayCheck.Info(
                info = nip11.info,
                error = nip11.error,
                paid = limits?.payment_required == true,
                authRequired = limits?.auth_required == true,
                paymentsUrl = nip11.info?.payments_url,
                status = RelayCheckClassifier.infoStatus(nip11.info),
            )

        // Nothing more to learn from a relay that does not answer or turns the user away.
        if (reach != RelayReach.CONNECTED) return finish()

        if (roles.any { RoleExpectations.writesOwn(it) }) {
            phase(RelayCheckPhase.WRITING)
            common += ownWrite(run, relay, limits?.payment_required, evidence)
        }

        roles.filter { RoleExpectations.strangerWrite(it) != RoleExpectations.StrangerWrite.NONE }.forEach { role ->
            phase(RelayCheckPhase.WRITING_AS_STRANGER)
            perRole.getValue(role) += strangerWrite(run, relay, role, limits?.payment_required, evidence)
        }

        roles.forEach { role ->
            RoleExpectations.anonymousProbe(role, me)?.let { probe ->
                phase(RelayCheckPhase.READING_ANONYMOUSLY)
                val holdsAny =
                    when (role) {
                        RelayRole.OUTBOX -> mine > 0
                        RelayRole.KEY_PACKAGE -> KeyPackageEvent.KIND in newest
                        else -> run.ids(relay, role).ids.isNotEmpty()
                    }
                val answer = RelayProbes.read(run.anonymous, relay, listOf(probe.filter))
                evidence += Evidence("anonymous " + RelayProbes.reqText(listOf(probe.filter)), answer.summary())
                perRole.getValue(role) +=
                    RelayCheck.Anonymous(
                        shouldRefuse = probe.shouldRefuse,
                        served = answer.served,
                        refusedMessage = if (answer.refused) answer.message else null,
                        status = RelayCheckClassifier.anonymousStatus(probe.shouldRefuse, answer.served, answer.refused, holdsAny),
                    )
            }
        }

        roles.filter { RoleExpectations.searches(it) }.forEach { role ->
            phase(RelayCheckPhase.SEARCHING)
            perRole.getValue(role) += search(run, relay, nip11, evidence)
        }

        roles.filter { RoleExpectations.samples(it) }.forEach { role ->
            val filter = RoleExpectations.sampleFilter()
            val answer = RelayProbes.read(run.crawl, relay, listOf(filter))
            evidence += Evidence(RelayProbes.reqText(listOf(filter)), answer.summary())
            perRole.getValue(role) += RelayCheck.Sample(answer.served, RelayCheckClassifier.sampleStatus(answer.served))
        }

        // The replaceables, by created_at against the newest the app knows.
        roles.forEach { role ->
            val kinds =
                RoleExpectations
                    .replaceableKinds(role)
                    .mapNotNull { kind -> subject.latestOwn(kind)?.let { kind to RelayCheckClassifier.replaceableStateOf(newest[kind], it.createdAt) } }
                    .toMap()
            if (kinds.isNotEmpty()) perRole.getValue(role).add(0, RelayCheck.Replaceables(kinds.toImmutableMap(), RelayCheckClassifier.replaceablesStatus(kinds)))
        }

        // Holds: last, so the role's other relays have had the most time to answer their share.
        val holdsRoles = roles.filter { RoleExpectations.holdsFilter(it, me, null) != null }
        holdsRoles.forEachIndexed { index, role ->
            phase(RelayCheckPhase.COMPARING_EVENTS, Progress(index, holdsRoles.size))
            val checks = holds(run, relay, role, evidence)
            val at = perRole.getValue(role).indexOfFirst { it is RelayCheck.Replaceables } + 1
            perRole.getValue(role).addAll(at, checks)
        }

        return finish()
    }

    /**
     * Re-reads only [previous]'s replaceables (after a republish) and recomputes its verdicts,
     * keeping every other check as it was.
     */
    suspend fun refreshReplaceables(
        run: Run,
        previous: RelayResult,
    ): RelayResult {
        val me = subject.pubKey
        val kinds = previous.roles.flatMap { RoleExpectations.replaceableKinds(it) }.distinct()
        if (kinds.isEmpty()) return previous
        val newest = HashMap<Int, Long>()
        val filters = listOf(Filter(kinds = kinds, authors = listOf(me), limit = kinds.size * 4))
        val read =
            RelayProbes.read(run.crawl, previous.relay, filters) { event ->
                if (event.pubKey == me && event.kind in kinds) newest[event.kind] = maxOf(newest[event.kind] ?: 0, event.createdAt)
            }
        if (read.reach != RelayReach.CONNECTED) return previous
        val perRole =
            previous.perRole.mapValues { (role, roleResult) ->
                val states =
                    RoleExpectations
                        .replaceableKinds(role)
                        .mapNotNull { kind -> subject.latestOwn(kind)?.let { kind to RelayCheckClassifier.replaceableStateOf(newest[kind], it.createdAt) } }
                        .toMap()
                if (states.isEmpty()) {
                    roleResult
                } else {
                    val replaced = RelayCheck.Replaceables(states.toImmutableMap(), RelayCheckClassifier.replaceablesStatus(states))
                    val checks = roleResult.checks.map { if (it is RelayCheck.Replaceables) replaced else it }
                    val withNew = if (checks.any { it is RelayCheck.Replaceables }) checks else listOf(replaced) + checks
                    RelayRoleResult(role, RelayCheckClassifier.verdictOf(role, previous.common, withNew), withNew.toImmutableList())
                }
            }
        return previous.copy(
            perRole = perRole.toImmutableMap(),
            evidence = (previous.evidence + Evidence(RelayProbes.reqText(filters), read.summary())).toImmutableList(),
            checkedAt = TimeUtils.now(),
        )
    }

    private suspend fun ownWrite(
        run: Run,
        relay: NormalizedRelayUrl,
        paidRelay: Boolean?,
        evidence: MutableList<Evidence>,
    ): RelayCheck.Write {
        val event =
            run.ownProbe().getOrElse { e ->
                Log.w(TAG, "Signing the write probe failed", e)
                evidence += Evidence("sign kind ${StrangerProbes.ownWrite().kind}", "signer refused: ${e.message ?: e::class.simpleName}")
                return RelayCheck.Write(false, WriteOutcome.NOT_TESTED, e.message, null, false, CheckStatus.NOT_TESTED)
            }
        val answer = RelayProbes.writeThroughAuth(run.crawl, event, setOf(relay))[relay]
        evidence += Evidence(RelayProbes.eventText(event), RelayProbes.okText(answer))
        return writeCheck(asStranger = false, answer, paidRelay)
    }

    private suspend fun strangerWrite(
        run: Run,
        relay: NormalizedRelayUrl,
        role: RelayRole,
        paidRelay: Boolean?,
        evidence: MutableList<Evidence>,
    ): RelayCheck.Write {
        val template =
            when (RoleExpectations.strangerWrite(role)) {
                RoleExpectations.StrangerWrite.GIFT_WRAP -> StrangerProbes.giftWrap(subject.pubKey)
                else -> StrangerProbes.taggedEphemeral(subject.pubKey)
            }
        val event: Event = run.stranger.sign(template)
        run.addProbe(event.id)
        val answer = RelayProbes.writeThroughAuth(run.strangerClient, event, setOf(relay))[relay]
        evidence += Evidence("stranger " + RelayProbes.eventText(event), RelayProbes.okText(answer))
        return writeCheck(asStranger = true, answer, paidRelay)
    }

    private fun writeCheck(
        asStranger: Boolean,
        answer: RelayProbes.WriteAnswer?,
        paidRelay: Boolean?,
    ): RelayCheck.Write {
        val result = answer?.result
        val outcome = result?.let { RelayCheckClassifier.writeOutcomeOf(it, paidRelay) } ?: WriteOutcome.NO_ANSWER
        return RelayCheck.Write(
            asStranger = asStranger,
            outcome = outcome,
            message = result?.message?.takeIf { it.isNotBlank() },
            elapsedMs = result?.elapsedMs?.takeIf { it >= 0 },
            afterLogin = answer?.afterLogin == true,
            status = RelayCheckClassifier.writeStatus(outcome),
        )
    }

    private suspend fun search(
        run: Run,
        relay: NormalizedRelayUrl,
        nip11: Nip11Answer,
        evidence: MutableList<Evidence>,
    ): RelayCheck.Search {
        val supports = nip11.info?.supported_nips?.contains("50") == true
        val name = subject.searchName()?.trim()?.takeIf { it.isNotEmpty() }
        if (name == null) {
            evidence += Evidence("search", "the app knows no name to search the user by")
            return RelayCheck.Search(supports, foundUser = false, status = CheckStatus.NOT_TESTED)
        }
        val filter = RoleExpectations.searchFilter(name)
        var found = false
        val answer = RelayProbes.read(run.crawl, relay, listOf(filter)) { if (it.pubKey == subject.pubKey) found = true }
        evidence += Evidence(RelayProbes.reqText(listOf(filter)), answer.summary())
        return RelayCheck.Search(supports, found, RelayCheckClassifier.searchStatus(supports, found))
    }

    /**
     * The Holds checks of [relay] in [role]: the exact comparison over the window against the union
     * of the role's other relays (or the app's own copy when it has none), then, when the relays
     * answer NIP-45, an estimate of older history.
     */
    private suspend fun holds(
        run: Run,
        relay: NormalizedRelayUrl,
        role: RelayRole,
        evidence: MutableList<Evidence>,
    ): List<RelayCheck.Holds> {
        val siblings = subject.relaysIn(role).filter { it != relay && !subject.isBlocked(it) && subject.canDial(it) }
        val own = run.ids(relay, role)
        evidence += own.evidence
        val references = siblings.map { run.idsAsync(it, role) }.awaitAll().filter { it.served }
        val probes = run.probes()
        val ownIds = own.ids - probes
        val union = HashSet(ownIds)
        references.forEach { union += it.ids }
        if (references.isEmpty()) {
            // One relay: nothing to compare with but what the app itself holds.
            val since = TimeUtils.now() - RoleExpectations.HOLDS_WINDOW_SECONDS
            val filter = RoleExpectations.holdsFilter(role, subject.pubKey, since, limit = null)!!
            val onlyRegular = RoleExpectations.comparesOnlyRegularEvents(role)
            subject.ownCopy(filter).forEach { if (!onlyRegular || !isVersioned(it.kind)) union += it.id }
        }
        union -= probes
        val exact =
            RelayCheck.Holds(
                found = ownIds.size,
                expected = union.size,
                exact = own.complete && references.all { it.complete },
                oldestFound = own.oldest,
                status = if (own.served) RelayCheckClassifier.holdsStatus(ownIds.size, union.size) else CheckStatus.WARN,
            )
        if (!RoleExpectations.estimatesHistory(role)) return listOf(exact)

        val ownCount = run.olderCountAsync(relay, role).await() ?: return listOf(exact)
        val siblingCounts = siblings.map { run.olderCountAsync(it, role) }.awaitAll().filterNotNull()
        if (siblingCounts.isEmpty()) return listOf(exact)
        val expected = maxOf(ownCount, siblingCounts.max())
        evidence += Evidence("[\"COUNT\",\"checkup\",…until ${TimeUtils.now() - RoleExpectations.HOLDS_WINDOW_SECONDS}]", "$ownCount here; up to $expected on the role's other relays")
        return listOf(exact, RelayCheck.Holds(ownCount, expected, exact = false, oldestFound = null, status = RelayCheckClassifier.holdsStatus(ownCount, expected)))
    }

    companion object {
        private const val TAG = "RelayCheckupEngine"

        /** Relays checked at once (the assistant's relay test used the same). */
        const val PARALLEL_RELAYS = 12

        /** At most this many relays in one Checkup run; the rest are NOT_TESTED (plan §4, "Cost"). */
        const val MAX_RELAYS = 30

        private const val IDS_IDLE_MS = 10_000L
        private const val IDS_DEADLINE_MS = 45_000L
        private const val COUNT_IDLE_MS = 8_000L
        private const val COUNT_DEADLINE_MS = 12_000L

        /** An empty kind 1059: a stranger probe of an earlier run, left by a relay that ignores NIP-40. */
        fun isLeftoverProbe(event: Event) = event.kind == GiftWrapEvent.KIND && event.content.isEmpty()

        /** Replaceable and addressable kinds: a relay keeps one version, so they are compared by `created_at`, not id. */
        fun isVersioned(kind: Int) = kind.isReplaceable() || kind.isAddressable()

        /** An empty result for a relay the run did not get to. */
        fun notTested(
            relay: NormalizedRelayUrl,
            roles: Set<RelayRole>,
        ) = RelayResult(
            relay = relay,
            roles = roles.toImmutableSet(),
            phase = RelayCheckPhase.DONE,
            perRole = roles.associateWith { RelayRoleResult(it, RelayVerdict.NOT_TESTED, persistentListOf()) }.toImmutableMap(),
        )
    }
}
