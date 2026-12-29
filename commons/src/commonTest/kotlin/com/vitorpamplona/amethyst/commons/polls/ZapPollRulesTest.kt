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
import com.vitorpamplona.quartz.experimental.zapPolls.closedAt
import com.vitorpamplona.quartz.experimental.zapPolls.maxAmount
import com.vitorpamplona.quartz.experimental.zapPolls.minAmount
import com.vitorpamplona.quartz.experimental.zapPolls.tags.PollOptionTag
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A vote is money, so one the poll would not count is refused before it is paid. */
class ZapPollRulesTest {
    private val now = 1_800_000_000L
    private val voter = "b".repeat(64)
    private val author = NostrSignerInternal(KeyPair())

    private suspend fun poll(closes: Long? = null): ZapPollEvent =
        author.sign(
            ZapPollEvent.build("Tea or coffee?", listOf(PollOptionTag(0, "Tea"), PollOptionTag(1, "Coffee")), createdAt = now - 3_600) {
                minAmount(10)
                maxAmount(100)
                closes?.let { closedAt(it) }
            },
        )

    @Test
    fun aVoteWithinTheRulesHasNoProblem() =
        runTest {
            assertNull(ZapPollRules(poll()).refusal(1, 21, voter, now = now))
            assertNull(ZapPollRules(poll(closes = now + 60)).refusal(0, 10, voter, now = now))
        }

    @Test
    fun anUnknownOptionIsRefused() =
        runTest {
            assertEquals(ZapPollRules.Refusal.NO_SUCH_OPTION, ZapPollRules(poll()).refusal(2, 21, voter, now = now))
        }

    @Test
    fun aClosedPollAndAnAmountOutOfRangeAreRefused() =
        runTest {
            assertEquals(ZapPollRules.Refusal.CLOSED, ZapPollRules(poll(closes = now - 1)).refusal(0, 21, voter, now = now))
            assertEquals(ZapPollRules.Refusal.AMOUNT_OUT_OF_RANGE, ZapPollRules(poll()).refusal(0, 9, voter, now = now))
            assertEquals(ZapPollRules.Refusal.AMOUNT_OUT_OF_RANGE, ZapPollRules(poll()).refusal(0, 101, voter, now = now))
        }
}
