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
package com.vitorpamplona.amethyst.commons.profile.newthreads.dal

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountMarmotActions
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.profile.conversations.dal.UserProfileConversationsFeedFilter
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import com.vitorpamplona.quartz.nip88Polls.response.PollResponseEvent
import io.mockk.every
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What a member sends inside a Marmot group (an unsigned rumor the group decrypted) never shows on
 * their public profile: a White Noise poll in a group appeared under its author's Notes tab
 * (interop lab, White Noise iOS walk). Their signed, public poll still does.
 */
class UserProfileFeedsSkipGroupRumorsTest {
    private val signer = NostrSignerSync(KeyPair())

    private val account = mockk<Account>().also { every { it.isAcceptable(any<Note>()) } returns true }

    // What a group delivers: the same event, unsigned.
    private fun rumorOf(signed: PollEvent) = PollEvent(signed.id, signed.pubKey, signed.createdAt, signed.tags, signed.content, "")

    private fun rumorOf(signed: PollResponseEvent) = PollResponseEvent(signed.id, signed.pubKey, signed.createdAt, signed.tags, signed.content, "")

    private fun poll(question: String): PollEvent = signer.sign(1_000, PollEvent.KIND, arrayOf(arrayOf("option", "a", "yes"), arrayOf("option", "b", "no")), question)

    private fun vote(option: String): PollResponseEvent = signer.sign(1_001, PollResponseEvent.KIND, arrayOf(arrayOf("e", "f".repeat(64)), arrayOf("response", option)), "")

    private fun publicNote(
        cache: EventCache,
        event: Event,
        replyTo: List<Note> = emptyList(),
    ): Note {
        val author: User = cache.getOrCreateUser(event.pubKey)
        return cache.getOrCreateNote(event.id).also { it.loadEvent(event, author, replyTo) }
    }

    @Test
    fun aGroupPollIsNotAProfileNote() {
        val cache = EventCache()
        val inGroup = AccountMarmotActions.indexMarmotInnerEvent(cache, rumorOf(poll("lunch, in the group?"))).note
        val user = inGroup.author!!
        val filter = UserProfileNewThreadFeedFilter(user, account)

        assertTrue(inGroup.isPrivateRumor())
        assertFalse(filter.acceptableEvent(inGroup), "a poll sent inside a group stays in the group")
        assertTrue(filter.acceptableEvent(publicNote(cache, poll("lunch, in public?"))), "a public poll is a profile note")
    }

    @Test
    fun aGroupVoteIsNotAProfileReply() {
        val cache = EventCache()
        val pollNote = cache.getOrCreateNote("f".repeat(64))
        val inGroup = AccountMarmotActions.indexMarmotInnerEvent(cache, rumorOf(vote("a"))).note
        // Linked to its poll like a public reply, so only the rumor guard keeps it off the tab.
        cache.relinkReplyTo(inGroup, listOf(pollNote))
        val filter = UserProfileConversationsFeedFilter(inGroup.author!!, account)

        assertTrue(inGroup.isPrivateRumor())
        assertFalse(filter.acceptableEvent(inGroup), "a vote cast inside a group stays in the group")
        // The same vote, signed and replying to its poll, is a profile reply.
        assertTrue(filter.acceptableEvent(publicNote(cache, vote("b"), listOf(pollNote))))
    }
}
