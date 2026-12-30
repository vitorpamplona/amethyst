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

import com.vitorpamplona.amethyst.commons.chats.publicChannels.relayGroup.newestTimelineNote
import com.vitorpamplona.amethyst.commons.chats.rooms.dal.ChatroomListKnownFeedFilter
import com.vitorpamplona.amethyst.commons.feeds.AdditiveFeedFilter
import com.vitorpamplona.amethyst.commons.feeds.DefaultFeedMergeOrder
import com.vitorpamplona.amethyst.commons.feeds.sortedByDefaultFeedOrder
import com.vitorpamplona.amethyst.commons.home.dal.HomeLiveFilter
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.InMemoryGeohashIdentityStore
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.StubCache
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.UserContext
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.concord.ConcordCommunitySession
import com.vitorpamplona.amethyst.commons.model.concord.ConcordSessionManager
import com.vitorpamplona.amethyst.commons.model.emphChat.EphemeralChatChannel
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupChannel
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.model.privateChats.Chatroom
import com.vitorpamplona.amethyst.commons.notifications.CardFeedContentState
import com.vitorpamplona.amethyst.commons.notifications.NotificationSummaryState
import com.vitorpamplona.amethyst.commons.relayClient.assemblers.CashuMintDirectoryFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.nip47WalletConnect.NWCPaymentFilterAssembler
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.amethyst.commons.viewmodels.thread.ThreadFeedFilter
import com.vitorpamplona.marmot.client.InMemoryMlsGroupStateStore
import com.vitorpamplona.quartz.concord.cord02Community.ConcordChannel
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityListEntry
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityState
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChannelId
import com.vitorpamplona.quartz.experimental.ephemChat.chat.RoomId
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip03Timestamp.EmptyOtsResolverBuilder
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpResponse
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpTransport
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import java.lang.management.ManagementFactory
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import com.sun.management.ThreadMXBean as AllocatingThreadMXBean

/**
 * The feed recomputations an event bundle (about one a second) used to pay for:
 *
 * - an additive feed merging a bundle of 20 into its 500 shown notes,
 * - the notifications tab building cards for a post with 3k reactions,
 * - an open thread screen deciding what an unrelated bundle does to it.
 *
 * And what the chat lists and the notification counts pay on theirs: the newest message of a busy
 * group, a conversation paged in message by message, a bundle that holds no Concord message, one
 * that brings DMs to a list of 1,000 rooms, the live bubbles' order, a new notification card, and a
 * bundle that notifies nobody.
 *
 * Opt-in like every `*Benchmark` (`-Pbenchmarks`, or a `--tests` filter that names it):
 * `./gradlew :commons:jvmTest --tests "*FeedRecomputeBenchmark"`. Prints µs/op; asserts nothing
 * about time.
 */
class FeedRecomputeBenchmark {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val sig = "0".repeat(128)
    private val blackhole = AtomicLong()

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun id(
        prefix: Int,
        i: Int,
    ) = "%08x".format(prefix) + "%056x".format(i)

    private fun pubkey(i: Int) = "%064x".format(i + 1)

    private fun textNote(
        noteId: String,
        createdAt: Long,
        author: String = pubkey(1),
    ) = Note(noteId).also { it.event = TextNoteEvent(noteId, author, createdAt, emptyArray(), "hi", sig) }

    private inline fun bench(
        name: String,
        warmup: Int,
        iterations: Int,
        block: () -> Int,
    ) {
        repeat(warmup) { blackhole.addAndGet(block().toLong()) }
        val threads = ManagementFactory.getThreadMXBean() as AllocatingThreadMXBean
        val me = Thread.currentThread().threadId()
        val bytesBefore = threads.getThreadAllocatedBytes(me)
        val start = System.nanoTime()
        repeat(iterations) { blackhole.addAndGet(block().toLong()) }
        val perOp = (System.nanoTime() - start) / iterations / 1000.0
        val bytesPerOp = (threads.getThreadAllocatedBytes(me) - bytesBefore) / iterations
        println("FeedRecomputeBenchmark $name: ${"%.1f".format(perOp)} µs/op, $bytesPerOp B/op")
    }

    /** Sorts like 47 of the app's additive filters do. */
    private class DefaultOrderFilter(
        val all: List<Note>,
    ) : AdditiveFeedFilter<Note>() {
        override fun feedKey(): Any = "bench"

        override fun feed(): List<Note> = sort(all.toSet())

        override fun applyFilter(newItems: Set<Note>): Set<Note> = newItems

        override fun sort(items: Set<Note>): List<Note> = items.sortedByDefaultFeedOrder()

        override fun mergeOrder() = DefaultFeedMergeOrder
    }

