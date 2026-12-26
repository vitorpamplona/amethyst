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

import com.sun.management.ThreadMXBean
import com.vitorpamplona.amethyst.commons.model.Channel
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.nip01Core.UserRelaysCache
import com.vitorpamplona.amethyst.commons.service.BasicBundledInsert
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.toLongValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.lang.management.ManagementFactory
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Event ingestion into one popular note: every reaction, reply and zap receipt that names it
 * lands in that note's child collections (and, through `updateInGatherer`, in its gatherers),
 * so the per-add cost of those collections decides whether a viral note costs O(n) or O(n²).
 * Also measures [BasicBundledInsert.invalidateList], called once per new note by every feed.
 *
 * Opt-in: `./gradlew :commons:jvmTest -PingestBench=1 --tests '*PopularNoteIngestBenchmark*'`.
 * Prints wall time and bytes allocated (`ThreadMXBean.getThreadAllocatedBytes`, warm, median
 * of [REPS]); asserts only on correctness.
 */
class PopularNoteIngestBenchmark {
    private val enabled = System.getProperty("ingestBench") != null

    private val author = NostrSignerSync(KeyPair())
    private val zapper = NostrSignerSync(KeyPair())

    // Mainnet 100,000 sat invoice, from LnInvoiceUtilTest.
    private val invoice =
        "lnbc1m1pjt9u0qsp553q90pj5mafzv20w45eqavned9tgwhl4q99n9s5ppcw24nzw3zeqpp5002kd3ktym67du86kj665fgaev7ka8ys7j5yz5fg686lr5e2gfkshp5dkk27nnuax05az3pk2r6ytxtvwn5j4xzsq9ajprhc7crjkmgvr3qxqyjw5qcqpjrzjqtzxvfsuxe4l92pf97tt4rcgpy2xalkmlwexh899wqxf83l8nwv4xzh0gvqq89qqqqqqqqlgqqqqq0gqvs9qxpqysgqx5mz04wd7kqu5zhhel9enr036hjrp4gga0nz084p2asjl36a0zmrk6mhqa249zsgqref2rlvhffm73u7rxgr47gden6rugup4ksvpzsqvds4pz"

    private val fakeSig = "00".repeat(64)

    private fun fakeId(
        prefix: Int,
        i: Int,
    ) = "%08x%056x".format(prefix, i)

    private class Corpus(
        val target: Event,
        val reactions: List<Event>,
        val replies: List<Event>,
        val receipts: List<Event>,
    )

    private fun corpus(
        reactions: Int,
        replies: Int,
        zaps: Int,
    ): Corpus {
        val target = author.sign<TextNoteEvent>(1_700_000_000, TextNoteEvent.KIND, emptyArray(), "viral")
        val emojis = listOf("+", "+", "+", "+", "\u2764\uFE0F", "\uD83D\uDD25", "-", "\uD83E\uDD19")
        val reactionEvents =
            (0 until reactions).map { i ->
                EventFactory.create<Event>(
                    fakeId(1, i),
                    "%064x".format(i + 1),
                    1_700_000_001L + i,
                    ReactionEvent.KIND,
                    arrayOf(arrayOf("e", target.id), arrayOf("p", target.pubKey)),
                    emojis[i % emojis.size],
                    fakeSig,
                )
            }
        val replyEvents =
            (0 until replies).map { i ->
                EventFactory.create<Event>(
                    fakeId(2, i),
                    "%064x".format(i + 1),
                    1_700_000_001L + i,
                    TextNoteEvent.KIND,
                    arrayOf(arrayOf("e", target.id, "", "root"), arrayOf("p", target.pubKey)),
                    "reply $i",
                    fakeSig,
                )
            }
        val receiptEvents =
            (0 until zaps).map { i ->
                val request =
                    zapper.sign<ZapRequestEvent>(
                        1_700_000_001L + i,
                        ZapRequestEvent.KIND,
                        arrayOf(arrayOf("e", target.id), arrayOf("p", target.pubKey), arrayOf("amount", "100000000"), arrayOf("relays", "wss://relay.example.com/")),
                        "zap $i",
                    )
                EventFactory.create<Event>(
                    fakeId(3, i),
                    "%064x".format(7),
                    1_700_000_002L + i,
                    ZapReceiptEvent.KIND,
                    arrayOf(arrayOf("e", target.id), arrayOf("p", target.pubKey), arrayOf("bolt11", invoice), arrayOf("description", request.toJson())),
                    "",
                    fakeSig,
                )
            }
        return Corpus(target, reactionEvents, replyEvents, receiptEvents)
    }

