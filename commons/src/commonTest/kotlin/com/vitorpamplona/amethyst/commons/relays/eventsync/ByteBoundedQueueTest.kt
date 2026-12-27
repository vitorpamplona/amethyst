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
package com.vitorpamplona.amethyst.commons.relays.eventsync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ByteBoundedQueueTest {
    private fun queue(
        items: Int = 100,
        bytes: Long = 10,
    ) = ByteBoundedQueue<String>(items, bytes) { it.length.toLong() }

    @Test
    fun isFullAtEitherLimit() {
        val byBytes = queue()
        assertTrue(byBytes.trySend("123456"))
        assertFalse(byBytes.trySend("12345"))
        assertTrue(byBytes.trySend("1234"))
        assertEquals("123456", byBytes.tryReceive())
        assertTrue(byBytes.trySend("12345"))

        val byItems = queue(items = 1)
        assertTrue(byItems.trySend("1"))
        assertFalse(byItems.trySend("1"))
        assertEquals("1", byItems.tryReceive())
        assertTrue(byItems.trySend("1234567890"), "a refused item left its bytes behind")
    }

    @Test
    fun anItemLargerThanTheLimitPassesAlone() {
        val queue = queue()
        assertTrue(queue.trySend("x".repeat(50)))
        assertFalse(queue.trySend("1"))
    }

    @Test
    fun aSenderWaitsForRoomAndKeepsTheOrder() =
        runTest {
            val queue = queue()
            val sent = (1..50).map { "event $it" }
            launch {
                sent.forEach { queue.send(it) }
                queue.close()
            }
            val got = mutableListOf<String>()
            while (true) got += queue.receiveOrNull() ?: break
            assertEquals(sent, got)
            assertNull(queue.receiveOrNull())
        }

    @Test
    fun aWaitingSenderEndsWhenTheReceiverIsGone() =
        runTest {
            val queue = queue()
            val sending =
                async {
                    try {
                        repeat(2) { queue.send("123456789") }
                        false
                    } catch (e: CancellationException) {
                        true
                    }
                }
            runCurrent()
            queue.cancel()
            assertTrue(sending.await())
        }
}
