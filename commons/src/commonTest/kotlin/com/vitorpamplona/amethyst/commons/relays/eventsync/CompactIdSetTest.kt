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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CompactIdSetTest {
    private fun id(n: Int) =
        (n * 0x9E3779B97F4A7C15uL.toLong())
            .toULong()
            .toString(16)
            .padStart(16, '0')
            .repeat(4)

    @Test
    fun remembersEveryIdAcrossGrowth() {
        val set = CompactIdSet()
        val ids = (1..20_000).map(::id)
        ids.forEach { assertTrue(set.add(it)) }
        assertEquals(ids.size, set.size())
        ids.forEach {
            assertTrue(it in set)
            assertFalse(set.add(it), "added twice")
        }
        assertFalse(id(20_001) in set)
        assertEquals(ids.size, set.size())
    }

    @Test
    fun tellsApartIdsThatDifferInEitherHalf() {
        val set = CompactIdSet()
        val zeros = "0".repeat(64)
        val low = "0".repeat(31) + "2" + "0".repeat(32)
        val high = "2" + "0".repeat(63)
        listOf(zeros, low, high).forEach {
            assertFalse(it in set)
            assertTrue(set.add(it))
            assertTrue(it in set)
        }
        assertEquals(3, set.size())
    }

    @Test
    fun takesAnIdThatIsNotHex() {
        val set = CompactIdSet()
        listOf("", "not an id", "\u00e9".repeat(64)).forEach {
            set.add(it)
            assertTrue(it in set)
        }
    }
}