    private fun allocatedNow(): Long = threads.getThreadAllocatedBytes(Thread.currentThread().threadId())

    private fun allThreadsAllocated(): Long = threads.getThreadAllocatedBytes(threads.allThreadIds).filter { it > 0 }.sum()

    private class Sample(
        val ns: Long,
        val bytes: Long,
    )

    private fun report(
        label: String,
        ops: Int,
        samples: List<Sample>,
    ) {
        val ns = samples.map { it.ns }.sorted()[samples.size / 2]
        val bytes = samples.map { it.bytes }.sorted()[samples.size / 2]
        println(
            "  %-44s %9.2f ms total %9.0f ns/op %11d B total %8d B/op".format(
                label,
                ns / 1e6,
                ns.toDouble() / ops,
                bytes,
                bytes / ops,
            ),
        )
    }

    private fun ingest(
        c: Corpus,
        which: List<Event>,
    ): Sample {
        val cache = EventCache()
        cache.justConsume(c.target, null, true)
        val b0 = allocatedNow()
        val t0 = System.nanoTime()
        which.forEach { cache.justConsume(it, null, true) }
        val ns = System.nanoTime() - t0
        val bytes = allocatedNow() - b0
        keep = cache.getNoteIfExists(c.target.id)
        return Sample(ns, bytes)
    }

    @Test
    fun popularNoteIngest() {
        if (!enabled) return
        println("\n== ingest into one popular note ($ENV) ==")
        for ((reactions, zaps) in listOf(1_000 to 400, 5_000 to 2_000)) {
            val c = corpus(reactions, reactions / 2, zaps)

            // correctness of one pass
            val cache = EventCache()
            cache.justConsume(c.target, null, true)
            (c.reactions + c.replies + c.receipts).forEach { cache.justConsume(it, null, true) }
            val note = cache.getNoteIfExists(c.target.id)!!
            assertEquals(reactions, note.countReactions())
            assertEquals(reactions / 2, note.replies.size)
            assertEquals(zaps, note.zaps.values.count { it != null })
            assertEquals(zaps * 100_000L, note.zapsAmount.toLongValue())

            for ((label, events) in listOf("reactions", "replies", "zap receipts").zip(listOf(c.reactions, c.replies, c.receipts))) {
                repeat(WARMUPS) { ingest(c, events) }
                report("$label x${events.size}", events.size, (1..REPS).map { ingest(c, events) })
            }
            val all = c.reactions + c.replies + c.receipts
            repeat(WARMUPS) { ingest(c, all) }
            report("all x${all.size}", all.size, (1..REPS).map { ingest(c, all) })
        }
    }

    @Test
    fun bundledInsert() {
        if (!enabled) return
        println("\n== BasicBundledInsert.invalidateList ($ENV) ==")
        for (producers in listOf(1, 4)) {
            val perProducer = 50_000
            val total = producers * perProducer

            fun once(): Sample {
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                val delivered = AtomicLong()
                val insert = BasicBundledInsert<Int>(10, Dispatchers.IO, scope)
                val onUpdate: suspend (Set<Int>) -> Unit = { delivered.addAndGet(it.size.toLong()) }
                val b0 = allThreadsAllocated()
                val t0 = System.nanoTime()
                (0 until producers)
                    .map { p ->
                        thread {
                            val base = p * perProducer
                            for (i in 0 until perProducer) insert.invalidateList(base + i, onUpdate)
                        }
                    }.forEach { it.join() }
                val ns = System.nanoTime() - t0
                val deadline = System.currentTimeMillis() + 10_000
                while (delivered.get() < total && System.currentTimeMillis() < deadline) Thread.sleep(1)
                val bytes = allThreadsAllocated() - b0
                scope.cancel()
                assertEquals(total.toLong(), delivered.get(), "every item is delivered once")
                return Sample(ns, bytes)
            }

            repeat(WARMUPS) { once() }
            report("$producers producer(s) x$perProducer (caller time)", total, (1..REPS).map { once() })
        }
    }

