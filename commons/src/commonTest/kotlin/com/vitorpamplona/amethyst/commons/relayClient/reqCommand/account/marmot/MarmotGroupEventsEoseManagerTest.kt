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
package com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.marmot

import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MarmotGroupEventsEoseManagerTest {
    private val a = "aa".repeat(32)
    private val b = "bb".repeat(32)
    private val c = "cc".repeat(32)

    /** An EOSE on a group's kind:445 filter means that group caught up, for the post-join leaf rotation. */
    @Test
    fun anEoseCatchesUpTheGroupsWhoseFiltersItAnswered() {
        val filters =
            listOf(
                Filter(kinds = listOf(445), tags = mapOf("h" to listOf(a))),
                Filter(kinds = listOf(445), tags = mapOf("h" to listOf(b))),
                Filter(kinds = listOf(30443), authors = listOf(c)),
            )
        assertEquals(setOf(a, b), MarmotGroupEventsEoseManager.caughtUpGroups(listOf(a, b, c), filters))
    }

    @Test
    fun aFilterOfNoActiveGroupCatchesUpNothing() {
        val filters = listOf(Filter(kinds = listOf(445), tags = mapOf("h" to listOf(c))))
        assertTrue(MarmotGroupEventsEoseManager.caughtUpGroups(listOf(a, b), filters).isEmpty())
        assertTrue(MarmotGroupEventsEoseManager.caughtUpGroups(listOf(a, b), null).isEmpty())
    }

    /** Every later EOSE names the same groups again: only the first reaches marmot-kmp, per account. */
    @Test
    fun aGroupIsReportedCaughtUpOncePerAccountUntilItLeaves() {
        val reports = MarmotGroupEventsEoseManager.CaughtUpReports()
        val me = "11".repeat(32)
        val other = "22".repeat(32)
        assertEquals(setOf(a, b), reports.takeNew(me, setOf(a, b), setOf(a, b)))
        assertTrue(reports.takeNew(me, setOf(a, b), setOf(a, b)).isEmpty())
        assertEquals(setOf(a), reports.takeNew(other, setOf(a), setOf(a)), "another account's manager hears it too")
        // b left (a reset, a removal): joined again, it is a new post-join catch-up.
        assertTrue(reports.takeNew(me, setOf(a), emptySet()).isEmpty())
        assertEquals(setOf(b), reports.takeNew(me, setOf(a, b), setOf(a, b)))
    }
}
