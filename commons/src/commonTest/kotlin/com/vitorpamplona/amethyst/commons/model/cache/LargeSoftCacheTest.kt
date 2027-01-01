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
package com.vitorpamplona.amethyst.commons.model.cache

import com.vitorpamplona.amethyst.commons.util.WeakReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** What a sorted and an unsorted cache both answer, and the order only a sorted one keeps. */
class LargeSoftCacheTest {
    private class Value(
        val key: String,
    )

    // Held here: the cache holds its values weakly.
    private val held = (0 until 500).map { Value((it * 7919 % 500).toString().padStart(4, '0')) }

    private fun filled(sorted: Boolean) = LargeSoftCache<String, Value>(sorted).apply { held.forEach { put(it.key, it) } }

    private fun forBoth(check: (LargeSoftCache<String, Value>) -> Unit) = listOf(true, false).forEach { check(filled(it)) }

    @Test
    fun everyValueIsFoundByKeyAndWalkedOnce() =
        forBoth { cache ->
            assertEquals(held.size, cache.size())
            held.forEach { assertSame(it, cache.get(it.key)) }
            assertNull(cache.get("nope"))

            val walked = ArrayList<Value>()
            cache.forEach { key, value -> walked.add(value).also { assertEquals(key, value.key) } }
            assertEquals(held.size, walked.size)
            assertEquals(held.toSet(), walked.toSet())
            assertEquals(held.map { it.key }.toSet(), cache.keys().toSet())
            assertEquals(held.filter { it.key < "0100" }.toSet(), cache.filterIntoSet { key, _ -> key < "0100" })
        }

    @Test
    fun getOrCreateBuildsOnceAndRemoveForgets() =
        forBoth { cache ->
            val first = cache.getOrCreate("new") { Value(it) }
            assertSame(first, cache.getOrCreate("new") { Value(it) })

            cache.remove("new")
            assertFalse(cache.containsKey("new"))
            assertNotSame(first, cache.getOrCreate("new") { Value(it) })
        }

    @Test
    fun removeIfKeepsAReplacedValue() =
        forBoth { cache ->
            val key = held.first().key
            assertFalse(cache.removeIf(key, WeakReference(held.last())))
            assertSame(held.first(), cache.get(key))

            cache.cleanUp()
            assertEquals(held.size, cache.size())
        }

    @Test
    fun aSortedCacheWalksInKeyOrderAndScansRanges() {
        val cache = filled(sorted = true)
        val keys = held.map { it.key }.sorted()
        assertEquals(keys, cache.map { key, _ -> key })
        assertEquals(keys.filter { it in "0100".."0199" }, cache.map("0100", "0199") { key, _ -> key })
        assertTrue(cache.keys().toList() == keys)
    }
}