    /**
     * What `Account.isAcceptable` pays per feed check on a popular note for its Concord lookups
     * (`isConcordBanned`, `isConcordExpired`): a scan of the note's gatherers for a channel. Every
     * reaction and reply that names the note is one of its gatherers, so a note that isn't in any
     * channel (nearly all) scans all of them and finds nothing.
     */
    @Test
    fun gathererChannelLookup() {
        if (!enabled) return
        println("\n== channel lookup in a popular note's gatherers, per feed check ($ENV) ==")
        val c = corpus(5_000, 2_500, 0)
        val cache = EventCache()
        cache.justConsume(c.target, null, true)
        (c.reactions + c.replies).forEach { cache.justConsume(it, null, true) }
        val note = cache.getNoteIfExists(c.target.id)!!
        println("  gatherers on the note: ${note.inGatherers?.size}")
        val checks = 100_000

        fun once(): Sample {
            var found = 0
            val b0 = allocatedNow()
            val t0 = System.nanoTime()
            repeat(checks) { if (channelOf(note) != null) found++ }
            val ns = System.nanoTime() - t0
            keep = found
            return Sample(ns, allocatedNow() - b0)
        }
        repeat(WARMUPS) { once() }
        report("channel lookup x$checks", checks, (1..REPS).map { once() })
    }

    // The lookup Account's Concord checks run (ConcordChannel is a Channel).
    private fun channelOf(note: Note): Channel? = note.roomGatherers().firstNotNullOfOrNull { it as? Channel }

    /**
     * `Note.loadEvent` alone, the step that shares (interns) every tag value of a kept event:
     * a realistic mix, where zap receipts carry a ~1 KB `description` and a ~400-char `bolt11`.
     * Each rep loads fresh copies whose strings were never interned, like events off the wire.
     */
    @Test
    fun loadEventStringSharing() {
        if (!enabled) return
        println("\n== Note.loadEvent (tag string sharing), fresh events ($ENV) ==")
        val c = corpus(5_000, 2_500, 2_000)
        val user = EventCache().getOrCreateUser(c.target.pubKey)
        for ((label, events) in listOf("reactions", "replies", "zap receipts").zip(listOf(c.reactions, c.replies, c.receipts))) {
            fun once(): Sample {
                val fresh = events.map { freshCopy(it) }
                val notes = fresh.map { Note(it.id) }
                val b0 = allocatedNow()
                val t0 = System.nanoTime()
                for (i in fresh.indices) notes[i].loadEvent(fresh[i], user, emptyList())
                val ns = System.nanoTime() - t0
                keep = notes
                return Sample(ns, allocatedNow() - b0)
            }
            repeat(WARMUPS) { once() }
            report("$label x${events.size}", events.size, (1..REPS).map { once() })
        }
    }

    private fun freshCopy(e: Event): Event =
        EventFactory.create(
            String(e.id.toCharArray()),
            String(e.pubKey.toCharArray()),
            e.createdAt,
            e.kind,
            Array(e.tags.size) { t -> Array(e.tags[t].size) { String(e.tags[t][it].toCharArray()) } },
            e.content,
            e.sig,
        )

    /**
     * `UserRelaysCache.add`, called for every event an author's note arrives with: an author
     * seen on a handful of relays, a screen observing their relay flow.
     */
    @Test
    fun userRelaysCacheAdd() {
        if (!enabled) return
        println("\n== UserRelaysCache.add, 6 relays, flow observed ($ENV) ==")
        val relays = (0 until 6).map { NormalizedRelayUrl("wss://relay$it.example.com/") }
        val adds = 200_000

        fun once(): Sample {
            val cache = UserRelaysCache()
            val flow = cache.flow()
            val b0 = allocatedNow()
            val t0 = System.nanoTime()
            for (i in 0 until adds) cache.add(relays[i % relays.size], 1_700_000_000L + i)
            val ns = System.nanoTime() - t0
            keep = flow.value
            return Sample(ns, allocatedNow() - b0)
        }
        repeat(WARMUPS) { once() }
        report("add x$adds", adds, (1..REPS).map { once() })
    }

    companion object {
        private val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean
        private const val WARMUPS = 2
        private const val REPS = 5

        @Volatile var keep: Any? = null

        private val ENV =
            "${System.getProperty("os.name")} ${System.getProperty("os.arch")}, " +
                "${Runtime.getRuntime().availableProcessors()} cores, " +
                "${System.getProperty("java.vm.name")} ${System.getProperty("java.version")}"
    }
}
