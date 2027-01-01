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
package com.vitorpamplona.amethyst.commons.model.marmotGroups

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.UserContext
import com.vitorpamplona.quartz.nip01Core.core.Event
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A chat a ReInit moved to a successor group (`protocol-core/reinit.md`) stays one conversation:
 * the successor's room carries the predecessor's messages and takes its place in the list.
 */
class MarmotGroupLineageTest {
    private val owner = "a".repeat(64)
    private val peer = "b".repeat(64)
    private val old = "1".repeat(64)
    private val new = "2".repeat(64)
    private val newer = "3".repeat(64)

    private val context = UserContext { addr -> AddressableNote(addr) }

    private fun note(
        pubKey: String,
        id: String,
        createdAt: Long = 1_800_000_000L,
    ): Note {
        val event = Event(id, pubKey, createdAt, 9, emptyArray(), "hi", "")
        return Note(event.id).also { it.loadEvent(event, User(pubKey, context), emptyList()) }
    }

    @Test
    fun `the successor carries the predecessor's messages earlier and later ones`() {
        val list = MarmotGroupList(owner)
        val before = note(owner, "d".repeat(64))
        list.addMessage(old, before)
        assertTrue(list.linkSuccessor(old, new))
        assertTrue(before in list.getOrCreateGroup(new).messages)
        // Known, since the owner wrote in the old group.
        assertTrue(list.getOrCreateGroup(new).ownerSentMessage)

        // One still in flight in the old group, or read back from its log at start.
        val late = note(peer, "e".repeat(64))
        list.addMessage(old, late)
        assertTrue(late in list.getOrCreateGroup(new).messages)

        val fresh = note(peer, "f".repeat(64), createdAt = 1_800_000_100L)
        list.addMessage(new, fresh)
        assertEquals(3, list.getOrCreateGroup(new).messages.size)
        assertFalse(fresh in list.getOrCreateGroup(old).messages)

        assertEquals(new, list.getOrCreateGroup(old).successorGroupId.value)
        assertEquals(old, list.getOrCreateGroup(new).predecessorGroupId.value)
        assertFalse(list.linkSuccessor(old, new), "a second link changes nothing")
    }

    @Test
    fun `the list shows only the newest group of a lineage`() =
        runTest {
            val list = MarmotGroupList(owner)
            list.addMessage(old, note(peer, "d".repeat(64)))
            list.linkSuccessor(old, new)
            list.linkSuccessor(new, newer)
            assertEquals(newer, list.headOf(old))
            assertEquals(newer, list.headOf(newer))
            val split = list.knownSplit(flowOf(emptySet()), extraGroupIds = { listOf(old, new, newer) }).first()
            val listed = (split.known + split.requests).map { it.first }
            assertEquals(listOf(newer), listed)
            assertTrue(
                list
                    .getOrCreateGroup(newer)
                    .messages
                    .any { it.idHex == "d".repeat(64) },
            )
        }

    @Test
    fun `a removal in the predecessor leaves the successor too`() {
        val list = MarmotGroupList(owner)
        val msg = note(peer, "d".repeat(64))
        list.addMessage(old, msg)
        list.linkSuccessor(old, new)
        list.removeMessage(old, msg)
        assertFalse(msg in list.getOrCreateGroup(new).messages)
        assertNull(list.successorOf(new))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `the head of a lineage follows every later ReInit`() =
        runTest(UnconfinedTestDispatcher()) {
            val list = MarmotGroupList(owner)
            val seen = ArrayList<String>()
            // One collection for the screen's whole life, as a screen opened on the first group holds it.
            backgroundScope.launch { list.headFlowOf(old).collect { seen += it } }
            assertEquals(listOf(old), seen)
            list.linkSuccessor(old, new)
            assertEquals(new, seen.last())
            // The screen moves on when the successor is reinitialized too, not only on the first hop.
            list.linkSuccessor(new, newer)
            assertEquals(newer, seen.last())
        }

    @Test
    fun `a chat list shows a lineage once as its newest group`() {
        val list = MarmotGroupList(owner)
        list.addMessage(old, note(peer, "e".repeat(64)))
        list.linkSuccessor(old, new)
        list.linkSuccessor(new, newer)
        assertEquals(listOf(newer), list.listedRooms().map { it.nostrGroupId })
    }

    @Test
    fun `a carried message stands for the successor's room and not the predecessor's`() {
        val list = MarmotGroupList(owner)
        val carried = note(peer, "d".repeat(64))
        list.addMessage(old, carried)
        list.linkSuccessor(old, new)
        list.linkSuccessor(new, newer)
        // The predecessor gathered it first: a row built on that would open, mark and pin the old group.
        assertEquals(old, carried.inGatherers?.firstNotNullOfOrNull { it as? MarmotGroupChatroom }?.nostrGroupId)
        assertEquals(newer, carried.marmotChatroomIn(list)?.nostrGroupId)
        val fresh = note(peer, "f".repeat(64))
        list.addMessage(newer, fresh)
        assertEquals(newer, fresh.marmotChatroomIn(list)?.nostrGroupId)
        assertNull(note(peer, "c".repeat(64)).marmotChatroomIn(list))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a row on screen when its chat is reinitialized moves on to the successor`() =
        runTest(UnconfinedTestDispatcher()) {
            val list = MarmotGroupList(owner)
            val shown = note(peer, "a".repeat(64))
            list.addMessage(old, shown)
            // What the row holds from before the ReInit: the group the message was sent in.
            val sentIn = shown.marmotSentIn(list)!!
            assertEquals(old, sentIn.nostrGroupId)
            val heads = mutableListOf<String>()
            backgroundScope.launch { list.headFlowOf(sentIn.nostrGroupId).collect { heads += it } }
            assertEquals(old, list.headRoomOf(sentIn, heads.last()).nostrGroupId)
            list.linkSuccessor(old, new)
            // The settings menu and title read this room's id: the successor's, where the pin went.
            assertEquals(new, list.headRoomOf(sentIn, heads.last()).nostrGroupId)
            assertTrue(list.headRoomOf(sentIn, heads.last()) === list.getOrCreateGroup(new))
        }
}
