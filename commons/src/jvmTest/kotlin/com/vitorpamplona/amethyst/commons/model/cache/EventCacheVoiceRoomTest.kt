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

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class EventCacheVoiceRoomTest {
    private val author = "a".repeat(64)
    private val hostB = "b".repeat(64)
    private val hostC = "c".repeat(64)
    private val outsider = "d".repeat(64)

    private fun room(
        time: Long,
        title: String,
        status: String,
        tag: String = "title",
        dTag: String = "room",
        host: String? = null,
        relays: List<String> = emptyList(),
    ) = MeetingSpaceEvent(
        id = time.toString().padStart(64, '0'),
        pubKey = author,
        createdAt = time,
        tags =
            listOfNotNull(
                arrayOf("d", dTag),
                arrayOf(tag, title),
                arrayOf("status", status),
                host?.let { arrayOf("p", it, "", "Host") },
                relays.takeIf { it.isNotEmpty() }?.let { arrayOf("relays", *it.toTypedArray()) },
            ).toTypedArray(),
        content = "",
        sig = "0".repeat(128),
    )

    @Test
    fun endedAnnouncementAlonePopulatesAnEmptyChat() {
        val cache = EventCache()
        val ended = room(100, "Room 18", "ended")
        cache.justConsume(ended, null, true)
        val channel = cache.getOrCreateLiveChannel(ended.address())
        assertEquals("Room 18", channel.toBestDisplayName())
        assertEquals(ended.id, channel.infoNote?.event?.id)
        assertEquals(ended.pubKey, channel.creator?.pubkeyHex)
        assertEquals(ended.address(), channel.address())
        assertEquals(MeetingSpaceEvent.KIND, channel.toATag().kind)
        assertNull(channel.info)
    }

    @Test
    fun channelOpenedBeforeAnnouncementKeepsTheNewestTitleAfterEnding() {
        val cache = EventCache()
        val live = room(100, "Original", "live", "room")
        val channel = cache.getOrCreateLiveChannel(live.address())
        cache.justConsume(live, null, true)
        assertEquals("Original", channel.toBestDisplayName())
        val ended = room(200, "Final title", "ended")
        cache.justConsume(ended, null, true)
        cache.justConsume(live, null, true)
        assertEquals("Final title", channel.toBestDisplayName())
        assertEquals(ended.id, channel.infoNote?.event?.id)
    }

    @Test
    fun taggedHostIsVouchedForButTheAuthorIsTheHost() {
        val cache = EventCache()
        val closed = room(100, "Spec room", "closed", tag = "room", host = hostB)
        cache.justConsume(closed, null, true)
        val channel = cache.getOrCreateLiveChannel(closed.address())
        assertEquals("Spec room", channel.toBestDisplayName())
        assertEquals(author, channel.creator?.pubkeyHex)
        assertTrue(hostB in channel.participantKeys())
        assertFalse(outsider in channel.participantKeys())
        assertNull(channel.info)
    }

    @Test
    fun replacingTheTaggedHostUpdatesParticipantsAndKeepsTheAuthorAsHost() {
        val cache = EventCache()
        val first = room(100, "Room", "live", host = hostB)
        cache.justConsume(first, null, true)
        val channel = cache.getOrCreateLiveChannel(first.address())
        val second = room(200, "Room", "ended", host = hostC)
        cache.justConsume(second, null, true)
        assertEquals(author, channel.creator?.pubkeyHex)
        assertTrue(hostC in channel.participantKeys())
        assertFalse(hostB in channel.participantKeys())
    }

    @Test
    fun relayEchoOfTheCurrentVersionDoesNotNotifyMetadataAgain() {
        val cache = EventCache()
        val ended = room(100, "Room", "ended", host = hostB)
        cache.justConsume(ended, null, true)
        val channel = cache.getOrCreateLiveChannel(ended.address())
        val metadata = channel.flow().metadata.stateFlow
        val before = metadata.value
        cache.justConsume(ended, null, true)
        assertSame(before, metadata.value)
        cache.justConsume(room(200, "Room v2", "ended", host = hostB), null, true)
        assertNotSame(before, metadata.value)
        assertEquals("Room v2", channel.toBestDisplayName())
    }

    @Test
    fun announcedRelaysComeFirstAndKeepTheRelaysTheChatWasSeenOn() {
        val cache = EventCache()
        val seen = NormalizedRelayUrl("wss://seen.example.com/")
        val announced = NormalizedRelayUrl("wss://announced.example.com/")
        val live = room(100, "Room", "live", relays = listOf(announced.url))
        val channel = cache.getOrCreateLiveChannel(live.address())
        channel.addRelay(seen)
        assertEquals(listOf(seen), channel.relays().toList())
        cache.justConsume(live, null, true)
        assertEquals(listOf(announced, seen), channel.relays().toList())
        assertEquals(announced, channel.relayHintUrl())
    }

    @Test
    fun longDTagFallsBackToNeventInBothCitationPaths() {
        val cache = EventCache()
        val longRoom = room(100, "Long", "ended", dTag = "x".repeat(256))
        cache.justConsume(longRoom, null, true)
        val channel = cache.getOrCreateLiveChannel(longRoom.address())
        assertTrue(channel.toNAddr().startsWith("nevent1"), channel.toNAddr())
        assertTrue(channel.toNostrUri().startsWith("nostr:nevent1"), channel.toNostrUri())
    }
}
