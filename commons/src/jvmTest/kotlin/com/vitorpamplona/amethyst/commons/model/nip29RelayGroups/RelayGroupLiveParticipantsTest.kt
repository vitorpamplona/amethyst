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
package com.vitorpamplona.amethyst.commons.model.nip29RelayGroups

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.cache.LocalCacheHost
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupParticipantsEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * A group is LIVE only while its host relay's latest kind 39004 lists somebody: the `livekit` flag of
 * the 39000 only says that the group has a room.
 */
class RelayGroupLiveParticipantsTest {
    private val relaySelf = "aa".repeat(32)
    private val stranger = "b2".repeat(32)
    private val alice = "c3".repeat(32)
    private val bob = "d4".repeat(32)
    private val gid = "0123456789abcdef"
    private val relay = RelayUrlNormalizer.normalize("wss://groups.example.com")
    private val otherRelay = RelayUrlNormalizer.normalize("wss://other.example.com")

    private val cache =
        EventCache().apply {
            appHost =
                object : LocalCacheHost {
                    override val scope = CoroutineScope(Dispatchers.Unconfined)
                    override val isDebug = false
                    override val nip95Blobs = null
                    override val relayStats = null

                    override fun relaySelfPubKey(relay: NormalizedRelayUrl): HexKey = relaySelf
                }
        }

    private fun metadata(
        createdAt: Long,
        livekit: Boolean = true,
    ): GroupMetadataEvent {
        val tags = listOfNotNull(arrayOf("d", gid), arrayOf("name", "room"), if (livekit) arrayOf("livekit") else null).toTypedArray()
        return EventFactory.create(createdAt.toString(16).padStart(64, '0'), relaySelf, createdAt, GroupMetadataEvent.KIND, tags, "", "22".repeat(64)) as GroupMetadataEvent
    }

    private fun participants(
        createdAt: Long,
        vararg pubkeys: String,
        signer: String = relaySelf,
    ): GroupParticipantsEvent {
        val tags = (listOf(arrayOf("d", gid)) + pubkeys.map { arrayOf("participant", it) }).toTypedArray()
        return EventFactory.create(createdAt.toString(16).padStart(64, '1'), signer, createdAt, GroupParticipantsEvent.KIND, tags, "", "22".repeat(64)) as GroupParticipantsEvent
    }

    private fun channel() = cache.getRelayGroupChannelIfExists(GroupId(gid, relay))!!

    @Test
    fun aGroupThatOnlySupportsLivekitIsNotLive() {
        cache.justConsume(metadata(100), relay, true)
        assertTrue(channel().hasLivekit())
        assertFalse(channel().isLive())
    }

    @Test
    fun itIsLiveWhileTheRelaysLatestListNamesSomebody() {
        cache.justConsume(metadata(100), relay, true)

        cache.justConsume(participants(110, alice, bob), relay, true)
        assertEquals(setOf(alice, bob), channel().liveParticipants)
        assertTrue(channel().isLive())

        // The last one left: the relay publishes an empty list.
        cache.justConsume(participants(120), relay, true)
        assertFalse(channel().isLive())

        // An older list that arrives late doesn't bring the room back.
        cache.justConsume(participants(115, alice), relay, true)
        assertFalse(channel().isLive())
    }

    @Test
    fun aListThatCameBeforeTheMetadataCounts() {
        cache.justConsume(participants(110, alice), relay, true)
        assertFalse(channel().isLive())
        cache.justConsume(metadata(100), relay, true)
        assertTrue(channel().isLive())
    }

    @Test
    fun aGroupWhoseRoomWasTurnedOffIsNotLive() {
        cache.justConsume(metadata(100), relay, true)
        cache.justConsume(participants(110, alice), relay, true)
        cache.justConsume(metadata(120, livekit = false), relay, true)
        assertFalse(channel().isLive())
    }

    @Test
    fun aListTheRelayDidNotSignIsIgnored() {
        cache.justConsume(metadata(100), relay, true)
        cache.justConsume(participants(110, alice, signer = stranger), relay, true)
        assertFalse(channel().isLive())
    }

    @Test
    fun aListFromAnotherRelayDoesNotReachTheHostsGroup() {
        cache.justConsume(metadata(100), relay, true)
        cache.justConsume(participants(110, alice), otherRelay, true)
        assertFalse(channel().isLive())
        cache.justConsume(participants(120, alice), null, true)
        assertFalse(channel().isLive())
    }

    @Test
    fun aNewListEmitsSoRowsRecomposeAndARepeatedOneDoesNot() {
        cache.justConsume(metadata(100), relay, true)
        val flow = channel().flow().metadata.stateFlow
        val before = flow.value

        cache.justConsume(participants(110, alice), relay, true)
        val live = flow.value
        assertNotSame(before, live)

        cache.justConsume(participants(110, alice), relay, true)
        assertSame(live, flow.value)
    }
}
