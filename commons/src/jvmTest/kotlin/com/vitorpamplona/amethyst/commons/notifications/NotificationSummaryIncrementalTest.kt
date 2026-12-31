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
import com.vitorpamplona.amethyst.commons.feeds.CardFeedState
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.UserContext
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.observables.CandidateSet
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import java.util.UUID
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The counts built up bundle by bundle are the ones a first count of the same notes gives, and both
 * are what the notes themselves add up to.
 */
class NotificationSummaryIncrementalTest {
    private val me = "a".repeat(64)
    private val them = "b".repeat(64)
    private val sig = "0".repeat(128)
    private val now = TimeUtils.now()

    private fun note(event: Event) = Note(event.id).also { it.event = event }

    /** Every kind counted, for me and for someone else, from me and from someone else. */
    private fun random(
        random: Random,
        i: Int,
    ): Event {
        val id = "%064x".format(i)
        val to = if (random.nextBoolean()) me else them
        val from = if (random.nextInt(4) == 0) me else them
        val createdAt = now - random.nextLong(6L * TimeUtils.ONE_DAY)
        val p = arrayOf("p", to)
        return when (random.nextInt(7)) {
            0 -> ReactionEvent(id, from, createdAt, arrayOf(p), "+", sig)
            1 -> RepostEvent(id, from, createdAt, arrayOf(p), "", sig)
            2 -> GenericRepostEvent(id, from, createdAt, arrayOf(p), "", sig)
            3 -> ZapReceiptEvent(id, from, createdAt, arrayOf(p), "", sig)
            4 -> OnchainZapEvent(id, from, createdAt, if (random.nextBoolean()) arrayOf(p, arrayOf("amount", "${i + 1}")) else arrayOf(p), "", sig)
            5 -> Bolt12ZapEvent(id, from, createdAt, if (random.nextBoolean()) arrayOf(p, arrayOf("amount", "${(i + 1) * 1000}")) else arrayOf(p), "", sig)
            else -> TextNoteEvent(id, from, createdAt, if (random.nextBoolean()) arrayOf(p) else arrayOf(p, arrayOf("q", "c".repeat(64), "", me)), "hi", sig)
        }
    }

    private fun summary(first: Set<Note>): NotificationSummaryState {
        val account = mockk<Account>().also { every { it.userProfile() } returns User(me, UserContext { AddressableNote(it) }) }
        val candidates = mockk<CandidateSet>().also { every { it.snapshot() } returns first }
        return NotificationSummaryState(account, candidates)
    }

    private suspend fun NotificationSummaryState.shown(): List<Any?> =
        listOf(chartData.value) +
            NotificationSummaryPeriod.entries.flatMap { period ->
                setSummaryPeriod(period)
                listOf(summaryReplyCount.first(), summaryBoostCount.first(), summaryReactionCount.first(), summaryZapAmount.first())
            }

    @Test
    fun bundlesAddUpToAFirstCount() =
        runBlocking {
            val random = Random(5)
            val notes = (0 until 1_000).map { note(random(random, it)) }

            val whole = summary(notes.toSet())
            whole.initializeSuspend()

            val built = summary(notes.take(200).toSet())
            built.initializeSuspend()
            // Overlapping bundles: a note already counted must not count twice.
            notes.drop(100).windowed(size = 40, step = 25, partialWindows = true).chunked(3).forEach { bundles ->
                built.addToStatsSuspend(bundles.map { it.toSet() }.toSet())
            }

            assertEquals(whole.shown(), built.shown())

            val chart = whole.chartData.value!!
            val mine = notes.mapNotNull { it.event }.filter { it.tags.any { tag -> tag[0] == "p" && tag[1] == me } }
            assertEquals(mine.count { it is ReactionEvent && it.pubKey != me }, chart.reactions.sum().toInt())
            assertEquals(
                mine.sumOf { event ->
                    when (event) {
                        is OnchainZapEvent -> event.claimedAmountInSats() ?: 0L
                        is Bolt12ZapEvent -> (event.amount() ?: 0L) / 1000
                        else -> 0L
                    }
                },
                chart.zaps.sumOf { it.toDouble() }.toLong(),
            )
            assertEquals(
                mine.count { it.pubKey != me && (it is RepostEvent || it is GenericRepostEvent || it is TextNoteEvent) },
                (chart.boosts.sum() + chart.replies.sum()).toInt(),
            )
        }

    @Test
    fun aBundleForSomeoneElseChangesNothing() =
        runBlocking {
            val state = summary(emptySet())
            state.initializeSuspend()
            val before = state.chartData.value
            state.addToStatsSuspend(setOf(setOf(note(ReactionEvent("1".repeat(64), me, now, arrayOf(arrayOf("p", them)), "+", sig)))))
            assertSame(before, state.chartData.value)
        }

