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
package com.vitorpamplona.amethyst.commons.chats.privateDM.rooms

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The Messages screen's rooms, from the messages a one-shot reader opened. */
class DmRoomsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val keyPair = KeyPair()
    private val me = keyPair.pubKey.toHexKey()
    private val friend = KeyPair().pubKey.toHexKey()
    private val stranger = KeyPair().pubKey.toHexKey()
    private val account = testAccount(AccountSettings(keyPair), NostrSignerInternal(keyPair), MuteSetScreenHarness.RecordingClient(scope = scope), scope)

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun message(
        from: HexKey,
        to: List<HexKey>,
        text: String,
        at: Long,
    ): Event = RumorAssembler.assembleRumor(from, ChatMessageEvent.build(text, to.map { PTag(it) }, createdAt = at))

    @Test
    fun oneRoomPerSetOfPeopleNewestFirst() {
        val events =
            listOf(
                message(friend, listOf(me), "hi", NOW),
                message(me, listOf(friend), "hey", NOW + 1),
                message(friend, listOf(me, stranger), "all of us", NOW + 5),
            )
        val rooms = account.dmRooms(events)
        assertEquals(listOf(setOf(friend, stranger), setOf(friend)), rooms.map { it.key.users.toSet() })
        assertEquals(listOf(1, 2), rooms.map { it.messages })
    }

    @Test
    fun unreadStopsAtOurOwnLastMessageAndAtTheMarker() {
        val events =
            listOf(
                message(friend, listOf(me), "1", NOW),
                message(me, listOf(friend), "2", NOW + 1),
                message(friend, listOf(me), "3", NOW + 2),
                message(friend, listOf(me), "4", NOW + 3),
            )
        val room = account.dmRooms(events).single()
        assertEquals(2, room.unread)
        account.markDmRoomAsRead(room)
        assertEquals(0, account.dmRooms(events).single().unread)
    }

    @Test
    fun aRoomWeWroteInIsKnownAndAStrangersIsARequest() {
        val rooms =
            account.dmRooms(
                listOf(
                    message(stranger, listOf(me), "buy this", NOW),
                    message(me, listOf(friend), "hey", NOW + 1),
                ),
            )
        assertTrue(rooms.single { friend in it.key.users }.known)
        assertFalse(rooms.single { stranger in it.key.users }.known)
    }

    @Test
    fun aPinnedRoomComesFirst() {
        val events = listOf(message(stranger, listOf(me), "old", NOW), message(friend, listOf(me), "new", NOW + 9))
        val old = account.dmRooms(events).last()
        assertTrue(account.settings.setChatroomPin(old.key, true))
        assertFalse(account.settings.setChatroomPin(old.key, true), "already pinned")
        assertEquals(old.key, account.dmRooms(events).first().key)
    }

    private companion object {
        const val NOW = 1_780_000_000L
    }
}
