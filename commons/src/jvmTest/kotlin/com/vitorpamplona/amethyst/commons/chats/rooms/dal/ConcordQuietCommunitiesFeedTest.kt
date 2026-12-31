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
package com.vitorpamplona.amethyst.commons.chats.rooms.dal

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountChatPreferences
import com.vitorpamplona.amethyst.commons.model.AccountConcordActions
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.chats.ChatFeedToggles
import com.vitorpamplona.amethyst.commons.model.chats.ChatFeedType
import com.vitorpamplona.amethyst.commons.model.chats.ConcordDirectInviteNote
import com.vitorpamplona.amethyst.commons.model.chats.ConcordServerRoomNote
import com.vitorpamplona.amethyst.commons.model.concord.ConcordCommunitySession
import com.vitorpamplona.amethyst.commons.model.concord.ConcordInboxStates
import com.vitorpamplona.amethyst.commons.model.concord.ConcordSessionManager
import com.vitorpamplona.amethyst.commons.model.concord.ConcordViewMode
import com.vitorpamplona.amethyst.commons.model.concordChannelLastReadRoute
import com.vitorpamplona.amethyst.commons.model.privateChats.ChatroomList
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityListEntry
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityState
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChannelId
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.utils.EventFactory
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.vitorpamplona.quartz.concord.cord02Community.ConcordChannel as FoldedChannel

/**
 * Verifies that Known and New Requests partition joined Concord communities cleanly:
 * never-opened communities wait in New Requests, and opening any channel moves the community
 * into Known and removes it from New Requests.
 */
class ConcordQuietCommunitiesFeedTest {
    private val me: HexKey = "a".repeat(64)
    private val authorHex: HexKey = "b".repeat(64)
    private val communityA = "11".repeat(32)
    private val communityB = "22".repeat(32)
    private val generalChannel = "aa".repeat(32)
    private val randomChannel = "bb".repeat(32)

    private val chatroomList = ChatroomList(me)
    private val enabledFeeds = MutableStateFlow(setOf(ChatFeedType.CONCORD))
    private val concordViewMode = MutableStateFlow(ConcordViewMode.GROUPED)
    private val pinnedRooms = MutableStateFlow<Set<ChatroomKey>>(emptySet())
    private val inboxStates = ConcordInboxStates()
    private val lastReadByRoute = mutableMapOf<String, Long>()
    private val pendingInvites = MutableStateFlow<List<ConcordDirectInviteNote>>(emptyList())

    private fun fakeSession(
        communityId: String,
        channelKeys: List<String>,
    ): ConcordCommunitySession {
        val entry = mockk<ConcordCommunityListEntry>(relaxed = true).also { every { it.id } returns communityId }
        val channelMap = channelKeys.associateWith { mockk<FoldedChannel>(relaxed = true) }
        val state = mockk<ConcordCommunityState>(relaxed = true).also { every { it.channels } returns channelMap }
        return mockk<ConcordCommunitySession>(relaxed = true).also {
            every { it.entry } returns entry
            every { it.state } returns MutableStateFlow(state)
        }
    }

    private fun buildAccount(sessions: List<ConcordCommunitySession>): Account {
        val settings =
            mockk<AccountSettings>().also {
                every { it.enabledChatFeeds } returns enabledFeeds
                every { it.concordViewMode } returns concordViewMode
                every { it.syncedSettings.chats } returns AccountChatPreferences(pinnedRooms)
            }
        val toggles = ChatFeedToggles(settings, chatroomList, draftRumor = { null }, findCachedNotes = { emptyList() }, reindexDraft = {})
        val concordSessions = mockk<ConcordSessionManager>().also { every { it.sessions() } returns sessions }
        val concordActions = mockk<AccountConcordActions>().also { every { it.pendingConcordDirectInviteNotes } returns pendingInvites }
        val meUser = mockk<User>(relaxed = true).also { every { it.pubkeyHex } returns me }

        return mockk<Account>().also {
            every { it.userProfile() } returns meUser
            every { it.followingKeySet() } returns emptySet()
            every { it.chatroomList } returns chatroomList
            every { it.settings } returns settings
            every { it.chatFeedToggles } returns toggles
            every { it.concordSessions } returns concordSessions
            every { it.concordInboxStates } returns inboxStates
            every { it.concord } returns concordActions
            every { it.isAcceptable(any<Note>()) } returns true
            every { it.loadLastRead(any()) } answers { lastReadByRoute[firstArg()] ?: 0L }
        }
    }

    private fun communityIdsOf(notes: List<Note>): Set<String> = notes.filterIsInstance<ConcordServerRoomNote>().mapTo(HashSet()) { it.communityId }

    @Test
    fun openedCommunityMovesFromNewRequestsToKnownWithoutDuplication() {
        val account =
            buildAccount(
                listOf(
                    fakeSession(communityA, listOf(generalChannel, randomChannel)),
                    fakeSession(communityB, listOf(generalChannel)),
                ),
            )
        val knownFilter = ChatroomListKnownFeedFilter(account)
        val newFilter = ChatroomListNewFeedFilter(account)

        // Initially neither community has been opened: both wait in New Requests, neither in Known.
        assertEquals(emptySet<String>(), communityIdsOf(knownFilter.feed()))
        assertEquals(setOf(communityA, communityB), communityIdsOf(newFilter.feed()))

        // Opening any channel of communityA advances its last-read marker.
        lastReadByRoute[concordChannelLastReadRoute(communityA, generalChannel)] = 1_700_000_000L

        // communityA is now exclusively in Known; communityB remains exclusively in New Requests.
        assertEquals(setOf(communityA), communityIdsOf(knownFilter.feed()))
        assertEquals(setOf(communityB), communityIdsOf(newFilter.feed()))
    }

