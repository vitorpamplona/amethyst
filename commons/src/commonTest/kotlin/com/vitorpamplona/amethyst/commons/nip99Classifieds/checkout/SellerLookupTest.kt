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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class SellerLookupTest {
    @Test
    fun aSilentRelayHoldsBackNothingButItself() =
        runTest {
            val known = mutableSetOf("silent", "index")
            val answered = ArrayList<Pair<String, Long>>()
            askAndFollow(5_000, { known.toSet() }) { relay ->
                if (relay == "silent") awaitCancellation()
                delay(300)
                answered += relay to currentTime
                if (relay == "index") known += "theirs"
                if (relay == "theirs") known += "app"
            }
            assertEquals(listOf("index" to 300L, "theirs" to 600L, "app" to 900L), answered)
            assertEquals(5_000, currentTime)
        }

    @Test
    fun itEndsWithTheLastAnswerAndAsksEachOnce() =
        runTest {
            val asked = ArrayList<Int>()
            askAndFollow(5_000, { setOf(1, 2, 3) }) {
                asked += it
                delay(it * 100L)
            }
            assertEquals(listOf(1, 2, 3), asked)
            assertEquals(300, currentTime)
        }
}
