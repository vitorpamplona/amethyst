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
package com.vitorpamplona.amethyst.commons.model.localRelays

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class KeepLocalRelaysSyncedTest {
    @Test
    fun waitsForTheLocalRelayListThenChecksEveryInterval() =
        runTest {
            val active = MutableStateFlow<String?>("alice")
            val localRelays = MutableStateFlow<Set<String>>(emptySet())
            val syncs = mutableListOf<String>()

            val job =
                launch {
                    keepSynced(active, { localRelays }, { syncs.add(it) }, checkIntervalMs = 1_000)
                }
            runCurrent()
            assertEquals(emptyList(), syncs, "no sync while the list is still loading")

            localRelays.value = setOf("ws://127.0.0.1:4869")
            runCurrent()
            assertEquals(listOf("alice"), syncs, "syncs as soon as the list arrives")

            advanceTimeBy(1_001)
            assertEquals(listOf("alice", "alice"), syncs)

            localRelays.value = setOf("ws://127.0.0.1:4869", "ws://192.168.1.2:4869")
            runCurrent()
            assertEquals(2, syncs.size, "another relay in a non-empty list does not restart the loop")

            active.value = "bob"
            runCurrent()
            assertEquals(listOf("alice", "alice", "bob"), syncs, "a new account starts its own loop")

            active.value = null
            advanceTimeBy(5_000)
            assertEquals(3, syncs.size, "no account, no sync")
            job.cancel()
        }
}