    private fun hex64() = (UUID.randomUUID().toString() + UUID.randomUUID().toString()).replace("-", "")

    private fun consume(event: Event) = LocalCache.getOrCreateNote(event.id).also { assertTrue(LocalCache.justConsume(event, null, true)) }

    @Test
    fun aDeletedNotificationLeavesTheTotals() =
        runBlocking {
            val sender = hex64()
            val kept = consume(ReactionEvent(hex64(), sender, now, arrayOf(arrayOf("p", me)), "+", sig))
            val before = summary(setOf(kept)).also { it.initializeSuspend() }.shown()

            val reaction = consume(ReactionEvent(hex64(), sender, now, arrayOf(arrayOf("p", me)), "+", sig))
            val zap = consume(OnchainZapEvent(hex64(), sender, now, arrayOf(arrayOf("p", me), arrayOf("amount", "21")), "", sig))
            val reply = consume(TextNoteEvent(hex64(), sender, now, arrayOf(arrayOf("p", me)), "hi", sig))
            val gone = setOf(reaction, zap, reply)
            val state = summary(gone + kept)
            state.initializeSuspend()

            consume(DeletionRequestEvent(hex64(), sender, now + 1, gone.map { arrayOf("e", it.idHex) }.toTypedArray(), "", sig))
            state.removeFromStatsSuspend(setOf(gone))
            assertEquals(before, state.shown())

            // Told twice, or its arrival handled only now: it stays out.
            state.removeFromStatsSuspend(setOf(gone))
            state.addToStatsSuspend(setOf(gone))
            assertEquals(before, state.shown())
        }

    @Test
    fun aNoteTheCacheOnlyLetGoOfStaysInTheTotals() =
        runBlocking {
            val notes = setOf(note(ReactionEvent(hex64(), them, now, arrayOf(arrayOf("p", me)), "+", sig)))
            val state = summary(notes)
            state.initializeSuspend()
            val before = state.shown()
            // Pruning reports it like a deletion, with no deletion of it known.
            state.removeFromStatsSuspend(setOf(notes))
            assertEquals(before, state.shown())
        }

    @Test
    fun theTotalsMoveWithTheClock() =
        runBlocking {
            var clock = now
            val account = mockk<Account>().also { every { it.userProfile() } returns User(me, UserContext { AddressableNote(it) }) }
            val candidates = mockk<CandidateSet>().also { every { it.snapshot() } returns setOf(note(ReactionEvent(hex64(), them, now, arrayOf(arrayOf("p", me)), "+", sig))) }
            val state = NotificationSummaryState(account, candidates, now = { clock }, ticks = flowOf(Unit))
            state.initializeSuspend()
            assertEquals("1", state.summaryReactionCount.first())
            assertEquals(
                1f,
                state.chart
                    .first()!!
                    .reactions
                    .last(),
            )

            // A day later, and nothing arrived.
            clock = now + 25L * TimeUtils.ONE_HOUR
            assertEquals("0", state.summaryReactionCount.first())
            assertEquals(
                0f,
                state.chart
                    .first()!!
                    .reactions
                    .last(),
            )
            assertEquals(
                1f,
                state.chart
                    .first()!!
                    .reactions
                    .sum(),
            )

            clock = now + 8L * TimeUtils.ONE_DAY
            state.setSummaryPeriod(NotificationSummaryPeriod.LAST_7D)
            assertEquals("0", state.summaryReactionCount.first())
        }

    @Test
    fun aNotificationWhoseDeletionCameFirstMakesNoCard() {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val sender = hex64()
            val shown = consume(TextNoteEvent(hex64(), sender, now, arrayOf(arrayOf("p", me)), "shown", sig))
            val late = consume(TextNoteEvent(hex64(), sender, now, arrayOf(arrayOf("p", me)), "late", sig))
            val filter =
                object : AdditiveFeedFilter<Note>() {
                    override fun feedKey(): Any = "cards"

                    override fun feed(): List<Note> = emptyList()

                    override fun applyFilter(newItems: Set<Note>): Set<Note> = newItems

                    override fun sort(items: Set<Note>): List<Note> = items.toList()
                }
            val cards = CardFeedContentState(filter, scope)
            cards.invalidateData()
            waitUntil { cards.feedContent.value is CardFeedState.Empty }

            consume(DeletionRequestEvent(hex64(), sender, now + 1, arrayOf(arrayOf("e", late.idHex)), "", sig))
            cards.deleteFromFeed(setOf(late))
            cards.updateFeedWith(setOf(late, shown))
            waitUntil { cards.visibleNotes().isNotEmpty() }
            assertEquals(listOf(shown.idHex), cards.visibleNotes().map { it.id() })
        } finally {
            scope.cancel()
        }
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertTrue(condition(), "timed out")
    }
}
