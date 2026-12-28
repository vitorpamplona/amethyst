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
package com.vitorpamplona.amethyst.commons.nests

import com.vitorpamplona.amethyst.commons.nests.actions.NestTemplates
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.tags.StatusTag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The audio-room events the app's nest screens and `amy nest` both build. */
class NestTemplatesTest {
    private val host = "1".repeat(64)
    private val speaker = "2".repeat(64)
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://relay.example.com")!!
    private val room = NestTemplates.Room(name = " Talk ", summary = " ", serviceUrl = "https://moq.example.com/", endpointUrl = "https://moq.example.com/x/")

    private fun signedRoom(vararg extra: Array<String>) =
        MeetingSpaceEvent(
            "a".repeat(64),
            host,
            100,
            arrayOf(
                arrayOf("d", "room1"),
                arrayOf("room", "Talk"),
                arrayOf("status", "live"),
                arrayOf("service", "https://moq.example.com"),
                arrayOf("endpoint", "https://moq.example.com/x"),
                arrayOf("p", host, "", "host"),
                arrayOf("p", speaker, "", "speaker"),
                arrayOf("relays", relay.url),
                arrayOf("starts", "1700000000"),
            ) + extra,
            "",
            "0".repeat(128),
        )

    @Test
    fun aNewRoomIsLiveUnlessScheduled() {
        val live = NestTemplates.create(room, host, listOf(relay))
        assertEquals("live", live.tags.first { it[0] == "status" }[1])
        assertEquals("Talk", live.tags.first { it[0] == "title" }[1])
        assertEquals("https://moq.example.com", live.tags.first { it[0] == "auth" }[1])
        assertTrue(live.tags.none { it[0] == "summary" })
        assertTrue(live.tags.any { it[0] == "relays" && relay.url in it })
        val planned = NestTemplates.create(room, host, emptyList(), startsAt = 1_900_000_000)
        assertEquals("planned", planned.tags.first { it[0] == "status" }[1])
        assertEquals("1900000000", planned.tags.first { it[0] == "starts" }[1])
    }

    @Test
    fun problemsAreFoundBeforeSigning() {
        assertEquals(NestTemplates.Problem.NO_NAME, NestTemplates.problem(room.copy(name = " ")))
        assertEquals(NestTemplates.Problem.SERVICE_NOT_HTTP, NestTemplates.problem(room.copy(serviceUrl = "moq.example.com")))
        assertEquals(NestTemplates.Problem.START_IN_PAST, NestTemplates.problem(room, startsAt = 10, now = 20))
        assertNull(NestTemplates.problem(room))
    }

    @Test
    fun closingKeepsEverythingButTheStatus() {
        val closed = NestTemplates.close(signedRoom())
        assertEquals(StatusTag.STATUS.ENDED.code, closed.tags.first { it[0] == "status" }[1])
        assertEquals("room1", closed.tags.first { it[0] == "d" }[1])
        // The edit used to drop these: the room's relays and its scheduled start.
        assertTrue(closed.tags.any { it[0] == "relays" && relay.url in it })
        assertEquals("1700000000", closed.tags.first { it[0] == "starts" }[1])
        assertEquals(
            setOf(host, speaker),
            closed.tags
                .filter { it[0] == "p" }
                .map { it[1] }
                .toSet(),
        )
        assertTrue(closed.createdAt > 100)
    }

    @Test
    fun presenceNamesTheRoom() {
        val presence = NestTemplates.presence(signedRoom(), handRaised = true)
        assertEquals("30312:$host:room1", presence.tags.first { it[0] == "a" }[1])
        assertTrue(presence.tags.any { it[0] == "hand" && it[1] == "1" } || presence.tags.any { it.contains("hand") })
    }

    @Test
    fun aRoomReactionMayRepeatAndReadsCustomEmoji() {
        val target = EventHintBundle<Event>(signedRoom())
        val first = NestTemplates.reactAllowingRepeat(target, "\uD83D\uDD25")
        val second = NestTemplates.reactAllowingRepeat(target, "\uD83D\uDD25")
        assertEquals(first.content, second.content)
        val custom = NestTemplates.reactAllowingRepeat(target, ":party:https://example.com/party.png")
        assertEquals(":party:", custom.content)
        assertNotNull(custom.tags.firstOrNull { it[0] == "emoji" })
    }

    @Test
    fun anEditKeepsForeignTagsAndIsAlwaysNewer() {
        val room = signedRoom(arrayOf("color", "gradient", "#fff"))
        val template = NestTemplates.edit(room, NestTemplates.roomOf(room).copy(name = "New"), StatusTag.STATUS.LIVE)
        assertTrue(template.createdAt > room.createdAt)
        assertTrue(template.tags.any { it.toList() == listOf("color", "gradient", "#fff") })
        assertEquals("New", template.tags.single { it[0] == "title" }[1])
        assertEquals(listOf(host, speaker), template.tags.filter { it[0] == "p" }.map { it[1] })
    }

    @Test
    fun leavingTakesTheHandDownAndLeavesTheStage() {
        val template = NestTemplates.leave(signedRoom())
        for (tag in listOf("hand", "publishing", "onstage")) assertEquals("0", template.tags.single { it[0] == tag }[1], tag)
    }
}
