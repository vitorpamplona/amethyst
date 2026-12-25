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
package com.vitorpamplona.amethyst.commons.model

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ThreadReadHistoryTest {
    private fun tempHistory(maxEntries: Int = 200): ThreadReadHistory {
        val dir = createTempDirectory("thread-read-history-test")
        val file = dir.resolve("thread_read_history.preferences_pb").toString().toPath()
        val store = PreferenceDataStoreFactory.createWithPath(produceFile = { file })
        return ThreadReadHistory(store, maxEntries = maxEntries)
    }

    @Test
    fun firstOpenReturnsNullAndSubsequentOpenReturnsPreviousTimestamp() =
        runTest {
            val history = tempHistory()

            assertNull(history.snapshotAndMarkOpened("acctA", "root1", 100L))
            assertEquals(100L, history.snapshotAndMarkOpened("acctA", "root1", 250L))
            // Does not regress on small backward clock jitter.
            assertEquals(250L, history.snapshotAndMarkOpened("acctA", "root1", 200L))
            assertEquals(250L, history.snapshotAndMarkOpened("acctA", "root1", 300L))
            // Recovers if a past clock jump stored a far-future timestamp (> 24h ahead).
            assertNull(history.snapshotAndMarkOpened("acctA", "skewed", 200_000L))
            assertEquals(200_000L, history.snapshotAndMarkOpened("acctA", "skewed", 1_000L))
            assertEquals(1_000L, history.snapshotAndMarkOpened("acctA", "skewed", 1_050L))
        }

    @Test
    fun encodesAndDecodesAddressableIdsWithCommasAndPercentSequences() {
        val tricky = "30023:abc123:my,tag%2Cname"
        val encoded = ThreadReadHistory.encodeEntries(mapOf(tricky to 42L, "plain" to 99L))
        val decoded = ThreadReadHistory.decodeEntries(encoded)
        assertEquals(listOf(tricky to 42L, "plain" to 99L), decoded.entries.map { it.key to it.value })
    }

    @Test
    fun accountsAreIsolatedAndLruEvictsOldestEntries() =
        runTest {
            val history = tempHistory(maxEntries = 3)

            assertNull(history.snapshotAndMarkOpened("acctA", "r1", 10L))
            assertNull(history.snapshotAndMarkOpened("acctA", "r2", 20L))
            assertNull(history.snapshotAndMarkOpened("acctA", "r3", 30L))
            // Touch r1 so r2 becomes the least-recently opened entry.
            assertEquals(10L, history.snapshotAndMarkOpened("acctA", "r1", 40L))
            assertNull(history.snapshotAndMarkOpened("acctA", "r4", 50L))

            // r2 was evicted, r1 remains.
            assertNull(history.snapshotAndMarkOpened("acctA", "r2", 60L))
            assertEquals(40L, history.snapshotAndMarkOpened("acctA", "r1", 70L))

            // Different account is completely independent.
            assertNull(history.snapshotAndMarkOpened("acctB", "r1", 99L))
            assertEquals(99L, history.snapshotAndMarkOpened("acctB", "r1", 120L))
        }

    @Test
    fun decodeSkipsMalformedTokensAndCapsSize() {
        val decoded = ThreadReadHistory.decodeEntries("bad,a:10,:20,b:notanum,c:0,d:40,e:50", maxEntries = 2)
        assertEquals(listOf("d" to 40L, "e" to 50L), decoded.entries.map { it.key to it.value })
    }
}
