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
package com.vitorpamplona.amethyst.commons.model.cordn

import com.vitorpamplona.cordn.spec02Envelopes.CordnCalendar
import com.vitorpamplona.cordn.spec02Envelopes.CordnEnvelope
import com.vitorpamplona.cordn.spec02Envelopes.CordnMessageKinds
import com.vitorpamplona.cordn.spec02Envelopes.CordnPolls
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** A vote or an RSVP is what cordn-kmp's own readers count, and one nobody would count is refused. */
class CordnAnswerOutboundTest {
    private val author = "b".repeat(64)

    private fun poll(type: CordnPolls.Type) = CordnEnvelope.build(author, 1_700_000_000, CordnMessageKinds.POLL, CordnPolls.pollTags("Lunch?", listOf("Pizza", "Salad"), type), "Lunch?")

    @Test
    fun aVoteNamesThePollAndSaysWhatWasPicked() {
        val poll = poll(CordnPolls.Type.MULTIPLE)
        val vote = assertNotNull(CordnAnswerOutbound.vote(poll, listOf("0", "1")))

        assertEquals("Voted: Pizza, Salad", vote.content)
        val read = assertNotNull(CordnPolls.response(vote.kind, vote.tags))
        assertEquals(poll.id, read.pollId)
        assertEquals(listOf("0", "1"), read.optionIds)
    }

    @Test
    fun aVoteNoClientWouldCountIsRefused() {
        assertFailsWith<IllegalArgumentException> { CordnAnswerOutbound.vote(poll(CordnPolls.Type.SINGLE), listOf("0", "1")) }
        assertFailsWith<IllegalArgumentException> { CordnAnswerOutbound.vote(poll(CordnPolls.Type.SINGLE), listOf("7")) }
    }

    @Test
    fun aMessageThatIsNotAPollTakesNoVote() {
        assertNull(CordnAnswerOutbound.vote(CordnEnvelope.build(author, 1, CordnMessageKinds.TEXT, emptyArray(), "hi"), listOf("0")))
    }

    @Test
    fun anRsvpNamesTheEvent() {
        val event =
            CordnEnvelope.build(
                author,
                1_700_000_000,
                CordnMessageKinds.CALENDAR_DATE,
                arrayOf(arrayOf("d", "picnic"), arrayOf("title", "Picnic"), arrayOf("start", "2026-06-01")),
                "",
            )
        val answer = CordnAnswerOutbound.rsvp(event, CordnCalendar.RsvpStatus.TENTATIVE)

        assertEquals("Maybe", answer.content)
        val read = assertNotNull(CordnCalendar.rsvp(answer.kind, answer.tags))
        assertEquals(event.id, read.eventId)
        assertEquals(CordnCalendar.RsvpStatus.TENTATIVE, read.status)
    }
}
