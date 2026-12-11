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

    @Test
    fun aSecondEditBuildsOnlyOnceTheFirstIsStored() =
        runTest {
            var clock = 100L
            val locks = ListEditLocks(nowSeconds = { clock }, sleep = { clock++ })
            val list = Any()
            val stored = mutableListOf<Int>()
            val signing = CompletableDeferred<Unit>()
            var secondSawStored = -1

            launch {
                locks.edit(list, build = {
                    signing.await()
                    version(1, clock)
                }, store = { stored.add(1) })
            }
            launch {
                locks.edit(list, build = {
                    secondSawStored = stored.size
                    version(2, clock)
                }, store = { stored.add(2) })
            }
            runCurrent()
            assertEquals(-1, secondSawStored, "the second edit waits while the first is with the signer")

            signing.complete(Unit)
            runCurrent()
            assertEquals(1, secondSawStored, "and then builds on the first one's result")
            assertEquals(listOf(1, 2), stored)
        }

    @Test
    fun anEditInTheSameSecondWaitsForTheNext() =
        runTest {
            var clock = 100L
            var slept = 0L
            val locks =
                ListEditLocks(nowSeconds = { clock }, sleep = {
                    slept += it
                    if (slept >= 300) clock = 101
                })
            val list = Any()

            val first = locks.edit(list, build = { version(1, clock) }, store = {})!!
            val second = locks.edit(list, build = { version(2, clock) }, store = {})!!

            assertTrue(second.createdAt > first.createdAt, "a tie would let NIP-01 drop either one")
            assertEquals(300, slept)
        }

    @Test
    fun anEditTyingAVersionFromElsewhereIsBuiltAgainInTheNextSecond() =
        runTest {
            var clock = 100L
            val locks = ListEditLocks(nowSeconds = { clock }, sleep = { clock = 101 })
            var builds = 0

            // The list arrived from a relay at 100, and the user edits it at 100.
            val edit = locks.edit("follows", build = { version(++builds, clock) }, previousCreatedAt = { 100L }, store = {})!!

            assertEquals(2, builds, "the tie would be dropped, so it is signed again")
            assertEquals(101, edit.createdAt)
        }

    @Test
    fun aVersionFromAClockFarAheadIsNotWaitedFor() =
        runTest {
            var clock = 100L
            val locks = ListEditLocks(nowSeconds = { clock }, sleep = { clock += 0 })
            var builds = 0

            locks.edit("follows", build = { version(++builds, clock) }, previousCreatedAt = { 500L }, store = {})

            assertEquals(1, builds, "no wait can beat it, so it is not signed twice")
        }

    @Test
    fun differentListsDoNotWaitForEachOther() =
        runTest {
            val locks = ListEditLocks(nowSeconds = { 100L }, sleep = { error("no wait across lists") })
            val signing = CompletableDeferred<Unit>()
            var otherDone = false

            launch { locks.edit("follows", build = { signing.await().let { version(1, 100) } }, store = {}) }
            launch {
                locks.edit("mutes", build = { version(2, 100) }, store = {})
                otherDone = true
            }
            runCurrent()

            assertTrue(otherDone, "a mute does not wait for a follow")
            signing.complete(Unit)
        }

    @Test
    fun nothingToChangeStoresNothing() =
        runTest {
            val locks = ListEditLocks(nowSeconds = { 100L }, sleep = { error("nothing was signed before") })
            var stored = false

            val result = locks.edit("follows", build = { null }, store = { stored = true })

            assertEquals(null, result)
            assertTrue(!stored)
        }
}
