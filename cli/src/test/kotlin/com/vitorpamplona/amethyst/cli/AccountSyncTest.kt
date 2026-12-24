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
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DONE_REASON_EOSE
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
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
            var asked = 0
            assertEquals(
                3,
                flow.settled {
                    asked++
                    it == 3
                },
            )
            // Asked once, about the value it started with: no poll, no quiet window.
            assertEquals(1, asked, "polled $asked times before returning a final value")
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

    private val relayA = RelayUrlNormalizer.normalizeOrNull("ws://127.0.0.1:1/")!!
    private val relayB = RelayUrlNormalizer.normalizeOrNull("ws://127.0.0.1:2/")!!

    private fun relayList(author: String) = Event("0".repeat(64), author, 1, AdvertisedRelayListEvent.KIND, emptyArray(), "", "0".repeat(128))

    @Test
    fun noMissIsRecordedWhenNoRelayAnswered() {
        val a = "a".repeat(64)
        val b = "b".repeat(64)
        val queried = listOf(relayA, relayB).associateWith { AccountSync.relayListFilters(listOf(a, b)) }
        // Undialable (AMY_LOCAL_ONLY), offline or timed out: no relay reached EOSE.
        val (missed, found) = AccountSync.relayListOutcome(queried, FetchAllResult(emptyList(), emptyMap(), setOf(relayA, relayB)))
        assertEquals(emptySet(), missed)
        assertEquals(emptySet(), found)
        // A relay that refused is not an answer either.
        val refused = AccountSync.relayListOutcome(queried, FetchAllResult(emptyList(), mapOf(relayA to "cannot:refused"), setOf(relayB)))
        assertEquals(emptySet(), refused.first)
    }

    @Test
    fun aRelayThatAnsweredRecordsTheListLessFollows() {
        val a = "a".repeat(64)
        val b = "b".repeat(64)
        val queried = listOf(relayA, relayB).associateWith { AccountSync.relayListFilters(listOf(a, b)) }
        val result = FetchAllResult(listOf(relayB to relayList(a)), mapOf(relayA to DONE_REASON_EOSE), setOf(relayB))
        val (missed, found) = AccountSync.relayListOutcome(queried, result)
        assertEquals(setOf(b), missed)
        assertEquals(setOf(a), found)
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
