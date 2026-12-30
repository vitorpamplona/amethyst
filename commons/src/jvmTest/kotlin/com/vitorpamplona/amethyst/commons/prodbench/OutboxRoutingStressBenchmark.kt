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
package com.vitorpamplona.amethyst.commons.prodbench

import com.sun.management.OperatingSystemMXBean
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.nip02FollowLists.declaringRelay
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.OutboxRelayLoader
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.allFollows.AllFollowsByOutboxTopNavFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.allFollows.AllFollowsTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.CursorPlanner
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.RelayCursors
import com.vitorpamplona.amethyst.commons.relayClient.home.nip65Follows.homeFeedFilters
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.attributedTo
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderAccount
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderQueryState
import com.vitorpamplona.amethyst.commons.relayClient.user.pickRelaysToLoadUsers
import com.vitorpamplona.amethyst.commons.relayClient.user.watchers.UserReportsSubAssembler
import com.vitorpamplona.amethyst.commons.relayClient.user.watchers.UserWatcherSubAssembler
import com.vitorpamplona.amethyst.commons.relays.EOSEAccountFast
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.RelayOfflineTracker
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.groupByRelay
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ServiceProviderTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.lang.management.ManagementFactory
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.test.Test

/**
 * What a heavy account pays to route by the outbox model: 3,000 follows over 800 relays, their
 * relay lists arriving a few at a time, three accounts, and 300 users on screen.
 *
 * Opt-in, offline and deterministic; prints numbers and asserts nothing about time:
 *
 * ```
 * OUTBOX_STRESS_BENCH=full ./gradlew :commons:jvmTest --tests "*OutboxRoutingStressBenchmark*" --rerun
 * ```
 */
class OutboxRoutingStressBenchmark {
    private val enabled = System.getenv("OUTBOX_STRESS_BENCH") == "full"
    private val random = Random(7)
    private val relays = (0 until 800).map { NormalizedRelayUrl("wss://relay$it.bench.example.com/") }
    private val authors = (0 until 3_000).map { hex(1, it) }

    private fun hex(
        prefix: Int,
        i: Int,
    ) = (prefix * 7_919 + i).toString(16).padStart(8, '0') + i.toString(16).padStart(56, '0')

    /** A few relays carry most users, and most carry a handful, as on the network. */
    private fun someRelays(count: Int) = (0 until count).map { relays[(relays.size * Math.pow(random.nextDouble(), 3.0)).toInt()] }.distinct()

    private fun relayList(author: HexKey) =
        AdvertisedRelayListEvent(
            hex(2, random.nextInt(1 shl 24)),
            author,
            1_700_000_000L,
            someRelays(5).map { arrayOf("r", it.url) }.toTypedArray(),
            "",
            "f".repeat(128),
        )

    // The cache lets go of a user nobody holds, and of their relay list with them. An account holds
    // its follows; without this a run measures as many lists as the collector left.
    private var held = emptyList<User>()

    private fun cacheWith(lists: Int): EventCache {
        val cache = EventCache()
        held = authors.map { cache.getOrCreateUser(it) }
        authors.forEachIndexed { i, author ->
            someRelays(5).forEach { cache.relayHints.addKey(author, it) }
            if (i < lists) cache.justConsumeMyOwnEvent(relayList(author))
        }
        return cache
    }

    /** The lists still in [cache]: printed, so a run that lost some shows it. */
    private fun lists(cache: EventCache) = authors.count { cache.getOrCreateUser(it).authorRelayList() != null }

    private fun cpuNanos() = (ManagementFactory.getOperatingSystemMXBean() as OperatingSystemMXBean).processCpuTime

    /** Keeps what a measured body returns, so the JIT can't drop the work. */
    @Volatile
    private var kept: Any? = null

    private fun median(
        name: String,
        repeats: Int = 15,
        body: () -> Any?,
    ) {
        repeat(repeats) { kept = body() }
        val samples =
            (0 until repeats).map {
                val start = System.nanoTime()
                kept = body()
                (System.nanoTime() - start) / 1e6
            }
        println("OutboxRoutingStress | $name | %.2f ms".format(samples.sorted()[repeats / 2]))
    }

    /** 1,500 relay lists arrive over ~2 s while something follows the map they build. */
    private fun trickle(
        name: String,
        collect: suspend (EventCache, () -> Unit) -> Unit,
    ) {
        repeat(3) { round ->
            val cache = cacheWith(1_500)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val rebuilds = AtomicInteger()
            runBlocking {
                scope.launch { collect(cache) { rebuilds.incrementAndGet() } }
                delay(1_000)
                rebuilds.set(0)
                val events = authors.drop(1_500).map(::relayList)
                val before = cpuNanos()
                events.forEachIndexed { i, event ->
                    cache.justConsumeMyOwnEvent(event)
                    if (i % 3 == 0) delay(4)
                }
                delay(600)
                println("OutboxRoutingStress | $name round $round | ${(cpuNanos() - before) / 1_000_000} ms process CPU, ${rebuilds.get()} emissions, ${lists(cache)} lists")
            }
            scope.cancel()
        }
    }

