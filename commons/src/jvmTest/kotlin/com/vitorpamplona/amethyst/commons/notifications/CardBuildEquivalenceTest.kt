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
package com.vitorpamplona.amethyst.commons.notifications

import com.vitorpamplona.amethyst.commons.feeds.AdditiveFeedFilter
import com.vitorpamplona.amethyst.commons.feeds.Card
import com.vitorpamplona.amethyst.commons.feeds.NotificationFeedOrderCard
import com.vitorpamplona.amethyst.commons.feeds.sortedByDefaultFeedOrder
import com.vitorpamplona.amethyst.commons.model.CombinedZap
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.search.calendar.LocalClock
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.util.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The notification card build was rewritten to stop being quadratic in a post's reactions and
 * zaps and to convert only the days that can reach the list. [reference] is the build it
 * replaced, kept as the oracle: the cards must come out the same, in the same order.
 */
class CardBuildEquivalenceTest {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val sig = "0".repeat(128)
    private val me = "%064x".format(1)

    @AfterTest
    fun tearDown() = scope.cancel()

    private class ListFilter(
        val all: List<Note>,
        val cap: Int,
    ) : AdditiveFeedFilter<Note>() {
        override fun feedKey(): Any = "cards"

        override fun limit() = cap

        override fun feed(): List<Note> = sort(all.toSet())

        override fun applyFilter(newItems: Set<Note>): Set<Note> = newItems

        override fun sort(items: Set<Note>): List<Note> = items.sortedByDefaultFeedOrder()
    }

    private fun id(
        prefix: Int,
        i: Int,
    ) = "%08x".format(prefix) + "%056x".format(i)

    private fun dataset(seed: Long): List<Note> {
        val random = Random(seed)
        val start = 1_700_000_000L
        val span = 20 * 86_400
        val posts = (0 until 8).map { i -> Note(id(1, i)).also { it.event = TextNoteEvent(it.idHex, me, start, emptyArray(), "post", sig) } }
        val out = mutableListOf<Note>()
        repeat(1_500) { i ->
            val post = posts[random.nextInt(posts.size)]
            val at = start + random.nextInt(span)
            val author = "%064x".format(100 + random.nextInt(500))
            val note = Note(id(2, i))
            when (random.nextInt(5)) {
                0 -> {
                    note.event = RepostEvent(note.idHex, author, at, arrayOf(arrayOf("e", post.idHex)), "", sig)
                    note.replyTo = listOf(post)
                }

                1 -> {
                    val request = Note(id(3, i)).also { it.event = ZapRequestEvent(it.idHex, author, at, arrayOf(arrayOf("e", post.idHex)), "", sig) }
                    note.event = ZapReceiptEvent(note.idHex, author, at, arrayOf(arrayOf("e", post.idHex)), "", sig)
                    note.replyTo = listOf(post)
                    post.addZap(request, note)
                }

                2 -> {
                    note.event = TextNoteEvent(note.idHex, author, at, arrayOf(arrayOf("p", me)), "hi", sig)
                }

                else -> {
                    note.event = ReactionEvent(note.idHex, author, at, arrayOf(arrayOf("e", post.idHex)), "+", sig)
                    note.replyTo = listOf(post)
                }
            }
            out += note
        }
        return out
    }

    /** The build before the rewrite, for the kinds this dataset has. */
    private fun reference(notes: Collection<Note>): List<Card> {
        val reactionsPerEvent = mutableMapOf<Note, MutableList<Note>>()
        notes.filter { it.event is ReactionEvent }.forEach { note ->
            note.replyTo?.lastOrNull()?.let { reactionsPerEvent.getOrPut(it) { mutableListOf() }.add(note) }
        }
        val zapsPerEvent = mutableMapOf<Note, MutableList<CombinedZap>>()
        notes.filter { it.event is ZapReceiptEvent }.forEach { zapEvent ->
            val zappedPost = zapEvent.replyTo?.lastOrNull() ?: return@forEach
            val zapRequest =
                zappedPost.zaps
                    .filter { it.value == zapEvent }
                    .keys
                    .firstOrNull() ?: return@forEach
            zapsPerEvent.getOrPut(zappedPost) { mutableListOf() }.add(CombinedZap(zapRequest, zapEvent))
        }
        val boostsPerEvent = mutableMapOf<Note, MutableList<Note>>()
        notes.filter { it.event is RepostEvent }.forEach { note ->
            note.replyTo?.lastOrNull()?.let { boostsPerEvent.getOrPut(it) { mutableListOf() }.add(note) }
        }
        val dayCounter = LocalClock.epochDayCounter()
        val allBaseNotes = zapsPerEvent.keys + boostsPerEvent.keys + reactionsPerEvent.keys
        val multiCards =
            allBaseNotes.flatMap { baseNote ->
                val boostsInCard = boostsPerEvent[baseNote] ?: emptyList()
                val reactionsInCard = reactionsPerEvent[baseNote] ?: emptyList()
                val zapsInCard = zapsPerEvent[baseNote] ?: emptyList()
                val singleList = (boostsInCard + zapsInCard.map { it.response } + reactionsInCard).groupBy { dayCounter.epochDay(it.createdAt() ?: 0L) }
                singleList.keys.sorted().flatMap { day ->
                    singleList.getValue(day).sortedWith(compareByDescending<Note> { it.createdAt() }.thenBy { it.idHex }).chunked(30).map { chunk ->
                        MultiSetCard(
                            baseNote,
                            boostsInCard.filter { it in chunk }.toImmutableList(),
                            reactionsInCard.filter { it in chunk }.toImmutableList(),
                            zapsInCard.filter { it.response in chunk }.toImmutableList(),
                        )
                    }
                }
            }
        val textNoteCards = notes.filter { it.event is TextNoteEvent }.map { NoteCard(it) }
        return (multiCards + textNoteCards).sortedWith(NotificationFeedOrderCard)
    }

    private fun fingerprint(card: Card): String =
        when (card) {
            is MultiSetCard -> {
                card.id() + "|" + card.boostEvents.joinToString { it.idHex } + "|" + card.likeEvents.joinToString { it.idHex } + "|" +
                    card.zapEvents.joinToString { it.request.idHex + ">" + it.response.idHex }
            }

            else -> {
                card::class.simpleName + card.id()
            }
        }

    private fun check(
        seed: Long,
        limit: Int,
    ) {
        // In the order every feed hands them over, which the notes inside a card keep.
        val notes = dataset(seed).sortedByDefaultFeedOrder()
        val state = CardFeedContentState(ListFilter(notes, limit), scope)
        val expected = reference(notes).take(limit).map(::fingerprint)
        val actual = state.buildAllCards(notes).map(::fingerprint)
        assertEquals(expected, actual)
    }

    @Test
    fun aFullBuildMakesTheSameCardsAsBefore() = check(seed = 1, limit = 5_000)

    @Test
    fun aCappedBuildKeepsTheSameNewestCards() {
        check(seed = 2, limit = 40)
        check(seed = 3, limit = 200)
    }
}
