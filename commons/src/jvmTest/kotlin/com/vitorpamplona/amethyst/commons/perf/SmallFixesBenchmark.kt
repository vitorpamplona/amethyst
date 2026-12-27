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
package com.vitorpamplona.amethyst.commons.perf

import com.vitorpamplona.amethyst.commons.audio.AudioWindow
import com.vitorpamplona.amethyst.commons.audio.Fft
import com.vitorpamplona.amethyst.commons.audio.normalizeToPeakInPlace
import com.vitorpamplona.amethyst.commons.audio.toLogBins
import com.vitorpamplona.amethyst.commons.feeds.newestByDefaultFeedOrder
import com.vitorpamplona.amethyst.commons.feeds.sortedByDefaultFeedOrder
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import java.lang.management.ManagementFactory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * Old vs new for the small fixes in the first perf commit, each at a realistic size.
 *
 * Opt-in: `./gradlew :commons:jvmTest --tests "*.SmallFixesBenchmark" -DsmallFixesBench=1 -i`
 * (the property is forwarded by `-PsmallFixesBench=1` too, if the build passes it through).
 */
class SmallFixesBenchmark {
    private val enabled = System.getProperty("smallFixesBench") != null || System.getenv("SMALL_FIXES_BENCH") != null

    private val threadBean = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean

    private var sink: Any? = null

    private fun hex(r: Random) = buildString(64) { repeat(64) { append("0123456789abcdef"[r.nextInt(16)]) } }

    private inline fun measure(
        label: String,
        reps: Int,
        block: () -> Any?,
    ): Double {
        repeat(reps / 4 + 1) { sink = block() }
        val samples = DoubleArray(7)
        var bytes = 0L
        for (s in samples.indices) {
            val b0 = threadBean.getThreadAllocatedBytes(Thread.currentThread().threadId())
            val t0 = System.nanoTime()
            repeat(reps) { sink = block() }
            samples[s] = (System.nanoTime() - t0).toDouble() / reps
            bytes = (threadBean.getThreadAllocatedBytes(Thread.currentThread().threadId()) - b0) / reps
        }
        samples.sort()
        val median = samples[3]
        println("  %-58s %12.0f ns/op %12d B/op".format(label, median, bytes))
        return median
    }

    private fun textNote(
        id: String,
        createdAt: Long,
    ): Note {
        val n = Note(id)
        n.event = Event(id, "f".repeat(64), createdAt, 1, emptyArray(), "", "0".repeat(128))
        return n
    }

    @Test
    fun newestMessageOfAChannel() {
        if (!enabled) return
        val r = Random(1)
        for (size in listOf(50, 500, 5_000)) {
            val notes = List(size) { textNote(hex(r), 1_700_000_000L + r.nextInt(1_000_000)) }
            assertSame(notes.sortedByDefaultFeedOrder().first(), notes.newestByDefaultFeedOrder())
            println("== newest of a channel, $size messages")
            val old = measure("old: sortedByDefaultFeedOrder().firstOrNull()", 2_000) { notes.sortedByDefaultFeedOrder().firstOrNull() }
            val new = measure("new: newestByDefaultFeedOrder()", 2_000) { notes.newestByDefaultFeedOrder() }
            println("  speedup %.1fx".format(old / new))
        }
    }

    @Test
    fun addressableDeletionScan() {
        if (!enabled) return
        val r = Random(2)
        val authors = List(2_000) { hex(r) }
        // A cache of 100k events of which ~10% are addressable (lists, articles, sets).
        val events: List<Event> =
            List(100_000) { i ->
                val pk = authors[r.nextInt(authors.size)]
                if (i % 10 == 0) {
                    FollowSetEvent(hex(r), pk, 1_700_000_000L + i, arrayOf(arrayOf("d", "list-$i"), arrayOf("title", "t")), "", "0".repeat(128))
                } else {
                    Event(hex(r), pk, 1_700_000_000L + i, 1, emptyArray(), "", "0".repeat(128))
                }
            }
        val deleter = authors[0]
        val addressSet = setOf("30000:$deleter:list-12345")
        val deletionCreatedAt = 1_800_000_000L

        fun old() =
            events.count { e ->
                e is AddressableEvent && e.addressTag() in addressSet && e.pubKey == deleter && e.createdAt <= deletionCreatedAt
            }

        fun new() =
            events.count { e ->
                e is AddressableEvent && e.pubKey == deleter && e.createdAt <= deletionCreatedAt && e.addressTag() in addressSet
            }
        assertEquals(old(), new())
        println("== a-tag deletion scan over 100k cached events")
        val o = measure("old: addressTag() first", 20) { old() }
        val n = measure("new: pubkey/createdAt first", 20) { new() }
        println("  speedup %.1fx".format(o / n))
    }

    @Test
    fun cardIdInDistinctBy() {
        if (!enabled) return
        val r = Random(3)
        val notes = List(500) { textNote(hex(r), 1_700_000_000L + it) }
        val maxes = LongArray(500) { 1_700_000_000L + r.nextInt(1000) }
        val mins = LongArray(500) { maxes[it] - r.nextInt(1000) }
        // The old card rebuilt the id string per call; the new one holds it.
        val held = Array(500) { notes[it].idHex + "X" + maxes[it] + "X" + mins[it] }
        println("== distinctBy { it.id() } over 500 cards (per feed update, plus comparator tie-breaks)")
        val o = measure("old: id() concatenates", 5_000) { (0 until 500).distinctBy { notes[it].idHex + "X" + maxes[it] + "X" + mins[it] } }
        val n = measure("new: id() returns a field", 5_000) { (0 until 500).distinctBy { held[it] } }
        println("  speedup %.1fx".format(o / n))
    }

    @Test
    fun spectrumTapPerSecondOfAudio() {
        if (!enabled) return
        val fftSize = 1024
        val window = AudioWindow.hann(fftSize)
        val mono = ShortArray(fftSize) { (it * 37 % 2000 - 1000).toShort() }
        val scratch = FloatArray(fftSize)
        val re = DoubleArray(fftSize)
        val im = DoubleArray(fftSize)
        val mags = FloatArray(fftSize / 2 + 1)
        println("== PCM spectrum tap, one FFT frame (44.1 kHz audio -> ~43 frames/s per playing video)")
        val perFrame =
            measure("FFT 1024 + normalize + 48 log bins", 20_000) {
                AudioWindow.shortsToWindowedInto(mono, window, scratch)
                Fft.magnitudesInto(scratch, re, im, mags)
                mags.normalizeToPeakInPlace(fromIndex = 1)
                mags.toLogBins(48)
            }
        println("  => %.2f ms CPU per second of playback on this JVM, now skipped when no visualizer listens".format(perFrame * 43 / 1e6))
    }
}
