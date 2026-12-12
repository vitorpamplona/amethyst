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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ThrottleLatestTest {
    @Test
    fun firstValueIsEmittedWithoutWaitingForThePeriod() =
        runTest {
            val source = MutableStateFlow(0)
            val seen = mutableListOf<Int>()
            val job = launch { source.throttleLatest(1_000).collect { seen.add(it) } }

            runCurrent()
            assertEquals(listOf(0), seen)

            job.cancel()
        }

    @Test
    fun aChangeAfterAQuietPeriodIsEmittedImmediately() =
        runTest {
            val source = MutableStateFlow(0)
            val seen = mutableListOf<Int>()
            val job = launch { source.throttleLatest(1_000).collect { seen.add(it) } }

            runCurrent()
            advanceTimeBy(1_001)
            source.value = 1
            runCurrent()

            assertEquals(listOf(0, 1), seen)
            job.cancel()
        }

    @Test
    fun aBurstCollapsesToItsLatestValueAtTheEndOfThePeriod() =
        runTest {
            val source = MutableStateFlow(0)
            val seen = mutableListOf<Int>()
            val job = launch { source.throttleLatest(1_000).collect { seen.add(it) } }

            runCurrent()
            source.value = 1
            runCurrent()
            source.value = 2
            runCurrent()
            source.value = 3
            runCurrent()
            assertEquals(listOf(0), seen)

            advanceTimeBy(1_001)
            runCurrent()
            assertEquals(listOf(0, 3), seen)
            job.cancel()
        }

    @Test
    fun theLastValueOfAFiniteFlowIsNeverDropped() =
        runTest {
            val values =
                flow {
                    emit(1)
                    delay(10)
                    emit(2)
                    delay(10)
                    emit(3)
                }.throttleLatest(1_000).toList()

            assertEquals(listOf(1, 3), values)
        }
}
