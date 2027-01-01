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
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.observables.IFilter
import com.vitorpamplona.amethyst.commons.model.observables.NoteSetMatchingFilter
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.io.Reader
import java.lang.management.ManagementFactory
import java.util.zip.GZIPInputStream
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A recorded startup (`nostr_vitor_startup_data.json.gz`: 248k arrivals of 31k events, most of
 * them kinds 1, 1311, 7, 4 and 9735) pushed through [EventCache.justConsume] the way the relay
 * client does, split by what the arrival is:
 *
 * - `first arrival`: the event is new to the cache.
 * - `other relays`: the same event from [OTHER_RELAYS] more relays, the common duplicate.
 * - `same relay`: the same event again from a relay that already sent it, which is what each
 *   further subscription matching it costs.
 * - `as recorded`: every arrival of the capture in its order, over [RELAYS] relays.
 *
 * With the observers a running app holds: weak candidate sets that see every note, and list
 * observers by author, by tag and by kind. A first arrival is passed as verified, so this is the
 * cache's own bookkeeping without the Schnorr check. Dates are moved so the newest event is from now, or the spam filter
 * would skip them all as old.
 *
 * Opt-in: `./gradlew :commons:jvmTest -PingestBench=1 --tests '*EventCacheIngestBenchmark*'`.
 * Prints CPU time and allocation per arrival (warm, median of [REPS]).
 */
class EventCacheIngestBenchmark {
    private val enabled = System.getProperty("ingestBench") != null

    private val relays = (0 until RELAYS).map { NormalizedRelayUrl("wss://relay$it.some-operator.example.com/") }

    /** The capture's distinct events, and for each arrival the index of its event. */
    private class Recording(
        val events: List<Event>,
        val arrivals: IntArray,
    )

    /** Reads the capture one event at a time: whole, it doesn't fit the test heap. */
    private fun recorded(): Recording {
        val indexes = HashMap<String, Int>()
        val events = ArrayList<Event>()
        val arrivals = ArrayList<Int>()
        GZIPInputStream(File("../benchmark/src/androidTest/resources/nostr_vitor_startup_data.json.gz").inputStream())
            .bufferedReader()
            .use { reader ->
                forEachObject(reader) { json ->
                    val event = OptimizedJsonMapper.fromJson(json)
                    arrivals.add(indexes.getOrPut(event.id) { events.add(event).let { events.size - 1 } })
                }
            }
        val shift = TimeUtils.now() - events.maxOf { it.createdAt }
        return Recording(
            events.map { EventFactory.create(it.id, it.pubKey, it.createdAt + shift, it.kind, it.tags, it.content, it.sig) },
            arrivals.toIntArray(),
        )
    }

    /** Calls [onObject] with the text of each object of the JSON array [reader] holds. */
    private fun forEachObject(
        reader: Reader,
        onObject: (String) -> Unit,
    ) {
        val text = StringBuilder()
        var depth = 0
        var inString = false
        var escaped = false
        while (true) {
            val code = reader.read()
            if (code < 0) return
            val c = code.toChar()
            if (!inString && c == '{') depth++
            if (depth > 0) text.append(c)
            when {
                escaped -> escaped = false
                inString && c == '\\' -> escaped = true
                c == '"' -> inString = !inString
                !inString && c == '}' && --depth == 0 -> onObject(text.toString()).also { text.setLength(0) }
            }
        }
    }

    /** What the parser hands over: fresh strings and no derived data computed yet. */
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

    private fun cacheWithObservers(
        scope: CoroutineScope,
        events: List<Event>,
    ): EventCache {
        val cache = EventCache()
        cache.observerScanContext = Dispatchers.Unconfined
        repeat(5) { cache.registerNoteSet(NoteSetMatchingFilter(IFilter { note -> note.event?.kind == it }, weak = true)) }
        val authors =
            events
                .asSequence()
                .map { it.pubKey }
                .distinct()
                .take(100)
                .toList()
        val ids =
            events
                .asSequence()
                .filter { it.kind == 1 }
                .map { it.id }
                .take(100)
                .toList()

        fun observe(filter: Filter) = scope.launch(Dispatchers.Unconfined) { cache.observeNotes(filter).collect { } }
        authors.forEach { observe(Filter(kinds = listOf(0, 3, 10002), authors = listOf(it))) }
        ids.forEach { observe(Filter(kinds = listOf(1, 7, 9735), tags = mapOf("e" to listOf(it)))) }
        listOf(34550, 30311, 31989, 10030, 30030).forEach { observe(Filter(kinds = listOf(it))) }
        return cache
    }

