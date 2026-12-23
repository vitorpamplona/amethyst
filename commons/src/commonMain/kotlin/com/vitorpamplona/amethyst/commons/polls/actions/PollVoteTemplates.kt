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
package com.vitorpamplona.amethyst.commons.polls.actions

import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import com.vitorpamplona.quartz.nip88Polls.poll.tags.PollType
import com.vitorpamplona.quartz.nip88Polls.response.PollResponseEvent

/**
 * NIP-88 poll votes (kind 1018) as the app's poll card (`Account.pollRespond`) and `amy poll vote`
 * build them. The poll decides how its answers are counted, so it decides the builder: a
 * single-choice vote is its first answer only, since a reader takes whichever tag it sees first.
 */
object PollVoteTemplates {
    /** Null when there is nothing to vote for, or [responses] names no option of the poll. */
    fun vote(
        poll: EventHintBundle<PollEvent>,
        responses: Collection<String>,
    ): EventTemplate<PollResponseEvent>? {
        val known =
            poll.event
                .options()
                .map { it.code }
                .toSet()
        val valid = responses.filter { it in known }.distinct()
        if (valid.isEmpty()) return null
        return when (poll.event.pollType()) {
            PollType.SINGLE_CHOICE -> PollResponseEvent.buildSingleChoice(poll, valid.first())
            PollType.MULTI_CHOICE -> PollResponseEvent.buildMultipleChoice(poll, valid.toSet())
        }
    }

    /** A vote goes where the poll says it is counted, plus the voter's outbox. */
    fun relays(
        poll: PollEvent,
        outbox: Set<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl> = outbox + poll.relays()
}
