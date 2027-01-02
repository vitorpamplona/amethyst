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

import com.vitorpamplona.amethyst.commons.feeds.AdditiveFeedFilter
import com.vitorpamplona.amethyst.commons.feeds.Card
import com.vitorpamplona.amethyst.commons.feeds.CardFeedState
import com.vitorpamplona.amethyst.commons.feeds.NewestFirstFeed
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.InMemoryGeohashIdentityStore
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.amethyst.commons.notifications.CardFeedContentState
import com.vitorpamplona.amethyst.commons.notifications.MultiSetCard
import com.vitorpamplona.amethyst.commons.notifications.dal.NotificationFeedFilter
import com.vitorpamplona.amethyst.commons.relayClient.assemblers.CashuMintDirectoryFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.nip47WalletConnect.NWCPaymentFilterAssembler
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeeds
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip03Timestamp.EmptyOtsResolverBuilder
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpResponse
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpTransport
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.time.measureTimedValue

/**
 * How long a reaction takes to go from the cache to the notifications feed, and how long the
 * reactions to one post, received one by one, take to become one card. It runs the app's whole
 * path: [LocalCache], its 1 s bundle, [AccountFeeds] and the feed's own 1 s bundle.
 *
 * Opt-in like every `*Benchmark`: `./gradlew :commons:jvmTest --tests "*NotificationGroupingLatencyBenchmark"`.
 * Prints milliseconds; asserts nothing about time.
 */
class NotificationGroupingLatencyBenchmark {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val sig = "0".repeat(128)
    private val keys = KeyPair()
    private val me = keys.pubKey.toHexKey()

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun newId() = "%08x".format(0x7a7a) + "%056x".format(nextId.getAndIncrement())

    private fun pubkey(i: Int) = "%064x".format(i + 1_000)

    private fun post(
        author: String,
        createdAt: Long = TimeUtils.now(),
    ) = TextNoteEvent(newId(), author, createdAt, emptyArray(), "post", sig).also { LocalCache.justConsume(it, null, true) }

    private fun react(
        post: TextNoteEvent,
        author: Int,
        createdAt: Long = TimeUtils.now(),
    ) = ReactionEvent(newId(), pubkey(author), createdAt, arrayOf(arrayOf("e", post.id), arrayOf("p", me)), "+", sig).also { LocalCache.justConsume(it, null, true) }

    private fun cards(feed: CardFeedContentState): List<Card> = feed.visibleNotes()

    private fun cardsOf(
        feed: CardFeedContentState,
        post: TextNoteEvent,
    ) = cards(feed).filterIsInstance<MultiSetCard>().filter { it.note.idHex == post.id }

    /** Waits for [done], up to [timeoutMs]; the milliseconds it took, or null. */
    private suspend fun timeUntil(
        timeoutMs: Long,
        done: () -> Boolean,
    ): Long? {
        val start = System.nanoTime()
        while (!done()) {
            if ((System.nanoTime() - start) / 1_000_000 > timeoutMs) return null
            delay(2)
        }
        return (System.nanoTime() - start) / 1_000_000
    }

    private suspend fun trickle(
        name: String,
        feed: CardFeedContentState,
        count: Int,
        everyMs: Long,
    ) {
        val post = post(me)
        delay(2_500)
        val sentAt = LinkedHashMap<String, Long>()
        val shownAt = ConcurrentHashMap<String, Long>()
        val watcher =
            scope.launch {
                while (isActive) {
                    val now = System.nanoTime()
                    cardsOf(feed, post).forEach { card -> card.likeEvents.forEach { shownAt.putIfAbsent(it.idHex, now) } }
                    delay(2)
                }
            }
        repeat(count) { i ->
            val at = System.nanoTime()
            sentAt[react(post, i).id] = at
            delay(everyMs)
        }
        timeUntil(5_000) { shownAt.size == count }
        val waits = sentAt.mapNotNull { (id, at) -> shownAt[id]?.let { (it - at) / 1_000_000 } }.sorted()
        val cardsWhenShown = cardsOf(feed, post).map { it.likeEvents.size }
        val grouped = timeUntil(5_000) { cardsOf(feed, post).size == 1 }
        watcher.cancel()
        println("GroupingLatency $name: shown ${waits.size}/$count, wait ms min ${waits.firstOrNull()} median ${waits.getOrNull(waits.size / 2)} max ${waits.lastOrNull()}")
        println("GroupingLatency $name: likes per card once all are shown: $cardsWhenShown; one card after ${grouped ?: "never (5 s)"} ms")

        feed.rebuildAndSendToTop()
        val refreshed = timeUntil(5_000) { cardsOf(feed, post).size == 1 }
        println("GroupingLatency $name: one card ${refreshed ?: "never (5 s)"} ms after a manual refresh: ${cardsOf(feed, post).map { it.likeEvents.size }}")
    }

