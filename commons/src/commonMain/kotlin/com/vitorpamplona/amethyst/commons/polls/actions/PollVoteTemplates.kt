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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import com.vitorpamplona.quartz.nip88Polls.poll.tags.PollType
import com.vitorpamplona.quartz.nip88Polls.response.PollResponseEvent
import com.vitorpamplona.quartz.utils.TimeUtils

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

    /** Why a vote would not count, or not as asked. */
    enum class Refusal { NO_SUCH_OPTION, ONE_CHOICE_ONLY, CLOSED, OWN_POLL }

    /** The first reason [voter]'s vote for [codes] would not count as cast, or null. The app shows no vote button in those cases. */
    fun refusal(
        poll: PollEvent,
        codes: Collection<String>,
        voter: HexKey,
        now: Long = TimeUtils.now(),
    ): Refusal? {
        val known = poll.options().mapTo(HashSet()) { it.code }
        return when {
            codes.isEmpty() || codes.any { it !in known } -> Refusal.NO_SUCH_OPTION
            poll.pollType() == PollType.SINGLE_CHOICE && codes.distinct().size > 1 -> Refusal.ONE_CHOICE_ONLY
            poll.endsAt()?.let { it < now } == true -> Refusal.CLOSED
            poll.pubKey == voter -> Refusal.OWN_POLL
            else -> null
        }
    }

    /**
     * The code of the option a person typed: the code itself, the option's text in any case, or its
     * place in the poll, from 1. Null when it names none.
     */
    fun optionCode(
        poll: PollEvent,
        typed: String,
    ): String? {
        val options = poll.options()
        val wanted = typed.trim()
        return (
            options.firstOrNull { it.code == wanted }
                ?: options.firstOrNull { it.label.trim().equals(wanted, ignoreCase = true) }
                ?: wanted.toIntOrNull()?.let { options.getOrNull(it - 1) }
        )?.code
    }

    /** A vote goes where the poll says it is counted, plus the voter's outbox. */
    fun relays(
        poll: PollEvent,
        outbox: Set<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl> = outbox + poll.relays()
}
