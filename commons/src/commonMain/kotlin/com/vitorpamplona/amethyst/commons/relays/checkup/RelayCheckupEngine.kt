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
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.count
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllPages
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropyReconcileIds
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthenticator
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile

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
    private val timeouts: RelayCheckupTimeouts = RelayCheckupTimeouts.DEFAULT,
) {
    /** [RelayProbes.read] with this engine's [timeouts]. */
    private suspend fun probeRead(
        client: INostrClient,
        relay: NormalizedRelayUrl,
        filters: List<Filter>,
        onEvent: (Event) -> Unit = {},
    ): RelayProbes.ReadAnswer = RelayProbes.read(client, relay, filters, timeouts.readIdleMs, timeouts.readDeadlineMs, onEvent)

    /** [RelayProbes.writeThroughAuth] with this engine's [timeouts]. */
    private suspend fun probeWrite(
        client: INostrClient,
        event: Event,
        relays: Set<NormalizedRelayUrl>,
    ) = RelayProbes.writeThroughAuth(client, event, relays, timeouts.writeTimeoutS)

    /**
     * Opens a run: its clients, its memoized NIP-11 answers and id sets. Close it when done.
     *
     * With [reuseRecent], the role's *other* relays answer from what an earlier run fetched in the
     * last [RECENT_TTL_SECONDS] instead of being crawled again: a Finder test, a Move preflight or a
     * single recheck checks one relay against siblings a full run just read. The relay under test is
     * always read fresh.
     */
    fun newRun(reuseRecent: Boolean = false): Run = Run(reuseRecent)

    private class Recent<T>(
        val at: Long,
        val value: T,
    )

    // What runs fetched, per (relay, role), so a later run can reuse a sibling's answer. Insertion
    // ordered and capped, oldest out first.
    private val recentLock = KmpLock()
    private val recentIds = LinkedHashMap<Pair<NormalizedRelayUrl, RelayRole>, Recent<IdSet>>()
    private val recentCounts = LinkedHashMap<Pair<NormalizedRelayUrl, RelayRole>, Recent<Int?>>()

    private fun <T> recall(
        map: LinkedHashMap<Pair<NormalizedRelayUrl, RelayRole>, Recent<T>>,
        key: Pair<NormalizedRelayUrl, RelayRole>,
    ): Recent<T>? =
        recentLock.withLock {
            map[key]?.takeIf { TimeUtils.now() - it.at < RECENT_TTL_SECONDS }
        }

    private fun <T> remember(
        map: LinkedHashMap<Pair<NormalizedRelayUrl, RelayRole>, Recent<T>>,
        key: Pair<NormalizedRelayUrl, RelayRole>,
        value: T,
    ) {
        recentLock.withLock {
            map.remove(key)
            map[key] = Recent(TimeUtils.now(), value)
            while (map.size > RECENT_MAX_ENTRIES) map.remove(map.keys.first())
        }
    }

    /** The sampled follows and the `created_at` of the newest relay list the app holds of each. */
    class Follows(
        val sample: List<HexKey>,
        val knownListAt: Map<HexKey, Long>,
    )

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
    inner class Run(
        private val reuseRecent: Boolean = false,
    ) : AutoCloseable {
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
        private val idPermits = Semaphore(relaysAtOnce())
        private val infos = HashMap<NormalizedRelayUrl, Deferred<Nip11Answer>>()
        private val idSets = HashMap<Pair<NormalizedRelayUrl, RelayRole>, Deferred<IdSet>>()
        private val counts = HashMap<Pair<NormalizedRelayUrl, RelayRole>, Deferred<Int?>>()
        private val unions = HashMap<RelayRole, Deferred<Set<HexKey>>>()
        private val ownCopies = HashMap<RelayRole, Deferred<Set<HexKey>>>()

        private val ownProbeLock = Mutex()
        private var ownProbe: Result<Event>? = null

        // One lock per probe: the stranger's wrap signs locally and must not wait on the user's signer.
        private val wrapLock = Mutex()
        private val privateItemLock = Mutex()
        private val deletionsLock = Mutex()
        private var strangerWrap: Event? = null
        private var privateItem: Result<Event>? = null
        private val deletions = HashMap<HexKey, Result<Event>>()
        private var follows: Deferred<Follows>? = null

        fun pingOf(relay: NormalizedRelayUrl): Int? = lock.withLock { pings[relay] }

        // The probes this run published, and the user's deletions of them: never part of what a relay "should hold".
        private val probeIds = HashSet<HexKey>()

        fun addProbe(id: HexKey) = lock.withLock { probeIds.add(id) }

        fun probes(): Set<HexKey> = lock.withLock { probeIds.toSet() }

        /** True once the user's signer refused to sign the write probe. */
        val signFailed: Boolean get() = ownProbe?.isFailure == true

        /** The relay's NIP-11, fetched once per run; starts loading on the first ask. */
        fun infoAsync(relay: NormalizedRelayUrl): Deferred<Nip11Answer> = memo(infos, relay) { subject.relayInfo(relay) }

        suspend fun info(relay: NormalizedRelayUrl): Nip11Answer = infoAsync(relay).await()

        /**
         * The user's signed write probe. It expires [RelayProbeWriteTest.EXPIRATION_SECONDS] after it
         * is made, and a long run reaches its last relays minutes in, so it is signed again once it is
         * [OWN_PROBE_MAX_AGE_SECONDS] old: a relay enforcing NIP-40 would reject a stale one as expired
         * and the check would call a healthy relay read-only. A remote signer is asked about once a
         * minute, not once per relay. A failed sign is kept: no point asking again.
         */
        suspend fun ownProbe(): Result<Event> =
            ownProbeLock.withLock {
                val cached = ownProbe
                val fresh = cached?.getOrNull()?.let { TimeUtils.now() - it.createdAt < OWN_PROBE_MAX_AGE_SECONDS } ?: false
                if (cached != null && (cached.isFailure || fresh)) {
                    cached
                } else {
                    runCatching { signAsUser(StrangerProbes.ownWrite()) }
                        .onFailure { if (it is CancellationException) throw it }
                        .also { ownProbe = it }
                }
            }

        /**
         * The stranger's empty gift wrap, signed once per run and shared by every DM relay, so the
         * user signs one deletion of it, not one per relay. Signed again once it is
         * [SHARED_PROBE_MAX_AGE_SECONDS] old, well before its expiration.
         */
        suspend fun strangerGiftWrap(): Event =
            wrapLock.withLock {
                strangerWrap?.takeIf { TimeUtils.now() - it.createdAt < SHARED_PROBE_MAX_AGE_SECONDS }
                    ?: stranger.sign(StrangerProbes.giftWrap(subject.pubKey)).also { strangerWrap = it }
            }

        /** The user's private-storage probe (see [StrangerProbes.privateItem]), signed once per run like [ownProbe]. */
        suspend fun privateItem(): Result<Event> =
            privateItemLock.withLock {
                val cached = privateItem
                val fresh = cached?.getOrNull()?.let { TimeUtils.now() - it.createdAt < SHARED_PROBE_MAX_AGE_SECONDS } ?: false
                if (cached != null && (cached.isFailure || fresh)) {
                    cached
                } else {
                    runCatching<Event> { signAsUser(StrangerProbes.privateItem()) }
                        .onFailure { if (it is CancellationException) throw it }
                        .also { privateItem = it }
                }
            }

        /** The user's deletion request of [probe], signed once per probe whichever relays it goes to. */
        suspend fun deletionOf(probe: Event): Result<Event> =
            deletionsLock.withLock {
                deletions[probe.id] ?: runCatching<Event> { signAsUser(StrangerProbes.deletionOf(probe)) }
                    .onFailure { if (it is CancellationException) throw it }
                    .onSuccess { addProbe(it.id) }
                    .also { deletions[probe.id] = it }
            }

        /**
         * Signs [template] with the user's signer, giving up after [RelayCheckupTimeouts.userSignTimeoutMs]: a bunker
         * that never answers must not stall every relay waiting on this probe. A timeout fails like
         * a refusal (it is not a [CancellationException], so the run goes on).
         */
        private suspend fun <T : Event> signAsUser(template: EventTemplate<T>): T =
            withTimeoutOrNull(timeouts.userSignTimeoutMs) { subject.signer.sign(template) }
                ?: throw IllegalStateException("the signer did not answer within ${timeouts.userSignTimeoutMs / 1000} s")

        /** The follows the indexer and proxy checks sample, and the newest relay list the app knows of each. */
        suspend fun follows(): Follows {
            val pending =
                lock.withLock {
                    follows ?: authScope
                        .async {
                            val sample = subject.followsSample(RoleExpectations.FOLLOWS_SAMPLE).distinct()
                            Follows(sample, sample.mapNotNull { pk -> subject.latestKnown(AdvertisedRelayListEvent.KIND, pk)?.let { pk to it.createdAt } }.toMap())
                        }.also { follows = it }
                }
            return pending.await()
        }

        /**
         * [relay]'s ids for [role]'s Holds filter over the window, fetched once per run. A [sibling]
         * may come from an earlier run's answer (see [newRun]); the relay under test never does.
         */
        fun idsAsync(
            relay: NormalizedRelayUrl,
            role: RelayRole,
            sibling: Boolean = false,
        ): Deferred<IdSet> =
            memo(idSets, relay to role) {
                val key = relay to role
                (if (reuseRecent && sibling) recall(recentIds, key)?.value else null)
                    ?: idPermits.withPermit { fetchIds(relay, role) }.also { if (it.served) remember(recentIds, key, it) }
            }

        suspend fun ids(
            relay: NormalizedRelayUrl,
            role: RelayRole,
        ): IdSet = idsAsync(relay, role).await()

        /**
         * Every id the role's dialable relays served, fetched and merged once per run and role: each
         * relay's Holds compares against the same union, so it is not rebuilt per relay.
         */
        fun roleUnionAsync(role: RelayRole): Deferred<Set<HexKey>> =
            memo(unions, role) {
                val relays = subject.relaysIn(role).filter { !subject.isBlocked(it) && subject.canDial(it) }
                val union = HashSet<HexKey>()
                relays.map { idsAsync(it, role, sibling = true) }.awaitAll().forEach { if (it.served) union += it.ids }
                union
            }

        /** What the app itself holds for [role]'s Holds filter, read once per run and role. */
        fun ownCopyAsync(role: RelayRole): Deferred<Set<HexKey>> =
            memo(ownCopies, role) {
                val filter = RoleExpectations.holdsFilter(role, subject.pubKey, since, limit = null)!!
                val onlyRegular = RoleExpectations.comparesOnlyRegularEvents(role)
                subject.ownCopy(filter).mapNotNullTo(HashSet()) { if (!onlyRegular || !isVersioned(it.kind)) it.id else null }
            }

        /** [relay]'s NIP-45 count of [role]'s events before the window, fetched once per run. */
        fun olderCountAsync(
            relay: NormalizedRelayUrl,
            role: RelayRole,
            sibling: Boolean = false,
        ): Deferred<Int?> =
            memo(counts, relay to role) {
                val key = relay to role
                if (reuseRecent && sibling) recall(recentCounts, key)?.let { return@memo it.value }
                fetchOlderCount(relay, role).also { if (it != null) remember(recentCounts, key, it) }
            }

        private suspend fun fetchOlderCount(
            relay: NormalizedRelayUrl,
            role: RelayRole,
        ): Int? {
            val filter = RoleExpectations.holdsFilter(role, subject.pubKey, since = null, until = since, limit = null) ?: return null
            return idPermits.withPermit {
                try {
                    withTimeoutOrNull(timeouts.countDeadlineMs) { crawl.count(relay, filter, timeouts.countIdleMs) }?.count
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
            // Every DM-inbox and private-storage id is of a kind a probe could have, so NIP-77 would
            // only hand back ids to download again: page instead.
            val everyIdNeedsLookup = role == RelayRole.DM_INBOX || role == RelayRole.PRIVATE_HOME
            val supportsNegentropy = !everyIdNeedsLookup && info(relay).info?.supported_nips?.contains("77") == true
            if (supportsNegentropy) {
                val filter = RoleExpectations.holdsFilter(role, me, since, limit = null)!!
                val diff =
                    try {
                        withTimeoutOrNull(timeouts.idsDeadlineMs) { crawl.negentropyReconcileIds(relay, filter, emptyList(), idleTimeoutMs = timeouts.idsIdleMs) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.d(TAG) { "NIP-77 on ${relay.url} failed, paging instead: ${e.message}" }
                        null
                    }
                // Past the paging cap, or with too many ids the app can't place, the capped paging path
                // is cheaper and compares like with like.
                if (diff != null && diff.needIds.size <= RoleExpectations.HOLDS_CAP) {
                    // Negentropy hands back ids only. Ids the app knows are judged by their kind; the rest,
                    // and those of a kind a probe could have (whose content decides), are fetched from the
                    // relay, so this path drops the same versioned events and leftover probes the paging
                    // path does. Otherwise one relay's extra ids would enter the union and every sibling
                    // read by paging would look like it misses them.
                    val ids = HashSet<HexKey>()
                    val unknown = ArrayList<HexKey>()
                    diff.needIds.forEach { id ->
                        val kind = subject.knownKindOf(id)
                        when {
                            kind == null -> unknown += id
                            isEphemeral(kind) -> Unit
                            onlyRegular && isVersioned(kind) -> Unit
                            mayBeLeftoverProbe(kind) -> unknown += id
                            else -> ids += id
                        }
                    }
                    val resolved = if (unknown.size <= MAX_UNKNOWN_LOOKUP) resolveUnknownIds(relay, unknown, onlyRegular) else null
                    if (resolved != null) {
                        ids += resolved
                        return IdSet(ids, oldest = null, complete = true, served = true, evidence = Evidence("[\"NEG-OPEN\",\"checkup\"," + filter.toJson() + ",…]", "${diff.needIds.size} ids · ${diff.windows} windows · ${unknown.size} looked up"))
                    }
                    // Too many unknown ids, or the lookup failed: page instead, which judges every event itself.
                }
            }
            val filter = RoleExpectations.holdsFilter(role, me, since)!!
            val ids = HashSet<HexKey>()
            var oldest: Long? = null
            var error: String? = null
            val start = TimeUtils.now()
            val result =
                try {
                    withTimeoutOrNull(timeouts.idsDeadlineMs) {
                        crawl.fetchAllPages(relay, listOf(filter), idleTimeoutMs = timeouts.idsIdleMs) { event ->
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
                    ?: "${ids.size} EVENT · no end within ${timeouts.idsDeadlineMs / 1000} s"
            return IdSet(ids, oldest, complete = end == PagedFetchResult.End.DRAINED, served = served, evidence = Evidence(RelayProbes.reqText(listOf(filter)), received))
        }

        /**
         * The ids among [unknown] that count for a Holds comparison, read back from [relay] to learn
         * their kinds. Null when the relay did not answer, so the caller can fall back to paging.
         */
        private suspend fun resolveUnknownIds(
            relay: NormalizedRelayUrl,
            unknown: List<HexKey>,
            onlyRegular: Boolean,
        ): Set<HexKey>? {
            if (unknown.isEmpty()) return emptySet()
            val kept = HashSet<HexKey>()
            for (chunk in unknown.chunked(ID_LOOKUP_CHUNK)) {
                val result =
                    try {
                        withTimeoutOrNull(timeouts.idsDeadlineMs) {
                            crawl.fetchAllPages(relay, listOf(Filter(ids = chunk)), idleTimeoutMs = timeouts.idsIdleMs) { event ->
                                if ((!onlyRegular || !isVersioned(event.kind)) && !isLeftoverProbe(event)) kept += event.id
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.d(TAG) { "Looking up ${chunk.size} ids on ${relay.url} failed: ${e.message}" }
                        null
                    }
                // Only a drained lookup returned every id asked for; anything less would read as missing events.
                if (result == null || (result.end != PagedFetchResult.End.DRAINED && result.end != PagedFetchResult.End.LIMIT_REACHED)) return null
            }
            return kept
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

    /** How many relays a run checks at a time: [PARALLEL_RELAYS], or fewer where there are not the connections for it. */
    fun relaysAtOnce(): Int = (subject.relaysAtOnce(PARALLEL_RELAYS * CLIENTS_PER_RELAY) / CLIENTS_PER_RELAY).coerceAtLeast(1)

    /**
     * Runs every check [roles] asks of [relay] on [run], calling [emit] each time its phase changes
     * and once more when it is DONE. Returns the finished result.
     */
    suspend fun checkRelay(
        run: Run,
        relay: NormalizedRelayUrl,
        roles: Set<RelayRole>,
        compareEvents: Boolean = true,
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
        // The search list is asked only by search (NIP-50), the way it is used: a search-only relay
        // (search.nos.today) closes every REQ without one.
        val replaceableKinds = roles.filter { it != RelayRole.SEARCH }.flatMap { RoleExpectations.replaceableKinds(it) }.distinct()
        val newest = HashMap<Int, Long>()
        val search = if (RelayRole.SEARCH in roles) RoleExpectations.searchFilter(searchTerm()) else null
        val searched = HashMap<Int, Long>()
        val connectFilters =
            buildList {
                val plain = replaceableKinds.filter { it != KeyPackageEvent.KIND }
                if (plain.isNotEmpty()) add(Filter(kinds = plain, authors = listOf(me), limit = plain.size * 4))
                if (KeyPackageEvent.KIND in replaceableKinds) add(Filter(kinds = listOf(KeyPackageEvent.KIND), authors = listOf(me), limit = 10))
                // A few of the user's events of any kind, for the outbox's "holds anything" read. Only
                // for the outbox: relays that serve some kinds (indexers like purplepag.es) close a REQ
                // with a filter that names none, and that would read as a relay that refused us.
                if (RelayRole.OUTBOX in roles) add(Filter(authors = listOf(me), limit = 5))
                // Lists with nothing of the user's to compare still need one read to see the relay answer.
                if (isEmpty()) add(search ?: Filter(kinds = listOf(MetadataEvent.KIND), authors = listOf(me), limit = 1))
            }
        val connectIsTheSearch = search != null && connectFilters.singleOrNull() === search
        var mine = 0
        val onEvent: (Event) -> Unit = { event ->
            if (event.pubKey == me) {
                mine++
                if (connectIsTheSearch) {
                    searched.keepNewest(event)
                } else if (event.kind in replaceableKinds) {
                    newest.keepNewest(event)
                }
            }
        }
        var read = probeRead(run.crawl, relay, connectFilters, onEvent = onEvent)
        evidence += Evidence(RelayProbes.reqText(connectFilters), read.summary())
        // One silent read is not a dead relay (a blip, a slow handshake): ask once more before calling it offline.
        if (read.reach == RelayReach.TIMEOUT) {
            mine = 0
            read = probeRead(run.crawl, relay, connectFilters, onEvent = onEvent)
            evidence += Evidence(RelayProbes.reqText(connectFilters), read.summary())
        }
        val reach = read.reach
        val connectMs = run.pingOf(relay)
        common += RelayCheck.Connects(reach, connectMs, read.elapsedMs.takeIf { reach == RelayReach.CONNECTED }, RelayCheckClassifier.connectsStatus(reach, connectMs, read.elapsedMs), message = if (read.refused) read.message else null)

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

        // The probes this relay accepted, per role: read back, hidden from strangers, then deleted.
        val accepted = HashMap<RelayRole, Event>()
        val delivered = HashSet<RelayRole>()

        roles.filter { RoleExpectations.strangerWrite(it) != RoleExpectations.StrangerWrite.NONE }.forEach { role ->
            phase(RelayCheckPhase.WRITING_AS_STRANGER)
            perRole.getValue(role) += strangerWrite(run, relay, role, limits?.payment_required, evidence, accepted, delivered)
        }

        if (RelayRole.PRIVATE_HOME in roles) {
            phase(RelayCheckPhase.WRITING)
            perRole.getValue(RelayRole.PRIVATE_HOME) += privateItemRoundTrip(run, relay, evidence, accepted, delivered)
        }

        roles.forEach { role ->
            RoleExpectations.anonymousProbe(role, me)?.let { probe ->
                phase(RelayCheckPhase.READING_ANONYMOUSLY)
                val holdsAny =
                    when (role) {
                        RelayRole.OUTBOX -> mine > 0
                        RelayRole.KEY_PACKAGE -> KeyPackageEvent.KIND in newest
                        else -> role in delivered || run.ids(relay, role).ids.isNotEmpty()
                    }
                val answer = readAsOthers(run, relay, probe)
                evidence += Evidence((if (probe.loggedIn) "logged-in stranger " else "anonymous ") + RelayProbes.reqText(listOf(probe.filter)), answer.summary())
                perRole.getValue(role) +=
                    RelayCheck.Anonymous(
                        shouldRefuse = probe.shouldRefuse,
                        served = answer.served,
                        refusedMessage = if (answer.refused) answer.message else null,
                        status = RelayCheckClassifier.anonymousStatus(probe.shouldRefuse, answer.served, answer.refused, holdsAny, answer.finished, RoleExpectations.mustKeepPrivate(role)),
                        loggedIn = probe.loggedIn,
                    )
                if (RoleExpectations.probesLoggedInStranger(role)) {
                    perRole.getValue(role) += loggedInStrangerRead(run, relay, role, probe.filter, holdsAny, evidence)
                }
            }
        }

        // The user deletes what this relay accepted (NIP-09): the check, and the cleanup.
        roles.filter { RoleExpectations.deletesProbe(it) }.forEach { role ->
            val probe = accepted[role] ?: return@forEach
            deleteProbe(run, relay, probe, evidence)?.let { perRole.getValue(role) += it }
        }

        roles.filter { RoleExpectations.checksOthers(it) }.forEach { role ->
            othersVisible(run, relay, evidence)?.let { perRole.getValue(role) += it }
        }

        roles.filter { RoleExpectations.indexesFollows(it) }.forEach { role ->
            followsLists(run, relay, evidence)?.let { perRole.getValue(role) += it }
        }

        roles.filter { RoleExpectations.searches(it) }.forEach { role ->
            phase(RelayCheckPhase.SEARCHING)
            // A search-only relay already answered the search as its connect read.
            val answered =
                if (search == null || connectIsTheSearch) {
                    true
                } else {
                    val answer = probeRead(run.crawl, relay, listOf(search)) { if (it.pubKey == me) searched.keepNewest(it) }
                    evidence += Evidence(RelayProbes.reqText(listOf(search)), answer.summary())
                    answer.reach == RelayReach.CONNECTED
                }
            val supports = nip11.info?.supported_nips?.contains("50") == true
            perRole.getValue(role) += RelayCheck.Search(supports, searched.isNotEmpty(), RelayCheckClassifier.searchStatus(supports, answered), answered)
        }

        roles.filter { RoleExpectations.samples(it) }.forEach { role ->
            perRole.getValue(role) += sample(run, relay, role, evidence)
        }

        // Bonus kinds in their own REQ: a relay that closes it is still a relay that answered.
        val optional = readOptional(run, relay, roles, evidence)

        // The replaceables, by created_at against the newest the app knows.
        roles.forEach { role ->
            val kinds =
                RoleExpectations
                    .replaceableKinds(role)
                    .mapNotNull { kind -> subject.latestOwn(kind)?.let { kind to RelayCheckClassifier.replaceableStateOf(newest[kind], it.createdAt) } }
                    .toMap()
            // The search list's copies are what its search returns; none without a name to search by.
            val extra =
                when {
                    role != RelayRole.SEARCH -> optionalStates(role, optional)
                    subject.searchName() != null -> optionalStates(role, searched)
                    else -> persistentMapOf()
                }
            if (kinds.isNotEmpty() || extra.isNotEmpty()) perRole.getValue(role).add(0, RelayCheck.Replaceables(kinds.toImmutableMap(), RelayCheckClassifier.replaceablesStatus(kinds), extra))
        }

        // Holds: last, so the role's other relays have had the most time to answer their share.
        val holdsRoles = if (compareEvents) roles.filter { RoleExpectations.holdsFilter(it, me, null) != null } else emptyList()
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
        val kinds =
            previous.roles
                .filter { it != RelayRole.SEARCH }
                .flatMap { RoleExpectations.replaceableKinds(it) }
                .distinct()
        val profileSearch = if (RelayRole.SEARCH in previous.roles && subject.searchName() != null) RoleExpectations.searchFilter(searchTerm()) else null
        if (kinds.isEmpty() && profileSearch == null) return previous
        val newest = HashMap<Int, Long>()
        val searched = HashMap<Int, Long>()
        val summaries = mutableListOf<Evidence>()
        if (kinds.isNotEmpty()) {
            val plain = listOf(Filter(kinds = kinds, authors = listOf(me), limit = kinds.size * 4))
            val read = probeRead(run.crawl, previous.relay, plain) { if (it.pubKey == me && it.kind in kinds) newest.keepNewest(it) }
            if (read.reach != RelayReach.CONNECTED) return previous
            summaries += Evidence(RelayProbes.reqText(plain), read.summary())
        }
        if (profileSearch != null) {
            val search = listOf(profileSearch)
            val read = probeRead(run.crawl, previous.relay, search) { if (it.pubKey == me) searched.keepNewest(it) }
            if (read.reach != RelayReach.CONNECTED) return previous
            summaries += Evidence(RelayProbes.reqText(search), read.summary())
        }
        val perRole =
            previous.perRole.mapValues { (role, roleResult) ->
                val states =
                    RoleExpectations
                        .replaceableKinds(role)
                        .mapNotNull { kind -> subject.latestOwn(kind)?.let { kind to RelayCheckClassifier.replaceableStateOf(newest[kind], it.createdAt) } }
                        .toMap()
                val before = roleResult.checks.firstNotNullOfOrNull { it as? RelayCheck.Replaceables }
                val extra = if (role == RelayRole.SEARCH && profileSearch != null) optionalStates(role, searched) else before?.optional ?: persistentMapOf()
                if (states.isEmpty() && extra == (before?.optional ?: persistentMapOf<Int, ReplaceableState>())) {
                    roleResult
                } else {
                    val replaced = RelayCheck.Replaceables(states.toImmutableMap(), RelayCheckClassifier.replaceablesStatus(states), extra)
                    val checks = roleResult.checks.map { if (it is RelayCheck.Replaceables) replaced else it }
                    val withNew = if (checks.any { it is RelayCheck.Replaceables }) checks else listOf(replaced) + checks
                    RelayRoleResult(role, RelayCheckClassifier.verdictOf(role, previous.common, withNew), withNew.toImmutableList())
                }
            }
        return previous.copy(
            perRole = perRole.toImmutableMap(),
            evidence = (previous.evidence + summaries).toImmutableList(),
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
        val answer = probeWrite(run.crawl, event, setOf(relay))[relay]
        evidence += Evidence(RelayProbes.eventText(event), RelayProbes.okText(answer))
        return writeCheck(asStranger = false, answer, paidRelay)
    }

    /**
     * The stranger's write [role] needs, and for the inbox and DM inbox whether it reached the user:
     * an inbox's mention must arrive on the user's own live subscription, opened before the stranger
     * writes; a DM inbox's gift wrap must be served back by id to the logged-in user. An accepted
     * probe goes in [accepted], a delivered one's role in [delivered].
     */
    private suspend fun strangerWrite(
        run: Run,
        relay: NormalizedRelayUrl,
        role: RelayRole,
        paidRelay: Boolean?,
        evidence: MutableList<Evidence>,
        accepted: MutableMap<RelayRole, Event>,
        delivered: MutableSet<RelayRole>,
    ): List<RelayCheck> {
        val me = subject.pubKey
        val event: Event =
            when (RoleExpectations.strangerWrite(role)) {
                RoleExpectations.StrangerWrite.GIFT_WRAP -> run.strangerGiftWrap()

                // A like of the user's own profile (or another list of theirs), as a stranger's would be.
                else -> run.stranger.sign(StrangerProbes.reaction(me, subject.latestOwn(MetadataEvent.KIND) ?: subject.latestOwn(AdvertisedRelayListEvent.KIND) ?: subject.latestOwn(ContactListEvent.KIND)))
            }
        run.addProbe(event.id)
        val delivery = RoleExpectations.delivery(role)

        if (delivery == RoleExpectations.Delivery.LIVE_MENTION) {
            val filter = RoleExpectations.liveMentionFilter(me, event.createdAt - LIVE_SINCE_SLACK_SECONDS)
            val watch = LiveWatch(event.id)
            val subId = "checkup-" + newSubId()
            try {
                run.crawl.subscribe(subId, mapOf(relay to listOf(filter)), watch)
                var live = withTimeoutOrNull(timeouts.liveReadyMs) { watch.ready.await() } != null && watch.closed == null
                // Closed for a login: the client answers the challenge, then the subscription goes again.
                if (!live && watch.closed?.contains("auth-required") == true) {
                    run.crawl.unsubscribe(subId)
                    delay(timeouts.authSettleMs)
                    watch.reset()
                    run.crawl.subscribe(subId, mapOf(relay to listOf(filter)), watch)
                    live = withTimeoutOrNull(timeouts.liveReadyMs) { watch.ready.await() } != null && watch.closed == null
                }
                val answer = probeWrite(run.strangerClient, event, setOf(relay))[relay]
                evidence += Evidence("stranger " + RelayProbes.eventText(event), RelayProbes.okText(answer))
                val write = writeCheck(asStranger = true, answer, paidRelay)
                if (write.outcome != WriteOutcome.ACCEPTED) return listOf(write)
                accepted[role] = event
                // A subscription that never went live could not have heard the mention: nothing proven.
                if (!live) {
                    evidence += Evidence("live " + RelayProbes.reqText(listOf(filter)), "subscription not live" + (watch.closed?.let { " · CLOSED: $it" } ?: " within ${timeouts.liveReadyMs} ms") + ", delivery not tested")
                    return listOf(write)
                }
                val start = TimeUtils.now()
                val got = withTimeoutOrNull(timeouts.deliveryWaitMs) { watch.arrived.await() } != null
                evidence +=
                    Evidence(
                        "live " + RelayProbes.reqText(listOf(filter)),
                        if (got) "delivered the stranger's ${event.kind} in ${TimeUtils.now() - start} s" else "not delivered within ${timeouts.deliveryWaitMs} ms" + (watch.closed?.let { " · CLOSED: $it" } ?: ""),
                    )
                if (got) delivered += role
                return listOf(write, RelayCheck.Delivered(live = true, delivered = got, status = RelayCheckClassifier.deliveredStatus(got)))
            } finally {
                run.crawl.unsubscribe(subId)
                // The stranger takes back its like: it was a test, not a reaction to keep.
                if (accepted[role] === event) strangerDeletes(run, relay, event, evidence)
            }
        }

        val answer = probeWrite(run.strangerClient, event, setOf(relay))[relay]
        evidence += Evidence("stranger " + RelayProbes.eventText(event), RelayProbes.okText(answer))
        val write = writeCheck(asStranger = true, answer, paidRelay)
        if (write.outcome != WriteOutcome.ACCEPTED) return listOf(write)
        accepted[role] = event
        if (delivery != RoleExpectations.Delivery.GIFT_WRAP_BY_ID) return listOf(write)
        val readBack = readBackById(run, relay, delivery, event, evidence) ?: return listOf(write)
        if (readBack) delivered += role
        return listOf(write, RelayCheck.Delivered(live = false, delivered = readBack, status = RelayCheckClassifier.deliveredStatus(readBack)))
    }

    /** The stranger's NIP-09 deletion of its own [probe] on [relay]: cleanup, logged, never a check. */
    private suspend fun strangerDeletes(
        run: Run,
        relay: NormalizedRelayUrl,
        probe: Event,
        evidence: MutableList<Evidence>,
    ) {
        try {
            val deletion = run.stranger.sign(StrangerProbes.deletionOf(probe))
            val answer = probeWrite(run.strangerClient, deletion, setOf(relay))[relay]
            evidence += Evidence("stranger deletes " + RelayProbes.eventText(deletion), RelayProbes.okText(answer))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "The stranger's deletion of its probe failed", e)
        }
    }

    /** Hears the user's live subscription: [ready] at its EOSE (or CLOSED), [arrived] once [id] comes. */
    private class LiveWatch(
        private val id: HexKey,
    ) : SubscriptionListener {
        @Volatile var ready = CompletableDeferred<Unit>()
        val arrived = CompletableDeferred<Unit>()

        @Volatile var closed: String? = null

        /** Ready to hear a subscription opened again. */
        fun reset() {
            closed = null
            ready = CompletableDeferred()
        }

        override fun onEose(
            relay: NormalizedRelayUrl,
            forFilters: List<Filter>?,
        ) {
            ready.complete(Unit)
        }

        override suspend fun onEvent(
            event: Event,
            isLive: Boolean,
            relay: NormalizedRelayUrl,
            forFilters: List<Filter>?,
        ) {
            if (event.id == id) arrived.complete(Unit)
        }

        override fun onClosed(
            message: String,
            relay: NormalizedRelayUrl,
            forFilters: List<Filter>?,
        ) {
            closed = message
            ready.complete(Unit)
        }

        override fun onCannotConnect(
            relay: NormalizedRelayUrl,
            message: String,
            forFilters: List<Filter>?,
        ) {
            closed = message
            ready.complete(Unit)
        }
    }

    /**
     * Reads [probe] back by id as the logged-in user. True when served, false when the relay
     * answered without it, null when the read never finished (proves nothing).
     */
    private suspend fun readBackById(
        run: Run,
        relay: NormalizedRelayUrl,
        delivery: RoleExpectations.Delivery,
        probe: Event,
        evidence: MutableList<Evidence>,
    ): Boolean? {
        val filter = RoleExpectations.byIdFilter(delivery, subject.pubKey, probe.id)
        var found = false
        var answer = probeRead(run.crawl, relay, listOf(filter)) { if (it.id == probe.id) found = true }
        // A relay that wants a login for this read: ask again once the client has answered it.
        if (!found && answer.authRequired) {
            delay(timeouts.authSettleMs)
            answer = probeRead(run.crawl, relay, listOf(filter)) { if (it.id == probe.id) found = true }
        }
        evidence += Evidence("read back " + RelayProbes.reqText(listOf(filter)), answer.summary())
        // Only an EOSE without it says the relay does not have it; a CLOSED or a dropped socket proves nothing.
        return if (found) {
            true
        } else if (answer.eose) {
            false
        } else {
            null
        }
    }

    /**
     * The private-storage round trip: the user writes [StrangerProbes.privateItem] and reads it
     * back by id, logged in. A relay that takes it but never gives it back is not storing it.
     */
    private suspend fun privateItemRoundTrip(
        run: Run,
        relay: NormalizedRelayUrl,
        evidence: MutableList<Evidence>,
        accepted: MutableMap<RelayRole, Event>,
        delivered: MutableSet<RelayRole>,
    ): List<RelayCheck> {
        val event =
            run.privateItem().getOrElse { e ->
                evidence += Evidence("sign kind ${StrangerProbes.privateItem().kind}", "signer refused: ${e.message ?: e::class.simpleName}")
                return emptyList()
            }
        run.addProbe(event.id)
        val answer = probeWrite(run.crawl, event, setOf(relay))[relay]
        evidence += Evidence(RelayProbes.eventText(event), RelayProbes.okText(answer))
        if (answer?.result?.accepted != true) return emptyList()
        accepted[RelayRole.PRIVATE_HOME] = event
        val readBack = readBackById(run, relay, RoleExpectations.Delivery.PRIVATE_ITEM_BY_ID, event, evidence) ?: return emptyList()
        if (readBack) delivered += RelayRole.PRIVATE_HOME
        return listOf(RelayCheck.Delivered(live = false, delivered = readBack, status = RelayCheckClassifier.deliveredStatus(readBack)))
    }

    /**
     * [probe]'s read as another person: never logged in, or ([AnonymousProbe.loggedIn]) a stranger
     * who logs in when the relay asks, read again once the login settled.
     */
    private suspend fun readAsOthers(
        run: Run,
        relay: NormalizedRelayUrl,
        probe: RoleExpectations.AnonymousProbe,
    ): RelayProbes.ReadAnswer {
        if (!probe.loggedIn) return probeRead(run.anonymous, relay, listOf(probe.filter))
        val answer = probeRead(run.strangerClient, relay, listOf(probe.filter))
        if (answer.served > 0 || !answer.authRequired) return answer
        delay(timeouts.authSettleMs)
        return probeRead(run.strangerClient, relay, listOf(probe.filter))
    }

    /**
     * The privacy probe again, as a stranger logged in with its own key. A relay refusing it with
     * `auth-required:` is asked once more after [RelayProbes.AUTH_SETTLE_MS], by which time the
     * stranger's client has answered the challenge.
     */
    private suspend fun loggedInStrangerRead(
        run: Run,
        relay: NormalizedRelayUrl,
        role: RelayRole,
        filter: Filter,
        holdsAny: Boolean,
        evidence: MutableList<Evidence>,
    ): RelayCheck.LoggedInStranger {
        // The stranger signed the run's gift wrap itself: a relay that serves wraps to their author
        // (as well as to the p-tagged user) rightly hands that one back, so it does not count.
        val strangerKey = run.stranger.pubKey
        var others = 0
        var answer = probeRead(run.strangerClient, relay, listOf(filter)) { if (it.pubKey != strangerKey) others++ }
        if (others == 0 && answer.authRequired) {
            delay(timeouts.authSettleMs)
            others = 0
            answer = probeRead(run.strangerClient, relay, listOf(filter)) { if (it.pubKey != strangerKey) others++ }
        }
        evidence += Evidence("logged-in stranger " + RelayProbes.reqText(listOf(filter)), answer.summary() + " · $others not the stranger's own")
        return RelayCheck.LoggedInStranger(
            served = others,
            refusedMessage = if (answer.refused) answer.message else null,
            status = RelayCheckClassifier.anonymousStatus(shouldRefuse = true, others, answer.refused, holdsAny, answer.finished, RoleExpectations.mustKeepPrivate(role)),
        )
    }

    /**
     * The user's NIP-09 deletion of [probe], then [probe] read by id again. Null when the signer
     * refused or the read never finished. NIP-59 ("Other Considerations"): relays SHOULD delete
     * `kind:1059` events whose p-tag matches the signer of NIP-09 deletions, so the recipient may
     * delete a stranger's gift wrap.
     */
    private suspend fun deleteProbe(
        run: Run,
        relay: NormalizedRelayUrl,
        probe: Event,
        evidence: MutableList<Evidence>,
    ): RelayCheck.Deletion? {
        val deletion =
            run.deletionOf(probe).getOrElse { e ->
                evidence += Evidence("sign kind 5", "signer refused: ${e.message ?: e::class.simpleName}")
                return null
            }
        val answer = probeWrite(run.crawl, deletion, setOf(relay))[relay]
        evidence += Evidence(RelayProbes.eventText(deletion), RelayProbes.okText(answer))
        // No answer, or a login it never got: the relay never judged the deletion, so nothing to rate.
        val outcome = answer?.result?.let { RelayCheckClassifier.writeOutcomeOf(it, null) } ?: WriteOutcome.NO_ANSWER
        if (outcome == WriteOutcome.NO_ANSWER || outcome == WriteOutcome.UNREACHABLE || outcome == WriteOutcome.AUTH_REQUIRED || outcome == WriteOutcome.RATE_LIMITED) return null
        val delivery = if (probe.kind == GiftWrapEvent.KIND) RoleExpectations.Delivery.GIFT_WRAP_BY_ID else RoleExpectations.Delivery.PRIVATE_ITEM_BY_ID
        val stillThere = readBackById(run, relay, delivery, probe, evidence) ?: return null
        return RelayCheck.Deletion(deleted = !stillThere, status = RelayCheckClassifier.deletionStatus(!stillThere))
    }

    /** Other people's events the logged-in user sees here: gift wraps and events tagging the user don't count. */
    private suspend fun othersVisible(
        run: Run,
        relay: NormalizedRelayUrl,
        evidence: MutableList<Evidence>,
    ): RelayCheck.OthersVisible? {
        val me = subject.pubKey
        val filter = RoleExpectations.othersFilter()
        val authors = HashSet<HexKey>()
        var events = 0
        val answer =
            probeRead(run.crawl, relay, listOf(filter)) { event ->
                val wrap = event.kind == GiftWrapEvent.KIND || event.kind == EphemeralGiftWrapEvent.KIND
                // Deletions and ephemerals are housekeeping a relay may pass around, not content it publishes.
                val housekeeping = event.kind == DeletionRequestEvent.KIND || isEphemeral(event.kind)
                val tagsMe = event.tags.any { it.size > 1 && it[0] == "p" && it[1] == me }
                if (event.pubKey != me && !wrap && !housekeeping && !tagsMe) {
                    events++
                    authors += event.pubKey
                }
            }
        evidence += Evidence(RelayProbes.reqText(listOf(filter)), answer.summary() + " · ${authors.size} other authors")
        // Only an EOSE shows there was nothing else to see; a refused or cut-off read shows nothing.
        if (authors.isEmpty() && !answer.eose) return null
        return RelayCheck.OthersVisible(authors.size, events, RelayCheckClassifier.othersStatus(authors.size))
    }

    /** The relay lists of a sample of the user's follows, compared with the newest the app knows. Null with no follows. */
    private suspend fun followsLists(
        run: Run,
        relay: NormalizedRelayUrl,
        evidence: MutableList<Evidence>,
    ): RelayCheck.FollowsLists? {
        val follows = run.follows()
        if (follows.sample.isEmpty()) return null
        val wanted = follows.sample.toHashSet()
        val newest = HashMap<HexKey, Long>()
        val filter = RoleExpectations.followsListsFilter(follows.sample)
        val answer =
            probeRead(run.crawl, relay, listOf(filter)) { event ->
                if (event.kind == AdvertisedRelayListEvent.KIND && event.pubKey in wanted) newest[event.pubKey] = maxOf(newest[event.pubKey] ?: 0, event.createdAt)
            }
        if (!answer.eose && newest.isEmpty()) return null
        // Rated only on follows known to have a list: the app's copy, or this relay's. A follow who
        // never published one is not the indexer's fault.
        val withList = follows.sample.count { it in follows.knownListAt || it in newest }
        val stale = newest.count { (pk, at) -> follows.knownListAt[pk]?.let { at < it } == true }
        evidence += Evidence(RelayProbes.reqText(listOf(filter)), answer.summary() + " · ${newest.size} of $withList follows' lists, $stale outdated")
        if (withList < RoleExpectations.FOLLOWS_MIN_RATED) return null
        val current = newest.size - stale
        return RelayCheck.FollowsLists(withList, newest.size, stale, RelayCheckClassifier.followsListsStatus(current, withList))
    }

    /**
     * The sample read: for a proxy, recent posts of the user's follows, which is what the app asks
     * it for; for relay feeds (or a user who follows no one), a few recent events of anyone.
     */
    private suspend fun sample(
        run: Run,
        relay: NormalizedRelayUrl,
        role: RelayRole,
        evidence: MutableList<Evidence>,
    ): RelayCheck.Sample {
        val follows = if (RoleExpectations.samplesFollows(role)) run.follows().sample else emptyList()
        if (follows.isEmpty()) {
            val filter = RoleExpectations.sampleFilter()
            val answer = probeRead(run.crawl, relay, listOf(filter))
            evidence += Evidence(RelayProbes.reqText(listOf(filter)), answer.summary())
            return RelayCheck.Sample(answer.served, RelayCheckClassifier.sampleStatus(answer.served))
        }
        val wanted = follows.toHashSet()
        val filter = RoleExpectations.followsPostsFilter(follows, TimeUtils.now() - RoleExpectations.PROXY_SINCE_SECONDS)
        val authors = HashSet<HexKey>()
        var events = 0
        val answer =
            probeRead(run.crawl, relay, listOf(filter)) { event ->
                if (event.pubKey in wanted) {
                    events++
                    authors += event.pubKey
                }
            }
        evidence += Evidence(RelayProbes.reqText(listOf(filter)), answer.summary() + " · ${authors.size} of ${follows.size} follows")
        return RelayCheck.Sample(events, RelayCheckClassifier.sampleStatus(events), authors = authors.size, fromFollows = true)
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

    /** The newest copy [relay] holds of each of [roles]' optional kinds, by kind. */
    private suspend fun readOptional(
        run: Run,
        relay: NormalizedRelayUrl,
        roles: Collection<RelayRole>,
        evidence: MutableList<Evidence>,
    ): Map<Int, Long> {
        // The search list's bonus is read by search, with the profile search.
        val kinds =
            roles
                .filter { it != RelayRole.SEARCH }
                .flatMap { RoleExpectations.optionalKinds(it) }
                .distinct()
                .filter { subject.latestOwn(it) != null }
        if (kinds.isEmpty()) return emptyMap()
        val me = subject.pubKey
        val found = HashMap<Int, Long>()
        val filters = listOf(Filter(kinds = kinds, authors = listOf(me), limit = kinds.size * 4))
        val answer = probeRead(run.crawl, relay, filters) { if (it.pubKey == me && it.kind in kinds) found.keepNewest(it) }
        evidence += Evidence(RelayProbes.reqText(filters), answer.summary())
        return found
    }

    private fun optionalStates(
        role: RelayRole,
        optional: Map<Int, Long>,
    ): ImmutableMap<Int, ReplaceableState> =
        RoleExpectations
            .optionalKinds(role)
            .mapNotNull { kind -> subject.latestOwn(kind)?.let { kind to RelayCheckClassifier.replaceableStateOf(optional[kind], it.createdAt) } }
            .toMap()
            .toImmutableMap()

    /** Any search shows whether the relay searches; the user's name also shows whether it finds them. */
    private fun searchTerm(): String = subject.searchName()?.trim()?.takeIf { it.isNotEmpty() } ?: RoleExpectations.FALLBACK_SEARCH_TERM

    private fun HashMap<Int, Long>.keepNewest(event: Event) {
        this[event.kind] = maxOf(this[event.kind] ?: 0, event.createdAt)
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
        // The relay under test first, so its own ids are always read fresh.
        val own = run.ids(relay, role)
        evidence += own.evidence
        val references = siblings.map { run.idsAsync(it, role, sibling = true) }.awaitAll().filter { it.served }
        val probes = run.probes()
        val ownIds = own.ids - probes
        // One relay: nothing to compare with but what the app itself holds.
        val others = if (references.isEmpty()) run.ownCopyAsync(role).await() else run.roleUnionAsync(role).await()
        // |others ∪ ownIds| without the probes, counted instead of copying the union per relay.
        var inWindow = ownIds.size
        others.forEach { if (it !in probes && it !in ownIds) inWindow++ }
        val exact =
            RelayCheck.Holds(
                found = ownIds.size,
                expected = inWindow,
                exact = own.complete && references.all { it.complete },
                oldestFound = own.oldest,
                status =
                    when {
                        !own.served -> CheckStatus.WARN
                        !RoleExpectations.mustHoldWhatOthersHold(role) -> CheckStatus.GOOD
                        else -> RelayCheckClassifier.holdsStatus(ownIds.size, inWindow)
                    },
            )
        if (!RoleExpectations.estimatesHistory(role)) return listOf(exact)

        val ownCount = run.olderCountAsync(relay, role).await() ?: return listOf(exact)
        val siblingCounts = siblings.map { run.olderCountAsync(it, role, sibling = true) }.awaitAll().filterNotNull()
        if (siblingCounts.isEmpty()) return listOf(exact)
        val expected = maxOf(ownCount, siblingCounts.max())
        evidence += Evidence("[\"COUNT\",\"checkup\",…until ${TimeUtils.now() - RoleExpectations.HOLDS_WINDOW_SECONDS}]", "$ownCount here; up to $expected on the role's other relays")
        return listOf(exact, RelayCheck.Holds(ownCount, expected, exact = false, oldestFound = null, status = RelayCheckClassifier.holdsStatus(ownCount, expected), olderHistory = true))
    }

    companion object {
        private const val TAG = "RelayCheckupEngine"

        /** Relays checked at once (the assistant's relay test used the same). */
        const val PARALLEL_RELAYS = 12

        /** The most clients one relay is read through: the user's, one that never logs in, and a stranger's. */
        private const val CLIENTS_PER_RELAY = 3

        /** At most this many relays in one Checkup run; the rest are NOT_TESTED (plan §4, "Cost"). */
        const val MAX_RELAYS = 30

        private const val ID_LOOKUP_CHUNK = 500
        private const val OWN_PROBE_MAX_AGE_SECONDS = 45L

        /** The run's shared probes (the stranger's gift wrap, the private item) are signed again past this age; they expire at 10 minutes. */
        private const val SHARED_PROBE_MAX_AGE_SECONDS = 300L

        /** The inbox's live subscription starts this long before the mention, so a clock a little behind still matches. */
        private const val LIVE_SINCE_SLACK_SECONDS = 5L

        /** More unknown NIP-77 ids than this and the Holds check pages instead of looking them up. */
        private const val MAX_UNKNOWN_LOOKUP = 500

        /** How long a run's sibling answers serve a later Finder test, Move check or recheck. */
        const val RECENT_TTL_SECONDS = 600L
        private const val RECENT_MAX_ENTRIES = 128

        /**
         * A probe of an earlier run, left by a relay that ignores NIP-40 and NIP-09: an empty kind
         * 1059 or an expiring like (the stranger's), the private-storage probe, or the deletion of one.
         */
        fun isLeftoverProbe(event: Event) = isEphemeral(event.kind) || (event.kind == GiftWrapEvent.KIND && event.content.isEmpty()) || StrangerProbes.isPrivateItemProbe(event) || StrangerProbes.isCleanupOrLikeProbe(event)

        /**
         * Ephemeral kinds (the write and mention probes among them) are never stored by a relay that
         * follows NIP-01, so they never count for Holds: one relay that keeps them would make every
         * sibling look like it misses them.
         */
        fun isEphemeral(kind: Int) = kind in 20000..29999

        /**
         * A kind [isLeftoverProbe] can match: only the event itself tells a probe from a real one.
         * Likes are left out: looking up every reaction a popular user got would cost more than the
         * rare leftover is worth, and the app never keeps an expired one.
         */
        fun mayBeLeftoverProbe(kind: Int) = kind == GiftWrapEvent.KIND || kind == AppSpecificDataEvent.KIND || kind == DeletionRequestEvent.KIND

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
