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
package com.vitorpamplona.amethyst.commons.service.zaps

import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class PendingZapReceiptsTest {
    private class Receipt

    private val info = LnurlEndpointInfo(nostrPubkey = "a".repeat(64), allowsNostr = true)
    private var answer: LnurlEndpointInfo? = null
    private val askedAt = mutableListOf<Long>()
    private val settled = mutableListOf<Receipt>()

    private fun TestScope.pending(scope: () -> CoroutineScope = { this }) =
        PendingZapReceipts<Receipt>(
            scope = scope,
            resolve = {
                askedAt += currentTime
                answer
            },
            settle = { _, receipts, _ -> settled += receipts },
        )

    @Test
    fun aDeadProviderIsNotAskedForEveryReceipt() =
        runTest {
            val pending = pending()
            val end = currentTime + 6.hours.inWholeMilliseconds
            var n = 0
            while (currentTime < end) {
                pending.add(URL, "r${n++}", Receipt())
                delay(10.seconds)
            }
            // One every two minutes at the most, past the first few.
            assertTrue(askedAt.size <= 6 * 30 + 5, "asked ${askedAt.size} times in 6 hours")

            // And what arrived meanwhile isn't lost: once it answers, all of it is settled.
            answer = info
            advanceTimeBy(3.minutes)
            pending.add(URL, "last", Receipt())
            advanceUntilIdle()
            assertTrue(settled.size >= PendingZapReceipts.MAX_WAITING, "settled ${settled.size} of $n")
        }

    @Test
    fun aReceiptThatArrivesHasTheProviderAskedSooner() =
        runTest {
            val pending = pending()
            pending.add(URL, "first", Receipt())
            // Asked at 0 s, 5 s and 35 s, and next at 2 min 35 s.
            advanceTimeBy(60.seconds)
            assertEquals(3, askedAt.size)
            answer = info
            pending.add(URL, "second", Receipt())
            advanceTimeBy(20.seconds)
            assertEquals(2, settled.size)
        }

    @Test
    fun providersThatNeverAnswerAreForgotten() =
        runTest {
            val pending = pending()
            repeat(3_000) { pending.add("https://$it.example/", "r$it", Receipt()) }
            advanceUntilIdle()
            assertTrue(pending.remembered <= PendingZapReceipts.MAX_GIVEN_UP, "remembers ${pending.remembered} providers")
        }

    @Test
    fun aScopeThatHadEndedDoesNotBlockTheNextOne() =
        runTest {
            answer = info
            val ended = CoroutineScope(StandardTestDispatcher(testScheduler) + Job()).apply { cancel() }
            var scope: CoroutineScope = ended
            val pending = pending { scope }
            val lost = Receipt()
            pending.add(URL, "lost", lost)
            advanceUntilIdle()
            scope = this
            val next = Receipt()
            pending.add(URL, "next", next)
            advanceUntilIdle()
            // `lost` comes back too while something still holds it.
            assertEquals(listOf(lost, next), settled)
        }

    private companion object {
        const val URL = "https://example.com/.well-known/lnurlp/someone"
    }
}
