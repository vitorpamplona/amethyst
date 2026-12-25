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
import com.vitorpamplona.amethyst.commons.feeds.DefaultFeedMergeOrder
import com.vitorpamplona.amethyst.commons.feeds.sortedByDefaultFeedOrder
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.StubCache
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.UserContext
import com.vitorpamplona.amethyst.commons.notifications.CardFeedContentState
import com.vitorpamplona.amethyst.commons.viewmodels.thread.ThreadFeedFilter
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.lang.management.ManagementFactory
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.AfterTest
import kotlin.test.Test
import com.sun.management.ThreadMXBean as AllocatingThreadMXBean

/**
 * The three feed recomputations an event bundle (about one a second) used to pay for:
 *
 * - an additive feed merging a bundle of 20 into its 500 shown notes,
 * - the notifications tab building cards for a post with 3k reactions,
 * - an open thread screen deciding what an unrelated bundle does to it.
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
}
