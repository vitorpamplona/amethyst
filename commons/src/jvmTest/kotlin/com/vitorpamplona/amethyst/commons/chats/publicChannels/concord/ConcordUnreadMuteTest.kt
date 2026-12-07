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
@file:OptIn(ExperimentalCoroutinesApi::class)

package com.vitorpamplona.amethyst.commons.chats.publicChannels.concord

import com.vitorpamplona.amethyst.commons.chats.rooms.rowHasUnread
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.concord.ConcordInboxStates
import com.vitorpamplona.amethyst.commons.model.concordChannelLastReadRoute
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChannelId
import com.vitorpamplona.quartz.utils.EventFactory
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for toggling Mute notifications on a Concord community while an unread flow
 * is already collected (grouped Messages rows, inline rows / bottom-bar badge, channel list).
 */
class ConcordUnreadMuteTest {
    private val authorHex = "bb".repeat(32)

    private fun testAccount(
        communityId: String,
        channelKey: String,
        lastRead: MutableStateFlow<Long>,
        inboxStates: ConcordInboxStates,
    ): Account {
        val route = concordChannelLastReadRoute(communityId, channelKey)
        val settings =
            mockk<AccountSettings>().also {
                every { it.getLastReadFlow(route) } returns lastRead
            }
        return mockk<Account>().also {
            every { it.concordInboxStates } returns inboxStates
            every { it.settings } returns settings
            every { it.loadLastReadFlow(route) } returns lastRead
            every { it.isAcceptable(any<Note>()) } returns true
        }
    }

    @Test
    fun channelUnreadFlowClearsAndRestoresLiveWhenMutedToggled() =
        runTest {
            val communityId = "1a".repeat(32)
            val channelKey = "1b".repeat(32)
            val channel = LocalCache.getOrCreateConcordChannel(ConcordChannelId(communityId, channelKey))
            val note =
                Note("1c".repeat(32)).apply {
                    event = EventFactory.create("1c".repeat(32), authorHex, 2000L, 9, arrayOf(), "hello", "22".repeat(64))
                }
            channel.addNote(note)

            val lastRead = MutableStateFlow(1000L)
            val inboxStates = ConcordInboxStates()
            val account = testAccount(communityId, channelKey, lastRead, inboxStates)

            val emissions = mutableListOf<Int>()
            val job =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    concordChannelUnreadCountFlow(account, communityId, channelKey).collect { emissions.add(it) }
                }

            assertEquals(1, emissions.last())

            inboxStates.setMuted(communityId, true)
            assertEquals(0, emissions.last())

            inboxStates.setMuted(communityId, false)
            assertEquals(1, emissions.last())

            job.cancel()
        }

    @Test
    fun inlineConcordRowHasUnreadReactsLiveWhenMutedToggled() =
        runTest {
            val communityId = "2a".repeat(32)
            val channelKey = "2b".repeat(32)
            val channel = LocalCache.getOrCreateConcordChannel(ConcordChannelId(communityId, channelKey))
            val note =
                Note("2c".repeat(32)).apply {
                    event = EventFactory.create("2c".repeat(32), authorHex, 2000L, 9, arrayOf(), "hello", "22".repeat(64))
                    addGatherer(channel)
                }

            val lastRead = MutableStateFlow(1000L)
            val inboxStates = ConcordInboxStates()
            val account = testAccount(communityId, channelKey, lastRead, inboxStates)

            val unread = rowHasUnread(note, account)
            assertNotNull(unread)
            assertTrue(unread!!.initial)

            val emissions = mutableListOf<Boolean>()
            val job =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    unread.flow.collect { emissions.add(it) }
                }

            assertEquals(listOf(true), emissions)

            inboxStates.setMuted(communityId, true)
            assertEquals(listOf(true, false), emissions)

            inboxStates.setMuted(communityId, false)
            assertEquals(listOf(true, false, true), emissions)

            job.cancel()
        }
}
