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
package com.vitorpamplona.amethyst.commons.feeds

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.utils.cache.LargeCache
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The one-pass newest note of a channel is the head of the full filter and sort it replaced. */
class NewestByFeedOrderTest {
    private val sig = "0".repeat(128)

    private fun notes(
        random: Random,
        count: Int,
        dates: Int,
    ): LargeCache<HexKey, Note> {
        val cache = LargeCache<HexKey, Note>()
        repeat(count) { i ->
            val id = "%016x".format(random.nextLong()) + "%048x".format(i)
            val note = Note(id)
            // Some notes never loaded, and few distinct dates, so ties are common.
            if (random.nextInt(10) > 0) note.event = TextNoteEvent(id, "a".repeat(64), random.nextInt(dates).toLong(), emptyArray(), "hi", sig)
            cache.put(id, note)
        }
        return cache
    }

    @Test
    fun matchesTheFullFilterAndSort() {
        val random = Random(1)
        repeat(300) { round ->
            val cache = notes(random, count = random.nextInt(60), dates = 1 + random.nextInt(20))
            val refused = cache.values().filterTo(HashSet()) { random.nextInt(3) == 0 }
            val expected = cache.filter { _, it -> it !in refused }.sortedByDefaultFeedOrder().firstOrNull()
            assertSame(expected, cache.newestByDefaultFeedOrder { it !in refused }, "round $round")
        }
    }

    @Test
    fun refusingEveryNoteFindsNone() {
        assertNull(notes(Random(2), count = 20, dates = 5).newestByDefaultFeedOrder { false })
    }

    @Test
    fun asksOnlyAboutNotesThatWouldWin() {
        var asked = 0
        notes(Random(3), count = 5_000, dates = Int.MAX_VALUE).newestByDefaultFeedOrder {
            asked++
            true
        }
        assertTrue(asked < 100, "asked about $asked of 5000 notes")
    }
}
