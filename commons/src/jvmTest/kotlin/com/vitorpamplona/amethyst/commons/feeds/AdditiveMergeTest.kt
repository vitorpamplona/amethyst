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
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * A filter that declares its [AdditiveFeedFilter.mergeOrder] merges a bundle into the shown list
 * instead of sorting it all again. The list must come out as the full sort made it.
 */
class AdditiveMergeTest {
    private open class Sorting(
        val cap: Int,
    ) : AdditiveFeedFilter<Note>() {
        override fun feedKey(): Any = "f"

        override fun limit() = cap

        override fun feed(): List<Note> = emptyList()

        override fun applyFilter(newItems: Set<Note>): Set<Note> = newItems.filterTo(HashSet()) { !it.idHex.startsWith("f") }

        override fun sort(items: Set<Note>): List<Note> = items.sortedByDefaultFeedOrder()
    }

    private class Merging(
        cap: Int,
    ) : Sorting(cap) {
        override fun mergeOrder() = DefaultFeedMergeOrder
    }

    private fun note(
        i: Int,
        createdAt: Long?,
    ) = Note("%064x".format(i)).also { n -> if (createdAt != null) n.event = TextNoteEvent(n.idHex, "a".repeat(64), createdAt, emptyArray(), "", "0".repeat(128)) }

    @Test
    fun mergingMatchesTheFullSort() {
        val random = Random(7)
        repeat(300) { round ->
            val cap = listOf(1, 5, 50, 500)[round % 4]
            val pool = (0 until 1_200).map { note(it, if (it % 97 == 0) null else random.nextInt(2_000).toLong()) }
            val sorting = Sorting(cap)
            val merging = Merging(cap)
            var shown = sorting.sort(pool.shuffled(random).take(random.nextInt(cap + 10)).toSet()).take(cap)
            repeat(5) {
                // New notes, notes already shown, and rejected ones ("f…" ids never pass).
                val bundle = (pool.shuffled(random).take(random.nextInt(25)) + shown.shuffled(random).take(random.nextInt(3))).toSet()
                val expected = sorting.updateListWith(shown, bundle)
                val actual = merging.updateListWith(shown, bundle)
                assertEquals(expected.map { it.idHex }, actual.map { it.idHex }, "round $round, cap $cap")
                shown = expected
            }
        }
    }

    @Test
    fun aBundleOlderThanAFullListReturnsItUnchanged() {
        val shown = (0 until 10).map { note(it, 1_000L - it) }
        val older = (100 until 120).map { note(it, 10L) }.toSet()
        assertSame(shown, Merging(10).updateListWith(shown, older))
    }

    @Test
    fun aShownListOutOfOrderFallsBackToTheFullSort() {
        val shown = listOf(note(1, 10L), note(2, 20L))
        val bundle = setOf(note(3, 15L))
        assertEquals(Sorting(10).updateListWith(shown, bundle), Merging(10).updateListWith(shown, bundle))
    }
}