    /** What FeedContentState commits for a bundle: the merged list, distinct unless unchanged. */
    private fun shownAfter(
        filter: DefaultOrderFilter,
        old: List<Note>,
        bundle: Set<Note>,
    ): List<Note> {
        val updated = filter.updateListWith(old, bundle)
        return if (updated === old) old else updated.distinctBy { it.idHex }
    }

    @Test
    fun additiveMerge() {
        val shown = (0 until 500).map { textNote(id(1, it), 1_000_000L + it * 10) }
        val filter = DefaultOrderFilter(shown)
        val old = filter.feed()

        // Bundles of 20: most are new posts on top, a few land in the middle.
        val bundles =
            (0 until 64).map { b ->
                (0 until 20)
                    .map { i ->
                        val createdAt = if (i % 5 == 0) 1_000_000L + (b * 20 + i) * 3 else 2_000_000L + b * 20 + i
                        textNote(id(2, b * 20 + i), createdAt)
                    }.toSet()
            }
        // Everything older than the full list's tail: a relay paging back through history.
        val olderBundles = (0 until 64).map { b -> (0 until 20).map { i -> textNote(id(3, b * 20 + i), 10L + i) }.toSet() }

        var k = 0
        bench("additive merge, 500 shown + 20 new", warmup = 20_000, iterations = 20_000) {
            shownAfter(filter, old, bundles[k++ and 63]).size
        }
        bench("additive merge, 500 shown + 20 older than the tail", warmup = 20_000, iterations = 20_000) {
            shownAfter(filter, old, olderBundles[k++ and 63]).size
        }

        val big = (0 until 10_000).map { textNote(id(4, it), 1_000_000L + (it * 7919L) % 100_000) }.toSet()
        bench("sortedByDefaultFeedOrder of 10k", warmup = 200, iterations = 200) { big.sortedByDefaultFeedOrder().size }
    }

    @Test
    fun notificationCardsForAPostWith3kReactions() {
        val me = pubkey(0)
        val post = textNote(id(5, 0), 1_000_000L, author = me)
        val day = 86_400L
        val start = 1_000_000L

        val reactions =
            (0 until 3_000).map { i ->
                val rid = id(6, i)
                Note(rid).also {
                    it.event = ReactionEvent(rid, pubkey(i + 10), start + (i * 97L) % (4 * day), arrayOf(arrayOf("e", post.idHex), arrayOf("p", me)), "+", sig)
                    it.replyTo = listOf(post)
                }
            }
        val boosts =
            (0 until 300).map { i ->
                val rid = id(7, i)
                Note(rid).also {
                    it.event = RepostEvent(rid, pubkey(i + 10), start + (i * 331L) % (4 * day), arrayOf(arrayOf("e", post.idHex), arrayOf("p", me)), "", sig)
                    it.replyTo = listOf(post)
                }
            }
        val zaps =
            (0 until 300).map { i ->
                val reqId = id(8, i)
                val request = Note(reqId).also { it.event = ZapRequestEvent(reqId, pubkey(i + 10), start + i, arrayOf(arrayOf("e", post.idHex), arrayOf("p", me)), "", sig) }
                val zid = id(9, i)
                val zap =
                    Note(zid).also {
                        it.event = ZapReceiptEvent(zid, pubkey(2), start + (i * 577L) % (4 * day), arrayOf(arrayOf("e", post.idHex), arrayOf("p", me)), "", sig)
                        it.replyTo = listOf(post)
                    }
                post.addZap(request, zap)
                zap
            }
        val mentions = (0 until 200).map { textNote(id(10, it), start + it * 1_000L) }
        val all = (reactions + boosts + zaps + mentions).toSet()

        val state = CardFeedContentState(DefaultOrderFilter(all.toList()), scope)

        bench("notification cards, full build of 3.8k notes", warmup = 30, iterations = 30) { state.buildAllCards(all).size }

        val newOnes = reactions.take(20).toSet()
        bench("notification cards, additive 20 new reactions", warmup = 5_000, iterations = 5_000) { state.convertToCard(newOnes).size }
    }