    private fun likesShown(
        feed: CardFeedContentState,
        post: TextNoteEvent,
    ) = cardsOf(feed, post).sumOf { it.likeEvents.size }

    /** Two reactions signed in the same second that arrive in different bundles. */
    private suspend fun sameSecondInTwoBundles(feed: CardFeedContentState) {
        val post = post(me)
        delay(2_500)
        val second = TimeUtils.now()
        react(post, 1, second)
        timeUntil(5_000) { likesShown(feed, post) == 1 }
        delay(2_500)
        react(post, 2, second)
        val both = timeUntil(5_000) { likesShown(feed, post) == 2 }
        println("GroupingLatency same second, two bundles: second like shown after ${both ?: "never (5 s)"} ms")
        feed.rebuildAndSendToTop()
        val refreshed = timeUntil(5_000) { likesShown(feed, post) == 2 }
        println("GroupingLatency same second, two bundles: shown ${refreshed ?: "never (5 s)"} ms after a manual refresh")
    }

    /** A refresh, a new reaction, and a second refresh before the first one's 1 s pause is over. */
    private suspend fun refreshTwiceWithinASecond(feed: CardFeedContentState) {
        val post = post(me)
        delay(2_500)
        react(post, 1, TimeUtils.now() - 5)
        timeUntil(5_000) { likesShown(feed, post) == 1 }
        delay(2_500)
        feed.rebuildAndSendToTop()
        delay(200)
        react(post, 2)
        timeUntil(5_000) { likesShown(feed, post) == 2 }
        println("GroupingLatency refresh twice: likes per card before the second refresh ${cardsOf(feed, post).map { it.likeEvents.size }}")
        feed.rebuildAndSendToTop()
        val grouped = timeUntil(5_000) { cardsOf(feed, post).size == 1 }
        println("GroupingLatency refresh twice: one card ${grouped ?: "never (5 s)"} ms after the second refresh")
    }

    @Test
    fun reactionsReceivedOneByOne() =
        runBlocking {
            val account = account()
            // Everyone: these strangers must not be filtered out.
            account.settings.changeDefaultNotificationFollowList(TopFilter.Global)
            val lease = AccountFeeds.lease(account, emptyFlow())
            val feed = lease.states.notifications
            timeUntil(10_000) { feed.feedContent.value !is CardFeedState.Loading }
            // Warms the path up.
            post(me).let { warm -> repeat(200) { react(warm, it) } }
            delay(3_000)

            trickle("quiet cache, 1 reaction", feed, count = 1, everyMs = 0)
            trickle("quiet cache, 10 reactions 300 ms apart", feed, count = 10, everyMs = 300)

            sameSecondInTwoBundles(feed)
            refreshTwiceWithinASecond(feed)

            // A busy feed: other people's posts arrive all along, as they do with the app open.
            val traffic =
                scope.launch {
                    while (isActive) {
                        post(pubkey(5_000))
                        delay(20)
                    }
                }
            trickle("busy cache, 10 reactions 300 ms apart", feed, count = 10, everyMs = 300)
            trickle("busy cache, 10 reactions 1.3 s apart", feed, count = 10, everyMs = 1_300)
            traffic.cancel()
            lease.release()
        }

