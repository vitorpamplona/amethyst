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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.cli.commands.AccountSync
import com.vitorpamplona.amethyst.cli.commands.settled
import com.vitorpamplona.amethyst.cli.secrets.SecretStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AccountSyncTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun dataDir(): DataDir {
        val root = tmp.newFolder()
        return DataDir(root, root.resolve("events"), "test", SecretStore.from("plaintext", null))
    }

    @Test
    fun aFinalValueSettlesAtOnce() =
        runBlocking {
            val flow = MutableStateFlow(3)
            val start = System.currentTimeMillis()
            assertEquals(3, flow.settled { it == 3 })
            assertTrue(System.currentTimeMillis() - start < 200, "took ${System.currentTimeMillis() - start} ms")
        }

    @Test
    fun withoutAFinalTestItWaitsOutTheQuietWindow() =
        runBlocking {
            val flow = MutableStateFlow(3)
            val start = System.currentTimeMillis()
            assertEquals(3, flow.settled(quietMs = 300))
            assertTrue(System.currentTimeMillis() - start >= 300)
        }

    @Test
    fun relayListFiltersAreChunked() {
        val authors = (0 until 1_201).map { it.toString().padStart(64, '0') }
        val filters = AccountSync.relayListFilters(authors)
        assertEquals(listOf(500, 500, 201), filters.map { it.authors!!.size })
        assertEquals(authors.toSet(), filters.flatMap { it.authors!! }.toSet())
    }

    @Test
    fun aMissIsSkippedForADayThenAskedAgain() {
        val dir = dataDir()
        val a = "a".repeat(64)
        val b = "b".repeat(64)
        RelayListMisses.record(dir, missing = listOf(a, b), found = emptyList(), now = 1_000)
        assertEquals(setOf(a, b), RelayListMisses.fresh(dir, now = 1_000 + RelayListMisses.TTL_SECS - 1))
        assertEquals(emptySet(), RelayListMisses.fresh(dir, now = 1_000 + RelayListMisses.TTL_SECS))
        // A follow whose list was found stops being a miss.
        RelayListMisses.record(dir, missing = emptyList(), found = listOf(a), now = 2_000)
        assertEquals(setOf(b), RelayListMisses.fresh(dir, now = 2_000))
    }
}