    @Test
    fun threadScreenOnAnUnrelatedBundle() {
        val me = User(pubkey(0), UserContext { addr -> AddressableNote(addr) })
        val root = textNote(id(11, 0), 1_000_000L)
        root.replyTo = emptyList()
        val notes = mutableMapOf(root.idHex to root)
        val replies = mutableListOf(root)
        for (i in 1 until 300) {
            val parent = replies[(i * 7) % replies.size]
            val reply = textNote(id(11, i), 1_000_000L + i, author = pubkey(i % 30))
            reply.replyTo = listOf(root, parent).distinct()
            parent.addReply(reply)
            if (parent != root) root.addReply(reply)
            notes[reply.idHex] = reply
            replies += reply
        }
        val cache = StubCache(notes)

        bench("thread of 300, rebuild per bundle", warmup = 300, iterations = 300) {
            ThreadFeedFilter.thread(root.idHex, cache, me, emptySet()).size
        }

        // What a bundle that never reaches the thread costs now: the check that skips the rebuild.
        val shown = ThreadFeedFilter.thread(root.idHex, cache, me, emptySet()).toHashSet()
        val otherRoot = textNote(id(12, 0), 1_000_000L)
        val unrelated =
            (1..20)
                .map { i ->
                    textNote(id(12, i), 1_000_000L + i, author = pubkey(100 + i)).also {
                        it.replyTo = listOf(otherRoot)
                        otherRoot.addReply(it)
                    }
                }.toSet()
        bench("thread of 300, unrelated bundle of 20: mayAffect check", warmup = 100_000, iterations = 100_000) {
            if (ThreadFeedFilter.mayAffectThread(shown, unrelated, root.idHex, me.pubkeyHex)) 1 else 0
        }
    }

    @Test
    fun newestMessageOfABusyGroup() {
        val account = benchAccount(scope)
        val channel = RelayGroupChannel(GroupId("bench", RelayUrlNormalizer.normalizeOrNull("wss://groups.bench.example.com")!!))
        val users = (0 until 200).map { User(pubkey(it + 50), UserContext { addr -> AddressableNote(addr) }) }
        val random = Random(7)
        repeat(5_000) { i ->
            // Ids in random order, as real ones: the channel iterates by id, not by date.
            val noteId = "%016x".format(random.nextLong()) + "%048x".format(i)
            val author = users[i % users.size]
            channel.addNote(
                Note(noteId).also {
                    it.event = ChatEvent(noteId, author.pubkeyHex, 1_000_000L + i, arrayOf(arrayOf("h", "bench")), "hi", sig)
                    it.author = author
                },
            )
        }
        bench("newest message of a group of 5k", warmup = 300, iterations = 300) { channel.newestTimelineNote(account)!!.idHex.length }
    }

    @Test
    fun conversationPagedInOneMessageAtATime() {
        val messages = (0 until 5_000).map { textNote(id(20, it), 1_000_000L - it) }
        bench("chatroom, 5k messages added one by one", warmup = 3, iterations = 5) {
            val room = Chatroom()
            messages.forEach { room.addMessageSync(it) }
            messages.forEach { it.removeGatherer(room) }
            room.messages.size
        }
        val room = Chatroom()
        messages.forEach { room.addMessageSync(it) }
        bench("chatroom of 5k, one pass over the messages", warmup = 500, iterations = 500) { room.messages.count { it.event != null } }
        // Most rooms hold a few messages: the persistent set must not cost them more.
        bench("chatroom, 5 messages added", warmup = 50_000, iterations = 50_000) {
            val small = Chatroom()
            for (i in 0 until 5) small.addMessageSync(messages[i])
            for (i in 0 until 5) messages[i].removeGatherer(small)
            small.messages.size
        }
    }

    @Test
    fun knownChatsOnABundleWithoutConcord() {
        val account = benchAccount(scope)
        val quiet =
            (0 until 5).map { c ->
                val communityId = "%064x".format(0xc0c0L + c)
                val channelKey = "%064x".format(0xabcL)
                val channel = LocalCache.getOrCreateConcordChannel(ConcordChannelId(communityId, channelKey))
                repeat(2_000) { channel.addNote(textNote(id(30 + c, it), 1_000_000L + it)) }
                val entry = mockk<ConcordCommunityListEntry>(relaxed = true).also { every { it.id } returns communityId }
                val state = mockk<ConcordCommunityState>(relaxed = true).also { every { it.channels } returns mapOf(channelKey to mockk<ConcordChannel>(relaxed = true)) }
                mockk<ConcordCommunitySession>(relaxed = true).also {
                    every { it.entry } returns entry
                    every { it.state } returns MutableStateFlow(state)
                }
            }
        val sessions = mockk<ConcordSessionManager>().also { every { it.sessions() } returns quiet }
        val withSessions =
            spyk(account).also {
                every { it.concordSessions } returns sessions
            }
        val filter = ChatroomListKnownFeedFilter(withSessions)
        val bundle = (0 until 20).map { textNote(id(40, it), 2_000_000L + it) }.toSet()
        bench("known chats, bundle of 20 posts, 5 quiet communities of 2k", warmup = 300, iterations = 300) { filter.updateListWith(emptyList(), bundle).size }
    }

