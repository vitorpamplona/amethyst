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

import java.lang.ref.WeakReference
import kotlin.test.Test
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LargeSoftCacheCollectedEntryTest {
    // On its own, so that no frame of the test still holds the object.
    private fun store(cache: LargeSoftCache<String, Any>): WeakReference<Any> {
        val theirs = Any()
        cache.put("id", theirs)
        return WeakReference(theirs)
    }

    /** Another thread stored its own object while ours was built, and nothing held on to it. */
    private fun storeAndLose(cache: LargeSoftCache<String, Any>) {
        val lost = store(cache)
        repeat(100) {
            if (lost.get() == null) return
            System.gc()
            Thread.sleep(10)
        }
        assertTrue(lost.get() == null, "the collector never took the other object")
    }

    @Test
    fun anObjectItHandsOutIsTheOneItKeeps() {
        for (sorted in listOf(false, true)) {
            val cache = LargeSoftCache<String, Any>(sorted)
            val mine =
                cache.getOrCreate("id") {
                    storeAndLose(cache)
                    Any()
                }
            assertSame(mine, cache.getOrCreate("id") { Any() }, "sorted=$sorted")
        }
    }
}
