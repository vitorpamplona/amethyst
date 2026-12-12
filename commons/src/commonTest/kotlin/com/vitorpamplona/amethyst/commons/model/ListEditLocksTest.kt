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

import com.vitorpamplona.quartz.nip01Core.core.Event
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ListEditLocksTest {
    private fun version(
        n: Int,
        createdAt: Long,
    ) = Event(
        id = n.toString().padStart(64, '0'),
        pubKey = "a".repeat(64),
        createdAt = createdAt,
        kind = 3,
        tags = emptyArray(),
        content = "",
        sig = "0".repeat(128),
    )

    /** A clock at second 100 that moves with the test's virtual time. */
    private fun TestScope.clock(): () -> Long = { 100L + testScheduler.currentTime / 1000 }

    @Test
    fun aSecondEditBuildsOnlyOnceTheFirstIsStored() =
        runTest {
            val now = clock()
            val locks = ListEditLocks(nowSeconds = now)
            val list = Any()
            val stored = mutableListOf<Int>()
            val signing = CompletableDeferred<Unit>()
            var secondSawStored = -1

            launch {
                locks.edit(list, build = {
                    signing.await()
                    version(1, now())
                }, store = { stored.add(1) })
            }
            launch {
                locks.edit(list, build = {
                    secondSawStored = stored.size
                    version(2, now())
                }, store = { stored.add(2) })
            }
            runCurrent()
            assertEquals(-1, secondSawStored, "the second edit waits while the first is with the signer")

            signing.complete(Unit)
            advanceUntilIdle()
            assertEquals(1, secondSawStored, "and then builds on the first one's result")
            assertEquals(listOf(1, 2), stored)
        }

    @Test
    fun anEditInTheSameSecondWaitsForTheNext() =
        runTest {
            val now = clock()
            val locks = ListEditLocks(nowSeconds = now)
            val list = Any()

            val first = locks.edit(list, build = { version(1, now()) }, store = {})!!
            val second = locks.edit(list, build = { version(2, now()) }, store = {})!!

            assertTrue(second.createdAt > first.createdAt, "a tie would let NIP-01 drop either one")
            assertEquals(1000, testScheduler.currentTime, "it waited out the first one's second")
        }

    @Test
    fun anEditTyingAVersionFromElsewhereIsSignedAgainPastIt() =
        runTest {
            val now = clock()
            val locks = ListEditLocks(nowSeconds = now)
            var builds = 0
            var restampedAt = -1L

            // The list arrived from a relay at 100, and the user edits it at 100.
            val edit =
                locks.edit(
                    "follows",
                    build = { version(++builds, now()) },
                    previousCreatedAt = { 100L },
                    restamp = { event, createdAt ->
                        restampedAt = createdAt
                        version(99, createdAt)
                    },
                    store = {},
                )!!

            assertEquals(1, builds, "the version is signed again, not built again")
            assertEquals(101, restampedAt)
            assertEquals(101, edit.createdAt)
        }

    @Test
    fun aVersionFromAClockFarAheadIsSteppedPastNotLost() =
        runTest {
            val now = clock()
            val locks = ListEditLocks(nowSeconds = now)

            // Stamped by a device whose clock runs 400 s ahead: a version at 100 would lose to it.
            val edit =
                locks.edit(
                    "follows",
                    build = { version(1, now()) },
                    previousCreatedAt = { 500L },
                    restamp = { _, createdAt -> version(2, createdAt) },
                    store = {},
                )!!

            assertEquals(501, edit.createdAt, "the edit must supersede what relays hold")
            assertEquals(0, testScheduler.currentTime, "no wait can beat it, so none is made")
        }

    @Test
    fun differentListsDoNotWaitForEachOther() =
        runTest {
            val locks = ListEditLocks(nowSeconds = clock())
            val signing = CompletableDeferred<Unit>()
            var otherDone = false

            launch { locks.edit("follows", build = { signing.await().let { version(1, 100) } }, store = {}) }
            launch {
                locks.edit("mutes", build = { version(2, 100) }, store = {})
                otherDone = true
            }
            runCurrent()

            assertTrue(otherDone, "a mute does not wait for a follow")
            assertEquals(0, testScheduler.currentTime)
            signing.complete(Unit)
        }

    @Test
    fun nothingToChangeStoresNothing() =
        runTest {
            val locks = ListEditLocks(nowSeconds = clock())
            var stored = false

            val result = locks.edit("follows", build = { null }, store = { stored = true })

            assertEquals(null, result)
            assertTrue(!stored)
        }
}
