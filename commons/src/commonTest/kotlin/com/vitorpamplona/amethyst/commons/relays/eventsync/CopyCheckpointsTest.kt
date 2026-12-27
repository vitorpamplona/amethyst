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

import com.vitorpamplona.amethyst.commons.util.deleteRecursivelyQuietly
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.amethyst.commons.util.platformTempDirectory
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import okio.Path
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class CopyCheckpointsTest {
    private val a = NormalizedRelayUrl("wss://a.example/")
    private val b = NormalizedRelayUrl("wss://b.example/")
    private val one = NormalizedRelayUrl("wss://one.example/")
    private val two = NormalizedRelayUrl("wss://two.example/")
    private val me = "a".repeat(64)

    private val checkpoint =
        CopyCheckpoint(
            spec = CopySpec(me, listOf(a, b), CopyTargets(authored = setOf(one), mentions = setOf(one, two), dms = setOf(two)), kinds = listOf(1, 7), since = 5, until = 99),
            positions =
                mapOf(
                    CopyLane(CopyWalk.AUTHORED, a, one) to 50L,
                    CopyLane(CopyWalk.AUTHORED, b, one) to CopyProgress.DONE,
                    CopyLane(CopyWalk.TAGGED, b, two) to 70L,
                ),
            followsLists = true,
        )

    private val files = platformFileSystem
    private val root: Path = platformTempDirectory / "CopyCheckpointsTest-${Random.nextLong().toULong()}"
    private val file = root / "relay_sync" / "me.json"

    @AfterTest
    fun cleanUp() {
        files.deleteRecursivelyQuietly(root)
    }

    @Test
    fun itComesBackAsItWasSaved() {
        val store = FileCopyCheckpoints(file)
        assertNull(store.load())
        store.save(checkpoint)
        assertEquals(checkpoint, FileCopyCheckpoints(file).load())
        store.clear()
        assertFalse(files.exists(file))
        assertNull(store.load())
        store.clear()
    }

    @Test
    fun aBrokenFileIsNoCheckpoint() {
        files.createDirectories(file.parent!!)
        files.write(file) { writeUtf8("{\"pubKey\":") }
        assertNull(FileCopyCheckpoints(file).load())
    }

    @Test
    fun aTargetThatTakesMoreThanItDidStartsOver() {
        val three = NormalizedRelayUrl("wss://three.example/")
        // Two now also takes what the user wrote; it always took both kinds of mentions.
        val more = CopyTargets(authored = setOf(one, two), mentions = setOf(two), dms = setOf(two, three))
        assertEquals(checkpoint.positions, checkpoint.positionsFor(more))

        // One is gone, and two was no inbox before.
        val was = checkpoint.copy(spec = checkpoint.spec.copy(targets = CopyTargets(authored = setOf(one), dms = setOf(two))))
        assertEquals(emptyMap(), was.positionsFor(CopyTargets(authored = setOf(two), mentions = setOf(two), dms = setOf(two))))
    }
}
