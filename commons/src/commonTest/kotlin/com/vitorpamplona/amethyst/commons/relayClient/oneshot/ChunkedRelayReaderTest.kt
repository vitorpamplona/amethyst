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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ChunkedRelayReaderTest {
    private val live = RelayUrlNormalizer.normalize("wss://live.example")
    private val dead = RelayUrlNormalizer.normalize("wss://dead.example")

    /** One after the other, each chunk waited for the dead relay: 40 of them took 8 minutes. */
    @Test
    fun aSilentRelayCostsItsTimeoutOnce() =
        runTest {
            val reader = ChunkedRelayReader(setOf(live, dead))
            val askedOfDead = ArrayList<Int>()
            val chunks = List(40) { i -> listOf(Filter(limit = i)) }
            reader.read(chunks) { asked: Map<NormalizedRelayUrl, List<Filter>> ->
                assertTrue(live in asked)
                if (dead in asked) {
                    askedOfDead += asked.getValue(dead).single().limit!!
                    delay(12_000)
                    reader.giveUpOn(dead)
                } else {
                    delay(10)
                }
                emptyList()
            }
            assertEquals(4, askedOfDead.size)
            assertEquals(setOf(dead), reader.gaveUpOn)
            assertEquals(setOf(live), reader.answering)
            assertTrue(currentTime < 13_000, "took $currentTime ms")

            // The next page of the same command doesn't start over.
            reader.read(chunks) { asked ->
                assertEquals(setOf(live), asked.keys)
                emptyList()
            }
        }
}
