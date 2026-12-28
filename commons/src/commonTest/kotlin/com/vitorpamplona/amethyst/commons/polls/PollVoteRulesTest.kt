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
package com.vitorpamplona.amethyst.commons.polls

import com.vitorpamplona.amethyst.commons.polls.actions.PollVoteTemplates
import com.vitorpamplona.quartz.experimental.zapPolls.ZapPollEvent
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Which votes and vote-zaps count, as the app's poll cards and `amy poll` / `amy zap event --poll-option` decide it. */
class PollVoteRulesTest {
    private val author = "1".repeat(64)
    private val me = "2".repeat(64)
    private val now = 1_700_000_000L

    private fun poll(vararg extra: Array<String>) = PollEvent("a".repeat(64), author, now - 100, arrayOf(arrayOf("option", "x1", "Yes"), arrayOf("option", "2", "No, never")) + extra, "Well?", "0".repeat(128))

    private fun zapPoll(vararg extra: Array<String>) = ZapPollEvent("b".repeat(64), author, now - 100, arrayOf(arrayOf("poll_option", "0", "Yes"), arrayOf("poll_option", "1", "No")) + extra, "Well?", "0".repeat(128))

    @Test
    fun anOptionIsNamedByCodeTextOrPlace() {
        val poll = poll()
        assertEquals("x1", PollVoteTemplates.optionCode(poll, "x1"))
        assertEquals("2", PollVoteTemplates.optionCode(poll, "no, NEVER"))
        assertEquals("x1", PollVoteTemplates.optionCode(poll, "1"))
        assertEquals("2", PollVoteTemplates.optionCode(poll, "2"), "a code wins over a place")
        assertNull(PollVoteTemplates.optionCode(poll, "3"))
        assertNull(PollVoteTemplates.optionCode(poll, "0"))
        assertNull(PollVoteTemplates.optionCode(poll, "maybe"))
    }

    @Test
    fun aVoteThatWouldNotCountIsRefused() {
        assertNull(PollVoteTemplates.refusal(poll(), listOf("x1"), me, now))
        assertEquals(PollVoteTemplates.Refusal.NO_SUCH_OPTION, PollVoteTemplates.refusal(poll(), listOf("nope"), me, now))
        assertEquals(PollVoteTemplates.Refusal.ONE_CHOICE_ONLY, PollVoteTemplates.refusal(poll(), listOf("x1", "2"), me, now))
        assertNull(PollVoteTemplates.refusal(poll(arrayOf("polltype", "multiplechoice")), listOf("x1", "2"), me, now))
        assertEquals(PollVoteTemplates.Refusal.CLOSED, PollVoteTemplates.refusal(poll(arrayOf("endsAt", "${now - 1}")), listOf("x1"), me, now))
        assertEquals(PollVoteTemplates.Refusal.OWN_POLL, PollVoteTemplates.refusal(poll(), listOf("x1"), author, now))
    }

    @Test
    fun aZapThatWouldNotCountIsRefused() {
        val rules = ZapPollRules(zapPoll(arrayOf("value_minimum", "10"), arrayOf("value_maximum", "100")))
        assertNull(rules.refusal(0, 10, me, now = now))
        assertEquals(ZapPollRules.Refusal.NO_SUCH_OPTION, rules.refusal(2, 10, me, now = now))
        assertEquals(ZapPollRules.Refusal.AMOUNT_OUT_OF_RANGE, rules.refusal(0, 9, me, now = now))
        assertEquals(ZapPollRules.Refusal.AMOUNT_OUT_OF_RANGE, rules.refusal(0, 101, me, now = now))
        assertEquals(ZapPollRules.Refusal.OWN_POLL, rules.refusal(0, 10, author, now = now))
        assertNull(rules.refusal(0, 10, me, setOf(0), now), "a range lets a person add sats")
        assertEquals(ZapPollRules.Refusal.CLOSED, ZapPollRules(zapPoll(arrayOf("closed_at", "${now - 1}"))).refusal(0, 10, me, now = now))
    }

    @Test
    fun aFixedPriceIsOneVotePerOption() {
        val rules = ZapPollRules(zapPoll(arrayOf("value_minimum", "21"), arrayOf("value_maximum", "21")))
        assertEquals(ZapPollRules.Refusal.ALREADY_VOTED, rules.refusal(0, 21, me, setOf(0), now))
        assertNull(rules.refusal(1, 21, me, setOf(0), now))
    }

    @Test
    fun aConsensusShareIsReadAsWritten() {
        assertEquals(0.5, ZapPollRules(zapPoll(arrayOf("consensus_threshold", "50.0"))).consensusThreshold)
        assertEquals(0.5, ZapPollRules(zapPoll(arrayOf("consensus_threshold", "50"))).consensusThreshold)
        assertNull(ZapPollRules(zapPoll()).consensusThreshold)
    }
}
