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
package com.vitorpamplona.amethyst.commons.model.privateChats

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountChatPreferences
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.nip02FollowLists.Kind3FollowListState
import com.vitorpamplona.amethyst.commons.wot.network.TrustVerdicts
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A message request's media waits for a tap, and stops waiting, with the chat open, as soon as the
 * room moves to Known.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MessageRequestMediaTest {
    private val me: HexKey = "a".repeat(64)
    private val stranger: HexKey = "b".repeat(64)
    private val friend: HexKey = "c".repeat(64)
    private val sig = "0".repeat(128)

    private val room = ChatroomKey(setOf(stranger))
    private val group = ChatroomKey(setOf(stranger, friend))

    private val chatroomList = ChatroomList(me)
    private val pinnedRooms = MutableStateFlow<Set<ChatroomKey>>(emptySet())
    private val follows = MutableStateFlow(followList())

    private fun followList(vararg authors: HexKey) = Kind3FollowListState.Kind3Follows(authors.toSet(), authors.toSet() + me)

    private val account =
        mockk<Account>().also {
            every { it.followingKeySet() } answers { follows.value.authors }
            every { it.kind3FollowList } returns mockk<Kind3FollowListState>().also { state -> every { state.flow } returns follows }
            every { it.trustVerdicts } returns MutableStateFlow(TrustVerdicts.inactive(me))
            every { it.currentTrustVerdicts() } returns TrustVerdicts.inactive(me)
            every { it.chatroomList } returns chatroomList
            every { it.settings } returns
                mockk<AccountSettings>().also { settings ->
                    every { settings.syncedSettings.chats } returns AccountChatPreferences(pinnedRooms)
                }
            // The real rule the New Requests tab uses.
            every { it.isKnownChatroom(any(), any(), any()) } answers { callOriginal() }
        }

    private fun user(hex: HexKey) = mockk<User>(relaxed = true).also { every { it.pubkeyHex } returns hex }

    private fun messageFrom(
        author: HexKey,
        createdAt: Long,
        vararg to: HexKey,
    ): Note {
        val tags = to.map { arrayOf("p", it) }.toTypedArray()
        val event = ChatMessageEvent(createdAt.toString().padStart(64, '1'), author, createdAt, tags, "https://example.com/a.jpg", sig)
        return Note(event.id).also { it.loadEvent(event, user(author), emptyList()) }
    }

    private fun receive(
        author: HexKey,
        createdAt: Long,
        vararg to: HexKey,
    ) = messageFrom(author, createdAt, *to).also { chatroomList.add(it.event as ChatMessageEvent, it) }

    /** Runs [change] with [key]'s chat open and returns every value the screen saw. */
    private fun whileOpen(
        key: ChatroomKey,
        change: () -> Unit,
    ): List<Boolean> {
        val seen = mutableListOf<Boolean>()
        runTest {
            backgroundScope.launch { account.messageRequestFlow(key).collect { seen.add(it) } }
            runCurrent()
            change()
            runCurrent()
        }
        return seen
    }

    @Test
    fun aStrangersMediaWaitsAndMineDoesNot() {
        assertTrue(holdsRemoteMedia(isMessageRequest = true, isMine = false))
        assertFalse(holdsRemoteMedia(isMessageRequest = true, isMine = true))
        assertFalse(holdsRemoteMedia(isMessageRequest = false, isMine = false))
    }

    @Test
    fun followingTheSenderReleasesTheOpenChat() {
        receive(stranger, 1_000, me)
        assertTrue(account.isMessageRequest(room))
        assertEquals(listOf(true, false), whileOpen(room) { follows.value = followList(stranger) })
    }

    @Test
    fun replyingReleasesTheOpenChat() {
        receive(stranger, 1_000, me)
        assertEquals(listOf(true, false), whileOpen(room) { receive(me, 2_000, stranger) })
    }

    @Test
    fun aReplyArrivingInABatchReleasesTheOpenChat() {
        receive(stranger, 1_000, me)
        assertEquals(listOf(true, false), whileOpen(room) { chatroomList.addAll(listOf(messageFrom(me, 2_000, stranger))) })
    }

    /** Observers re-read the rule on the change event, so the reply must already count by then. */
    @Test
    fun aReplyCountsBeforeItsChangeIsAnnounced() =
        runTest {
            val chatroom = chatroomList.getOrCreatePrivateChatroom(room)
            val knownWhenAnnounced = mutableListOf<Boolean>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                chatroom.changesFlow().collect { knownWhenAnnounced.add(!account.isMessageRequest(room)) }
            }
            receive(me, 2_000, stranger)
            assertEquals(listOf(true), knownWhenAnnounced)
        }

    @Test
    fun pinningReleasesTheOpenChat() {
        receive(stranger, 1_000, me)
        assertEquals(listOf(true, false), whileOpen(room) { pinnedRooms.value = setOf(room) })
    }

    @Test
    fun anotherMessageFromTheStrangerKeepsItHeld() {
        receive(stranger, 1_000, me)
        assertEquals(listOf(true), whileOpen(room) { receive(stranger, 2_000, me) })
    }

    /** Tagging a friend does not make a stranger's group Known; the friend writing in it does. */
    @Test
    fun aGroupFollowsTheSameRule() {
        follows.value = followList(friend)
        receive(stranger, 1_000, me, friend)
        assertEquals(listOf(true, false), whileOpen(group) { receive(friend, 2_000, me, stranger) })
    }
}