    /** The merge a press runs on an account with 38k notifications in memory, stage by stage. */
    @Test
    fun mergingABigAccount() =
        runBlocking {
            val account = account()
            // Everyone: these strangers must not be filtered out.
            account.settings.changeDefaultNotificationFollowList(TopFilter.Global)
            // First, so its candidates hold the notes: the cache holds them weakly.
            val lease = AccountFeeds.lease(account, emptyFlow())
            val feed = lease.states.notifications
            timeUntil(10_000) { feed.feedContent.value !is CardFeedState.Loading }
            val now = TimeUtils.now()
            val posts = (0 until 500).map { post(me, now - 100L * 86_400) }
            // 90 days, newest first, as the relays page them in.
            val at = { i: Int -> now - 90L * 86_400 * i / 30_000 }
            repeat(30_000) { react(posts[it * 7 % 500], it % 3_000, at(it)) }
            repeat(3_000) {
                val post = posts[it * 11 % 500]
                LocalCache.justConsume(RepostEvent(newId(), pubkey(it % 3_000), at(it * 10), arrayOf(arrayOf("e", post.id), arrayOf("p", me)), "", sig), null, true)
            }
            repeat(5_000) {
                val post = posts[it * 13 % 500]
                val text = "a reply with some text, #nostr and https://example.com/$it.jpg for nostr:${keys.pubKey.toNpub()}"
                LocalCache.justConsume(TextNoteEvent(newId(), pubkey(it % 3_000), at(it * 6), arrayOf(arrayOf("e", post.id, "", "root"), arrayOf("p", me)), text, sig), null, true)
            }
            timeUntil(20_000) { feed.feedContent.value is CardFeedState.Loaded }
            delay(3_000)

            fun stage(
                name: String,
                run: () -> Int,
            ) {
                val times = (0 until 40).map { measureTimedValue { run() }.duration.inWholeMicroseconds / 1_000.0 }
                println("GroupingLatency big $name: first %.1f ms, median of last 20 %.1f ms, %d out".format(times[0], times.takeLast(20).sorted()[10], run()))
            }
            val filter = feed.localFilter
            val notes = filter.feed()
            stage("newest first, 1000 notes") {
                (filter as NewestFirstFeed)
                    .newestFirst()!!
                    .dated
                    .take(1_000)
                    .count()
            }
            stage("filter.feed()") { filter.feed().size }
            // A strict list never fills the screen, so the walk checks every candidate.
            val strict = NotificationFeedFilter(account, TopFilter.AllFollows, lease.states.notificationCandidates)
            stage("newest first, a list that shows none") { strict.newestFirst()!!.dated.count() }
            // What Curated and the follow lists check on top of Everyone.
            stage("tagsAnEventByUser") { notes.count { NotificationFeedFilter.tagsAnEventByUser(it, me) } }
            stage("filter.sort") { filter.let { it as AdditiveFeedFilter<Note> }.sort(notes.toSet()).size }
            stage("notes.toSet()") { notes.toSet().size }
            stage("buildAllCards") { feed.buildAllCards(notes).size }

            val presses =
                (0 until 20).map {
                    val before = feed.scrollToTop.value
                    feed.sentToTop()
                    val start = System.nanoTime()
                    feed.rebuildAndSendToTop()
                    while (feed.scrollToTop.value == before) delay(1)
                    (System.nanoTime() - start) / 1_000_000
                }
            println("GroupingLatency big press to merged, 20 back to back: $presses ms")
            lease.release()
        }

    /** A press on an account with one popular post: each of its likes, boosts and zaps points at it. */
    @Test
    fun mergingAViralPost() =
        runBlocking {
            val account = account()
            account.settings.changeDefaultNotificationFollowList(TopFilter.Global)
            val lease = AccountFeeds.lease(account, emptyFlow())
            val feed = lease.states.notifications
            timeUntil(10_000) { feed.feedContent.value !is CardFeedState.Loading }

            val now = TimeUtils.now()
            val post = post(me, now - 100L * 86_400)
            var likes = 0
            for (total in listOf(1_000, 5_000, 10_000, 20_000)) {
                while (likes < total) react(post, likes, now - likes++)
                delay(3_000)
                val times = (0 until 5).map { measureTimedValue { feed.localFilter.feed() } }
                println("GroupingLatency viral post, $total likes: filter.feed() ${times.map { it.duration.inWholeMilliseconds }} ms, ${times.last().value.size} out")
                val walks = (0 until 5).map { measureTimedValue { (feed.localFilter as NewestFirstFeed).newestFirst()!!.dated.count() } }
                println("GroupingLatency viral post, $total likes: newest first, all read ${walks.map { it.duration.inWholeMilliseconds }} ms, ${walks.last().value} out")
            }
            lease.release()
        }

    private companion object {
        // Shared by the tests: they share LocalCache, which ignores an id it already has.
        val nextId = AtomicInteger(1)
    }

    private object NoMint : MintHttpTransport {
        override suspend fun get(url: String): MintHttpResponse = error("no mint: $url")

        override suspend fun postJson(
            url: String,
            json: String,
        ): MintHttpResponse = error("no mint: $url")
    }

    private fun account(): Account {
        val client = EmptyNostrClient()
        return Account(
            settings = AccountSettings(keyPair = keys),
            signer = NostrSignerInternal(keys),
            geolocationFlow = { MutableStateFlow<LocationResult>(LocationResult.Loading) },
            nwcFilterAssembler = { NWCPaymentFilterAssembler(client) },
            cashuMintDirectoryFilterAssembler = { CashuMintDirectoryFilterAssembler(client) },
            cashuMintTransport = NoMint,
            otsResolverBuilder = { EmptyOtsResolverBuilder.build() },
            cache = LocalCache,
            client = client,
            scope = scope,
            appVersion = "test",
            encryptionKeyCache = EncryptionKeyCache(),
            saveSettings = {},
            marmotNotifier = { MarmotGroupNotifier.None },
            nip46Consent = Nip46ConsentPrompter.Unanswered,
            geohashIdentityStore = InMemoryGeohashIdentityStore(),
        )
    }
}