    @Test
    fun notificationCountsOnABundleForSomeoneElse() {
        val me = pubkey(0)

        fun reaction(
            i: Int,
            to: String,
        ): Note {
            val rid = id(50, i)
            return Note(rid).also { it.event = ReactionEvent(rid, pubkey(i % 500 + 10), 1_000_000L + i * 60L, arrayOf(arrayOf("e", id(5, 0)), arrayOf("p", to)), "+", sig) }
        }
        val account = mockk<Account>().also { every { it.userProfile() } returns User(me, UserContext { addr -> AddressableNote(addr) }) }
        val summary = NotificationSummaryState(account)
        runBlocking { summary.addToStatsSuspend(setOf((0 until 30_000).map { reaction(it, me) }.toSet())) }

        val others = setOf((30_000 until 30_020).map { reaction(it, pubkey(3)) }.toSet())
        bench("notification counts of 30k, bundle of 20 for others", warmup = 200, iterations = 200) {
            runBlocking { summary.addToStatsSuspend(others) }
            1
        }
        var next = 40_000
        bench("notification counts of 30k, bundle of 1 for me", warmup = 200, iterations = 200) {
            runBlocking { summary.addToStatsSuspend(setOf(setOf(reaction(next++, me)))) }
            1
        }
    }

    @Test
    fun knownChatsOfAThousandRoomsOnABundleOfDms() {
        val account = benchAccount(scope)
        val me = account.userProfile()

        // My own messages, so every room is Known.
        fun dm(
            prefix: Int,
            room: Int,
            createdAt: Long,
        ) = Note(id(prefix, room)).also {
            it.event = EncryptedDmEvent(it.idHex, me.pubkeyHex, createdAt, arrayOf(arrayOf("p", pubkey(room + 1_000))), "x", sig)
            it.author = me
        }

        val rows = (0 until 1_000).map { dm(60, it, 1_000_000L - it) }
        rows.forEach { account.chatroomList.addMessage((it.event as EncryptedDmEvent).chatroomKey(me.pubkeyHex), it) }
        val filter = ChatroomListKnownFeedFilter(account)
        val shown = filter.sort(rows.toSet())

        val one = setOf(dm(61, 700, 2_000_000L))
        bench("known chats of 1000, a DM in 1 room", warmup = 5_000, iterations = 5_000) { filter.updateListWith(shown, one).size }
        val many = (0 until 200).map { dm(62, it * 5, 2_000_000L + it) }.toSet()
        bench("known chats of 1000, DMs in 200 rooms", warmup = 10, iterations = 10) { filter.updateListWith(shown, many).size }
    }

    @Test
    fun liveBubblesOnABundle() {
        val account = benchAccount(scope)
        val follows = (0 until 500).map { User(pubkey(it + 50), UserContext { addr -> AddressableNote(addr) }) }
        val random = Random(11)
        val channels =
            (0 until 6).map { c ->
                EphemeralChatChannel(RoomId("bench$c", RelayUrlNormalizer.normalizeOrNull("wss://live.bench.example.com")!!)).also { channel ->
                    repeat(if (c == 0) 5_000 else 500) { i ->
                        val noteId = "%016x".format(random.nextLong()) + "%048x".format(i)
                        channel.addNote(textNote(noteId, 1_000_000L + i).also { it.author = follows[random.nextInt(follows.size)] })
                    }
                }
            }
        val filter = HomeLiveFilter(account)
        bench("live bubbles, 1 room of 5k", warmup = 500, iterations = 500) { filter.sort(setOf(channels[0])).size }
        bench("live bubbles, 6 rooms of 5k and 5x500", warmup = 500, iterations = 500) { filter.sort(channels.toSet()).size }
    }

    @Test
    fun notificationCardsOnABundleOfOne() {
        val shown = (0 until 500).map { textNote(id(70, it), 1_000_000L - it) }
        val state = CardFeedContentState(DefaultOrderFilter(shown), scope)
        val rebuild = CardFeedContentState::class.java.getDeclaredMethod("refreshSuspended").also { it.isAccessible = true }
        val add = CardFeedContentState::class.java.getDeclaredMethod("refreshFromOldState", Set::class.java).also { it.isAccessible = true }
        rebuild.invoke(state)
        // Every bundle brings one more notification to the 500 cards on screen.
        var next = 0
        bench("notification cards of 500, bundle of 1", warmup = 500, iterations = 500) {
            next++
            add.invoke(state, setOf(textNote(id(71, next), 2_000_000L + next)))
            state.visibleNotes().size
        }
    }

    private object NoMint : MintHttpTransport {
        override suspend fun get(url: String): MintHttpResponse = error("no mint: $url")

        override suspend fun postJson(
            url: String,
            json: String,
        ): MintHttpResponse = error("no mint: $url")
    }

    // A real account: the per-message checks are what the newest-message pass costs.
    private fun benchAccount(scope: CoroutineScope): Account {
        val keys = KeyPair()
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
            mlsGroupStateStore = InMemoryMlsGroupStateStore(),
            marmotPublishesOnItsOwn = false,
            eagerBackgroundWork = false,
        )
    }
}
