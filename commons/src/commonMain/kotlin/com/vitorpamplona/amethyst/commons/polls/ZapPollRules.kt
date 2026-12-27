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

import com.vitorpamplona.quartz.experimental.zapPolls.ZapPollEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/** Whether a vote of [sats] is within a zap poll's `value_minimum` and `value_maximum`, either of which may be absent. */
fun isZapPollVoteAmount(
    sats: Long,
    minimum: Long?,
    maximum: Long?,
): Boolean = sats > 0 && (minimum == null || sats >= minimum) && (maximum == null || sats <= maximum)

/** Why a zap of a poll cannot count as a vote. */
sealed interface ZapPollVoteProblem {
    data class UnknownOption(
        val options: Map<Int, String>,
    ) : ZapPollVoteProblem

    data object Closed : ZapPollVoteProblem

    data class Amount(
        val minimum: Long?,
        val maximum: Long?,
    ) : ZapPollVoteProblem
}

/** The first reason a zap of [sats] for [option] would not count in this poll, or null when it would. */
fun ZapPollEvent.voteProblem(
    option: Int,
    sats: Long,
    now: Long = TimeUtils.now(),
): ZapPollVoteProblem? {
    val options = pollOptions()
    val closes = closedAt()
    return when {
        option !in options -> ZapPollVoteProblem.UnknownOption(options)
        closes != null && isZapPollClosed(closes, createdAt, now) -> ZapPollVoteProblem.Closed
        !isZapPollVoteAmount(sats, minAmount(), maxAmount()) -> ZapPollVoteProblem.Amount(minAmount(), maxAmount())
        else -> null
    }
}
