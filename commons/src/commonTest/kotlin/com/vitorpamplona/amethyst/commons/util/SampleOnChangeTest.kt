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
package com.vitorpamplona.amethyst.commons.util

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** [sampleOnChange] gives what `sample` gives, at the same moments, without a timer while the source is quiet. */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class SampleOnChangeTest {
    private class Arrival(
        val after: Long,
        val value: Int?,
    )

    private class Seen(
        val at: List<Pair<Long, Int?>>,
        val end: Long,
        val error: String?,
    )

    /** Bursts and long silences. Odd gaps and even periods: `sample` leaves open which goes first at the very same instant. */
    private fun arrivals(random: Random) =
        List(random.nextInt(1, 40)) {
            val gap = if (random.nextInt(4) == 0) random.nextLong(500, 4_000) else random.nextLong(1, 120)
            Arrival(gap * 1_000 + 7, if (random.nextInt(8) == 0) null else it)
        }

    private fun source(
        arrivals: List<Arrival>,
        tail: Long,
        failure: Boolean,
    ): Flow<Int?> =
        flow {
            arrivals.forEach {
                delay(it.after)
                emit(it.value)
            }
            delay(tail)
            if (failure) throw IllegalStateException("source failed")
        }

    private suspend fun TestScope.record(
        sampled: Flow<Int?>,
        collectorTakes: (Int) -> Long,
    ): Seen {
        val start = currentTime
        val seen = mutableListOf<Pair<Long, Int?>>()
        val error =
            runCatching {
                sampled.collect {
                    seen.add(currentTime - start to it)
                    delay(collectorTakes(seen.size))
                }
            }.exceptionOrNull()?.message
        return Seen(seen, currentTime - start, error)
    }

    private fun sameAsSample(collectorTakes: (Random) -> (Int) -> Long) {
        repeat(300) { seed ->
            runTest {
                val random = Random(seed)
                val arrivals = arrivals(random)
                val period = random.nextLong(2, 1_000) * 1_000
                val tail = random.nextLong(1, 2_000) * 1_000 + 3
                val failure = random.nextInt(3) == 0
                val takes = collectorTakes(Random(seed))

                val expected = record(source(arrivals, tail, failure).sample(period), takes)
                val actual = record(source(arrivals, tail, failure).sampleOnChange(period, testTimeSource), takes)

                assertEquals(expected.at, actual.at, "seed $seed")
                assertEquals(expected.end, actual.end, "seed $seed, end")
                assertEquals(expected.error, actual.error, "seed $seed, error")
            }
        }
    }

    @Test
    fun sameValuesAtTheSameTimesAsSample() = sameAsSample { { 0L } }

    @Test
    fun sameAsSampleWithACollectorSlowerThanThePeriod() =
        sameAsSample { random ->
            val durations = List(100) { if (random.nextInt(3) == 0) random.nextLong(100, 3_000) * 1_000 + 11 else 0L }
            val times: (Int) -> Long = { durations[it % durations.size] }
            times
        }

    @Test
    fun aQuietSourceHoldsNoTimer() =
        runTest {
            val source = MutableStateFlow(0)
            val seen = mutableListOf<Pair<Long, Int>>()
            val job = launch { source.sampleOnChange(500, testTimeSource).collect { seen.add(currentTime to it) } }

            // Only the first value's timer: with a ticker, this would never return.
            advanceUntilIdle()
            assertEquals(500, currentTime)

            advanceTimeBy(60_100)
            source.value = 1
            advanceUntilIdle()
            assertEquals(listOf(500L to 0, 61_000L to 1), seen)
            job.cancel()
        }

    @Test
    fun aCollectorThatStopsEarlyStopsTheSource() =
        runTest {
            val source = MutableStateFlow(7)
            assertEquals(7, source.sampleOnChange(100, testTimeSource).first())
            assertEquals(0, source.subscriptionCount.value)
        }

    @Test
    fun aFailingCollectorIsTheErrorThatComesOut() =
        runTest {
            val failure =
                assertFailsWith<IllegalStateException> {
                    MutableStateFlow(7).sampleOnChange(100, testTimeSource).collect { error("collector failed") }
                }
            assertEquals("collector failed", failure.message)
        }

    @Test
    fun aSlowCollectorNeverHoldsTheSourceBack() =
        runTest {
            var sourceEndedAt = 0L
            val source =
                flow {
                    repeat(10) {
                        emit(it)
                        delay(100)
                    }
                    sourceEndedAt = currentTime
                    delay(5_000)
                }
            source.sampleOnChange(200, testTimeSource).collect { delay(1_500) }
            assertEquals(1_000, sourceEndedAt)
        }

    /** A state flow skips a `buffer(CONFLATED)` put on it: its old values must not queue up either. */
    @Test
    fun aSlowCollectorOfAStateFlowGoesStraightToTheNewestValue() =
        runTest {
            suspend fun record(sampled: (Flow<Int>) -> Flow<Int>): List<Pair<Long, Int>> {
                val source = MutableStateFlow(0)
                val start = currentTime
                val seen = mutableListOf<Pair<Long, Int>>()
                val job =
                    launch {
                        sampled(source).collect {
                            seen.add(currentTime - start to it)
                            delay(300)
                        }
                    }
                delay(105)
                repeat(20) {
                    source.value = it + 1
                    delay(5)
                }
                delay(5_000)
                job.cancel()
                return seen
            }

            val expected = record { it.sample(100) }
            assertEquals(listOf(0, 20), expected.map { it.second })
            assertEquals(expected, record { it.sampleOnChange(100, testTimeSource) })
        }

    /** On the real clock, as the app runs it. */
    @Test
    fun emptyAndSingleSources() =
        runTest {
            assertEquals(emptyList(), flow<Int> { }.sampleOnChange(10).toList())
            assertTrue(flow { emit(1) }.sampleOnChange(10).toList().isEmpty(), "the pending value goes with the source, as in sample")
        }
}