    @Test
    fun hiddenAndBlockedCommunitiesLeaveBothFeeds() {
        val account =
            buildAccount(
                listOf(
                    fakeSession(communityA, listOf(generalChannel)),
                    fakeSession(communityB, listOf(generalChannel)),
                ),
            )
        lastReadByRoute[concordChannelLastReadRoute(communityA, generalChannel)] = 1_700_000_000L

        val knownFilter = ChatroomListKnownFeedFilter(account)
        val newFilter = ChatroomListNewFeedFilter(account)

        inboxStates.setHidden(communityA, true)
        inboxStates.setBlocked(communityB, true)

        assertTrue(communityIdsOf(knownFilter.feed()).isEmpty())
        assertTrue(communityIdsOf(newFilter.feed()).isEmpty())
    }

    @Test
    fun aCommunityIPostedInIsKnownWithoutAReadMarker() {
        // A test run's transient login keeps no read marker across a restart (interop lab, round 5):
        // the community A3 had been posting in came back as a New Request. Like a DM room or a Marmot
        // group the user wrote in, it is Known.
        val communityC = "33".repeat(32)
        val account = buildAccount(listOf(fakeSession(communityC, listOf(generalChannel))))
        val channel = LocalCache.getOrCreateConcordChannel(ConcordChannelId(communityC, generalChannel))
        val mine =
            Note("44".repeat(32)).apply {
                event = EventFactory.create("44".repeat(32), me, 1_700_000_600L, 9, arrayOf(), "mine", "44".repeat(64))
                author = mockk<User>(relaxed = true).also { every { it.pubkeyHex } returns me }
                addGatherer(channel)
            }
        channel.addNote(mine)

        assertEquals(setOf(communityC), communityIdsOf(ChatroomListKnownFeedFilter(account).feed()))
        assertTrue(communityIdsOf(ChatroomListNewFeedFilter(account).feed()).isEmpty())
    }

    @Test
    fun liveMessageInUnopenedCommunityDoesNotLeakIntoKnown() {
        val account = buildAccount(listOf(fakeSession(communityB, listOf(generalChannel))))
        val knownFilter = ChatroomListKnownFeedFilter(account)

        val channel = LocalCache.getOrCreateConcordChannel(ConcordChannelId(communityB, generalChannel))
        val note =
            Note("33".repeat(32)).apply {
                event = EventFactory.create("33".repeat(32), authorHex, 1_700_000_500L, 9, arrayOf(), "fresh", "22".repeat(64))
                addGatherer(channel)
            }

        val updated = knownFilter.updateListWith(emptyList(), setOf(note))
        assertTrue(updated.isEmpty())
    }

    @Test
    fun aBundleWithoutConcordNeverReadsTheCommunities() {
        val account = buildAccount(listOf(fakeSession(communityB, listOf(generalChannel))))
        val post = Note("55".repeat(32)).apply { event = EventFactory.create("55".repeat(32), authorHex, 1_700_000_500L, 1, arrayOf(), "a post", "22".repeat(64)) }

        assertTrue(ChatroomListKnownFeedFilter(account).updateListWith(emptyList(), setOf(post)).isEmpty())
        verify(exactly = 0) { account.concordSessions }
    }

    @Test
    fun liveMessageInAnOpenedCommunityGetsTheRowOfARebuild() {
        val communityD = "77".repeat(32)
        val account = buildAccount(listOf(fakeSession(communityD, listOf(generalChannel))))
        lastReadByRoute[concordChannelLastReadRoute(communityD, generalChannel)] = 1_700_000_000L
        val channel = LocalCache.getOrCreateConcordChannel(ConcordChannelId(communityD, generalChannel))
        val note = Note("66".repeat(32)).apply { event = EventFactory.create("66".repeat(32), authorHex, 1_700_000_500L, 9, arrayOf(), "fresh", "22".repeat(64)) }
        channel.addNote(note)

        val filter = ChatroomListKnownFeedFilter(account)
        val updated = filter.updateListWith(emptyList(), setOf(note)).single() as ConcordServerRoomNote
        val rebuilt = filter.feed().single() as ConcordServerRoomNote
        assertEquals(communityD, updated.communityId)
        assertEquals(rebuilt.communityId, updated.communityId)
        assertEquals(rebuilt.createdAt(), updated.createdAt())
    }

    @Test
    fun aThreadReplyIsNeverTheCommunitysLastMessage() {
        val communityE = "88".repeat(32)
        val account = buildAccount(listOf(fakeSession(communityE, listOf(generalChannel))))
        lastReadByRoute[concordChannelLastReadRoute(communityE, generalChannel)] = 1_700_000_000L
        val channel = LocalCache.getOrCreateConcordChannel(ConcordChannelId(communityE, generalChannel))
        val reply = Note("99".repeat(32)).apply { event = EventFactory.create("99".repeat(32), authorHex, 1_700_000_500L, 1111, arrayOf(), "in a thread", "22".repeat(64)) }
        channel.addNote(reply)

        assertTrue(ChatroomListKnownFeedFilter(account).updateListWith(emptyList(), setOf(reply)).isEmpty())
    }
}
