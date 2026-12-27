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
import com.vitorpamplona.cordn.spec02Envelopes.CordnMessageReferences
import com.vitorpamplona.cordn.spec02Envelopes.CordnPolls

/**
 * The messages that answer another one with a choice: a poll vote and a calendar RSVP.
 *
 * The app and `amy` send the same thing, down to the text a client without polls or events shows.
 */
object CordnAnswerOutbound {
    /**
     * A vote for [optionIds], the whole selection, on [poll]: a vote replaces the voter's one
     * before it. Null when [poll] is not a poll. Fails when an option is not one of the poll's, or
     * when several are picked where only one counts, since every client would drop such a vote.
     */
    fun vote(
        poll: CordnEnvelope,
        optionIds: List<String>,
    ): CordnMessageReferences.Outbound? {
        val definition = CordnPolls.definition(poll.kind, poll.content, poll.tags) ?: return null
        val known = definition.options.map { it.id }
        val unknown = optionIds.filterNot { it in known }
        require(unknown.isEmpty()) { "not an option of this poll: ${unknown.joinToString(", ")} (it has ${known.joinToString(", ")})" }
        require(definition.type == CordnPolls.Type.MULTIPLE || optionIds.size == 1) { "this poll takes one option" }

        return CordnMessageReferences.Outbound(
            kind = CordnMessageKinds.POLL_RESPONSE,
            content = CordnPolls.describe(definition, optionIds),
            tags = CordnPolls.voteTags(CordnMessageReferences.Target.of(poll), optionIds),
        )
    }

    /** Answers the calendar event [event] with [status]. The newest answer per account counts. */
    fun rsvp(
        event: CordnEnvelope,
        status: CordnCalendar.RsvpStatus,
    ) = CordnMessageReferences.Outbound(
        kind = CordnMessageKinds.CALENDAR_RSVP,
        content = CordnCalendar.rsvpLabel(status),
        tags = CordnCalendar.rsvpTags(event, status),
    )
}
