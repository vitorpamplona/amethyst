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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityListEntry
import com.vitorpamplona.quartz.concord.cord02Community.PrivateChannelKey
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChannelKeyring
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A stale store must not roll the Community List back, nor a stale List the store (CORD-02 §8). */
class ConcordListMergeTest {
    private val ch = "0c".repeat(32)
    private val oldKey = "10".repeat(32)
    private val newKey = "11".repeat(32)

    private fun entry(
        epoch: Long,
        channels: List<PrivateChannelKey> = emptyList(),
        controlRoot: String? = null,
    ) = ConcordCommunityListEntry(
        id = "aa".repeat(32),
        owner = "bb".repeat(32),
        ownerSalt = "cc".repeat(32),
        root = "0$epoch".repeat(32),
        rootEpoch = epoch,
        controlPk = "d$epoch".repeat(32),
        controlRoot = controlRoot,
        privateChannels = channels,
        relays = listOf("wss://relay.example"),
        name = "W",
        addedAt = 5L,
    )

    @Test
    fun theHigherRootEpochWinsFromEitherSideAndTheOtherRootStaysHeld() {
        val stale = entry(0, controlRoot = "ee".repeat(32))
        val current = entry(3)
        for (merged in listOf(ConcordListMerge.merge(stale, current), ConcordListMerge.merge(current, stale))) {
            assertEquals(3L, merged.rootEpoch)
            assertEquals(current.root, merged.root)
            // A control key of another epoch derives another plane: never carried over.
            assertNull(merged.controlRoot)
            assertEquals(listOf(0L to stale.root), merged.heldRoots.map { it.epoch to it.key })
        }
    }

    @Test
    fun withinOneEpochTheMissingControlKeyIsFilledAndNoRootIsBanked() {
        val merged = ConcordListMerge.merge(entry(2), entry(2, controlRoot = "ee".repeat(32)))
        assertEquals("ee".repeat(32), merged.controlRoot)
        assertEquals(emptyList(), merged.heldRoots)
    }

    @Test
    fun eachChannelKeepsItsHighestEpochAndTheOlderKeyAsHistory() {
        // The stale side has the newer root here: the channel is judged on its own.
        val merged = ConcordListMerge.merge(entry(0, listOf(PrivateChannelKey(ch, newKey, 1, "vault"))), entry(3, listOf(PrivateChannelKey(ch, oldKey, 0, "vault"))))
        assertEquals(newKey, ConcordChannelKeyring.heldKey(merged, ch)?.key)
        assertEquals(listOf(oldKey), ConcordChannelKeyring.historicalKeys(merged, ch).map { it.key })
    }

    @Test
    fun aChannelOneSideWasCutFromDoesNotComeBack() {
        val cut = ConcordChannelKeyring.withoutChannel(entry(0, listOf(PrivateChannelKey(ch, oldKey, 0))), ch, 1)
        assertNull(ConcordChannelKeyring.heldKey(ConcordListMerge.merge(cut, entry(0, listOf(PrivateChannelKey(ch, oldKey, 0)))), ch))
    }
}