    @Test
    fun relayListsArriving() {
        if (!enabled) return
        trickle("no map") { _, _ -> }
        trickle("outbox map") { cache, count -> OutboxRelayLoader().toAuthorsPerRelayFlow(authors.toSet(), cache) { it }.collect { count() } }
    }

    @Test
    fun usersWithNoRelayList() {
        if (!enabled) return
        val cache = cacheWith(0)
        val users = authors.mapTo(mutableSetOf()) { cache.getOrCreateUser(it) }
        val tried = EOSEAccountFast<User>(4_000)
        users.forEach { user -> someRelays(8).forEach { tried.newEose(user, it, 1L) } }
        val index = relays.subList(0, 6).toSet()
        val home = relays.subList(6, 12).toSet()
        val search = relays.subList(12, 16).toSet()
        val offline = relays.subList(500, 700).toSet()
        val some = users.take(1_000).toSet()
        median("hints of 1000 users") { some.sumOf { cache.relayHints.hintsForKey(it.pubkeyHex).size } }
        median("pick relays for 1000 users") {
            pickRelaysToLoadUsers(some, cache.relayHints, index, home, search, relays.subList(0, 300).toSet(), relays.subList(0, 400).toSet(), offline, tried)
        }
    }

    @Test
    fun usersOnScreen() {
        if (!enabled) return
        val cache = cacheWith(3_000)
        val follows = OutboxRelayLoader().authorsPerRelaySnapshot(authors.toSet(), cache) { it }
        val accounts = (0 until 3).map { BenchAccount(hex(5, it), follows, relays.subList(0, 6).toSet()) }
        val shown = (0 until 300).map { cache.getOrCreateUser(authors[it * 7]) }
        val keys = shown.flatMap { user -> accounts.map { UserFinderQueryState(user, it) } }
        val client = EmptyNostrClient()

        val reports = UserReportsSubAssembler(client, cache) { keys.toSet() }
        median("reports filters, 300 users, 1 account, nothing answered") { reports.updateFilter(keys.filter { it.account === accounts[0] }, null) }
        median("reports filters, 300 users, 3 accounts, nothing answered") { reports.updateFilter(keys, null) }
        shown.forEachIndexed { i, user -> if (i % 10 != 0) follows.keys.forEach { user.reports().latestEOSEs.newEose(it, 1_000L + i) } }
        median("reports filters, 300 users, 3 accounts, 270 answered everywhere") { reports.updateFilter(keys, null) }
        reports.destroy()

        val watcher = UserWatcherSubAssembler(client, cache, RelayOfflineTracker(client)) { keys.toSet() }
        median("user watcher pass, 300 users") { watcher.updateSubscriptions(keys.toSet()) }
        watcher.destroy()
    }

    /** What the relay screen pays when it opens, for the follows that name one relay. */
    @Test
    fun followsOnOneRelay() {
        if (!enabled) return
        val cache = cacheWith(3_000)
        val users = authors.map { cache.getOrCreateUser(it) }
        median("follows declaring one relay") { users.declaringRelay(relays[3]).size }
    }

    @Test
    fun homeFeed() {
        if (!enabled) return
        val cache = cacheWith(3_000)
        val hashtags = (0 until 60).mapTo(mutableSetOf()) { "tag$it" }
        val filter = AllFollowsByOutboxTopNavFilter(authors.toSet(), hashtags, setOf("u4pruyd"), null, MutableStateFlow(emptySet()), MutableStateFlow(emptySet()))
        median("outbox map, snapshot") { OutboxRelayLoader().authorsPerRelaySnapshot(authors.toSet(), cache) { it } }
        median("all-follows set, snapshot") { filter.startValue(cache) }
        val set: AllFollowsTopNavPerRelayFilterSet = runBlocking { filter.toPerRelayFlow(cache).first() }
        median("home filters") { homeFeedFilters(set, null, 100L, 100L) }
        val built = homeFeedFilters(set, null, 100L, 100L)
        println("OutboxRoutingStress | home | ${set.set.size} relays, ${built.size} filters, ${lists(cache)} lists")
        val cursors = listOf(RelayCursors(), RelayCursors())
        CursorPlanner.window(built, cursors)
        median("home window, nothing answered") { CursorPlanner.window(built, cursors) }
        built.groupByRelay().forEach { (relay, sent) -> CursorPlanner.record(cursors, relay, sent, 5_000L) }
        median("home window, all answered") { CursorPlanner.window(built, cursors) }
        median("home attribution and grouping") { built.attributedTo(authors[0]).groupByRelay() }
    }

    private class BenchAccount(
        override val userFinderPubkeyHex: HexKey,
        private val follows: Map<NormalizedRelayUrl, Set<HexKey>>,
        private val index: Set<NormalizedRelayUrl>,
    ) : UserFinderAccount {
        override fun indexRelays() = index

        override fun outboxHomeRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun searchRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun searchOnlyRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun followPlusAllMineWithSearchRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun commonRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun cardHomeRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun trustProvider(): ServiceProviderTag? = null

        override fun followerCountProvider(): ServiceProviderTag? = null

        override fun declaredFollowsByOutboxRelay() = follows
    }
}