    private class Sample(
        val ns: Long,
        val bytes: Long,
    ) {
        operator fun plus(other: Sample) = Sample(ns + other.ns, bytes + other.bytes)
    }

    private inline fun measure(block: () -> Unit): Sample {
        val b0 = threads.getThreadAllocatedBytes(Thread.currentThread().threadId())
        val t0 = threads.currentThreadCpuTime
        block()
        val ns = threads.currentThreadCpuTime - t0
        return Sample(ns, threads.getThreadAllocatedBytes(Thread.currentThread().threadId()) - b0)
    }

    private fun report(
        label: String,
        ops: Int,
        samples: List<Sample>,
    ) {
        val ns = samples.map { it.ns }.sorted()[samples.size / 2]
        val bytes = samples.map { it.bytes }.sorted()[samples.size / 2]
        println("  %-28s %8d arrivals %9.1f ms CPU %8.0f ns/arrival %7d B/arrival".format(label, ops, ns / 1e6, ns.toDouble() / ops, bytes / ops))
    }

    @Test
    fun ingestRecordedStartup() {
        if (!enabled) return
        val recording = recorded()
        val arrivals = recording.arrivals
        val distinct = recording.events
        val wanted = System.getProperty("ingestBench").toIntOrNull()?.takeIf { it > 1 } ?: REPS
        val first = ArrayList<Sample>()
        val others = ArrayList<Sample>()
        val same = ArrayList<Sample>()
        val recorded = ArrayList<Sample>()
        var duplicates = 0

        repeat(WARMUPS + wanted) { rep ->
            val scope = CoroutineScope(SupervisorJob())
            val warm = rep >= WARMUPS

            val split = cacheWithObservers(scope, distinct)
            val fresh = distinct.map(::freshCopy)
            var new = 0
            val a = measure { fresh.forEach { if (split.justConsume(it, relays[0], true)) new++ } }
            // the cache holds its notes weakly: hold them here, as the feeds do
            val held = fresh.map { split.getNoteIfExists(it.id) to split.getNoteIfExists(it) }
            val stored = fresh.filter { split.getNoteIfExists(it.id)?.event != null }
            var b = Sample(0, 0)
            var c = Sample(0, 0)
            // In blocks, as the copies come: half within 1,430 arrivals of each other, 80% within 8,192
            for (block in stored.chunked(1_000)) {
                for (r in 1..OTHER_RELAYS) {
                    b += measure { block.forEach { split.justConsume(it, relays[r], false) } }
                    c += measure { block.forEach { split.justConsume(it, relays[r], false) } }
                }
            }
            duplicates = stored.size * OTHER_RELAYS
            keep = held

            val whole = cacheWithObservers(scope, distinct)
            val stream = distinct.map(::freshCopy)
            val holding = ArrayList<Note?>(distinct.size)
            var newInStream = 0
            val seen = ByteArray(distinct.size)
            val d =
                measure {
                    for (i in arrivals.indices) {
                        val event = stream[arrivals[i]]
                        // dropped by the cache at its first arrival: a real copy would be checked again
                        if (seen[arrivals[i]] == DROPPED) continue
                        val isNew = whole.justConsume(event, relays[i % RELAYS], seen[arrivals[i]] == UNSEEN)
                        if (seen[arrivals[i]] == UNSEEN) {
                            if (isNew) newInStream++
                            val note = whole.getNoteIfExists(event.id)
                            holding.add(note)
                            seen[arrivals[i]] = if (note?.event != null) STORED else DROPPED
                        }
                    }
                }
            keep = holding
            assertEquals(true, new > distinct.size / 2 && newInStream > distinct.size / 2, "the corpus is consumed")

            if (warm) {
                first.add(a)
                others.add(b)
                same.add(c)
                recorded.add(d)
            }
            scope.cancel()
        }

        println("\n== recorded startup through EventCache.justConsume ==")
        report("first arrival", distinct.size, first)
        report("other relays x$OTHER_RELAYS", duplicates, others)
        report("same relay x$OTHER_RELAYS", duplicates, same)
        report("as recorded", arrivals.size, recorded)
    }

    companion object {
        private val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean
        private const val UNSEEN: Byte = 0
        private const val STORED: Byte = 1
        private const val DROPPED: Byte = 2

        private const val WARMUPS = 2
        private const val REPS = 5
        private const val RELAYS = 12
        private const val OTHER_RELAYS = 7

        @Volatile var keep: Any? = null
    }
}
