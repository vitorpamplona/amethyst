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
package com.vitorpamplona.amethyst.commons.relayClient.eoseManagers

import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** [CursorPlanner.window] skips work it can tell is useless; it must plan what the plain rule plans. */
class CursorPlannerSharedWorkTest {
    private val relays = (0 until 5).map { NormalizedRelayUrl("wss://r$it.example.com/") }
    private val authors = (0 until 8).map { "$it".repeat(64) }

    private fun oldest(windows: List<Long?>) = if (windows.any { it == null }) null else windows.filterNotNull().minOrNull()

    /** The rule, author by author, with nothing shared or skipped. */
    private fun plain(
        filters: List<RelayBasedFilter>,
        holders: List<RelayCursors>,
        refused: (NormalizedRelayUrl) -> Set<Int>,
    ): List<Pair<NormalizedRelayUrl, String>> =
        filters.flatMap { (relay, filter) ->
            if (filter.until != null) return@flatMap listOf(relay to filter.toJson())
            val shape = FilterShape.of(filter)
            val plans = holders.map { it.plan(relay, shape, CursorSource.DEFAULT, refused(relay)) }
            val named = shape.authors
            val parts =
                if (holders.size == 1) {
                    plans[0].map { it.shape.authors to it.since }
                } else if (named == null) {
                    listOf(null to oldest(plans.map { it.single().since }))
                } else {
                    named
                        .groupBy { author -> oldest(plans.map { parts -> parts.first { author in it.shape.authors!! }.since }) }
                        .map { (since, group) -> group.toSet() to since }
                        .sortedWith(compareByDescending(nullsFirst()) { it.second })
                }
            parts.map { (group, cursor) ->
                val floor = filter.since
                val since = if (cursor == null) floor else maxOf(cursor, floor ?: cursor)
                relay to filter.copy(authors = if (group == named) filter.authors else group?.toList(), since = since).toJson()
            }
        }

    private operator fun RelayBasedFilter.component1() = relay

    private operator fun RelayBasedFilter.component2() = filter

    private fun randomFilter(random: Random): Filter {
        val by = if (random.nextInt(3) == 0) null else authors.shuffled(random).take(random.nextInt(0, 6))
        return Filter(
            kinds = listOf(listOf(1, 6), listOf(1), listOf(1, 6, 7))[random.nextInt(3)],
            authors = by,
            tags = if (by == null) mapOf("t" to listOf("nostr", "bitcoin").take(random.nextInt(1, 3))) else null,
            since = if (random.nextBoolean()) null else random.nextLong(1, 3_000),
            until = if (random.nextInt(8) == 0) 5_000 else null,
        )
    }

    @Test
    fun plansWhatThePlainRulePlans() {
        val refused: (NormalizedRelayUrl) -> Set<Int> = { if (it == relays[3]) setOf(6) else emptySet() }
        repeat(500) { seed ->
            val random = Random(seed)
            val holders = (0..random.nextInt(3)).map { RelayCursors() }
            repeat(4) { round ->
                val filters = (0 until 12).map { RelayBasedFilter(relays[random.nextInt(relays.size)], randomFilter(random)) }
                val planned = CursorPlanner.window(filters, holders, CursorSource.DEFAULT, refused)
                assertEquals(plain(filters, holders, refused), planned.map { it.relay to it.filter.toJson() }, "seed $seed round $round")

                // Some relays answer, for some holders, so the next round finds cursors.
                planned.groupBy({ it.relay }, { it.filter }).forEach { (relay, sent) ->
                    holders.forEach { if (random.nextBoolean()) CursorPlanner.record(listOf(it), relay, sent, random.nextLong(1, 4_000), refusedKinds = refused(relay)) }
                }
            }
        }
    }

    /** The answer to an unwindowed filter is still the holder's: its own floor counts as planned. */
    @Test
    fun aFloorSentFromScratchIsAccepted() {
        val holder = RelayCursors()
        val filter = RelayBasedFilter(relays[0], Filter(kinds = listOf(1), authors = authors.take(2), since = 400))
        val planned = CursorPlanner.window(listOf(filter), listOf(holder)).single()
        assertSame(filter.filter, planned.filter, "nothing to narrow, nothing to copy")
        CursorPlanner.record(listOf(holder), relays[0], listOf(planned.filter), 900)
        assertEquals(900L, holder.since(relays[0]))
    }
}
