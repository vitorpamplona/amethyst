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
package com.vitorpamplona.amethyst.commons.model.cache

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AntiSpamFilterTest {
    private val author = "a".repeat(64)
    private val text = "https://example.com/uploads/gifs/good-morning-51.gif #coffeechain #coffee"

    private fun id(n: Int) = n.toString().padStart(64, '0')

    private fun daysAgo(days: Int) = TimeUtils.now() - days * TimeUtils.ONE_DAY

    private fun note(
        n: Int,
        createdAt: Long,
    ): Event = TextNoteEvent(id(n), author, createdAt, emptyArray(), text, "")

    private fun AntiSpamFilter.hidesAuthor() = spamMessages.snapshot().values.any { it.shouldHide() }

    @Test
    fun fiveRecentCopiesHideTheAuthor() {
        val filter = AntiSpamFilter()
        val dropped = (1..4).count { filter.isSpam(note(it, daysAgo(it)), null) }
        assertEquals(3, dropped)
        assertFalse(filter.hidesAuthor())

        assertTrue(filter.isSpam(note(5, daysAgo(89)), null))
        assertTrue(filter.hidesAuthor())
    }

    @Test
    fun copiesOlderThanThreeMonthsAreNeverSpam() {
        val filter = AntiSpamFilter()
        (1..10).forEach { assertFalse(filter.isSpam(note(it, daysAgo(90 + it)), null)) }
        assertFalse(filter.hidesAuthor())
    }

    @Test
    fun oldCopiesDoNotAddUpWithRecentOnes() {
        val filter = AntiSpamFilter()
        (1..4).forEach { filter.isSpam(note(it, daysAgo(it)), null) }
        (5..10).forEach { assertFalse(filter.isSpam(note(it, daysAgo(90 + it)), null)) }
        assertFalse(filter.hidesAuthor())
    }

    private fun article(
        n: Int,
        createdAt: Long,
        pubKey: String = author,
    ): Event = LongFormContentEvent(id(n), pubKey, createdAt, arrayOf(arrayOf("d", "copy-$n"), arrayOf("title", "Hi")), text, "")

    @Test
    fun oneArticleUnderFiveAddressesHidesTheAuthor() {
        val filter = AntiSpamFilter()
        // A renamed article is a copy under a new address: not dropped until it is clearly spam.
        (1..4).forEach { assertFalse(filter.isSpam(article(it, daysAgo(1)), null)) }
        assertFalse(filter.hidesAuthor())
        assertTrue(filter.isSpam(article(5, daysAgo(1)), null))
        assertTrue(filter.hidesAuthor())
    }

    @Test
    fun oldAddressablesAreNeverSpam() {
        val filter = AntiSpamFilter()
        (1..6).forEach { assertFalse(filter.isSpam(article(it, daysAgo(91)), null)) }
        assertFalse(filter.hidesAuthor())
    }

    @Test
    fun someoneWhoseTextIsCopiedIsNeitherFlaggedNorDropped() {
        val filter = AntiSpamFilter()
        val victim = "b".repeat(64)
        filter.isSpam(note(1, daysAgo(1)), null)
        assertFalse(filter.isSpam(TextNoteEvent(id(2), victim, daysAgo(1), emptyArray(), text, ""), null))
        assertFalse(filter.isSpam(article(20, daysAgo(1), victim), null))
        (3..6).forEach { filter.isSpam(note(it, daysAgo(1)), null) }

        assertEquals(
            listOf(author),
            filter.spamMessages
                .snapshot()
                .values
                .filter { it.shouldHide() }
                .map { it.pubkeyHex },
        )
    }

    @Test
    fun aReleasedAuthorIsCountedButNoLongerDropped() {
        val filter = AntiSpamFilter()
        (1..5).forEach { filter.isSpam(note(it, daysAgo(it)), null) }
        assertEquals((2..5).map { id(it) }, filter.release(author).map { it.event.id })
        assertEquals(emptyList(), filter.release(author))

        assertFalse(filter.isSpam(note(6, daysAgo(1)), null))
        assertEquals(
            6,
            filter
                .repeatedPosts(author)
                .single()
                .postedAt.size,
        )
    }

    @Test
    fun theRepeatedPostsSayWhatGotTheAuthorFlagged() {
        val filter = AntiSpamFilter()
        val times = (1..5).map { daysAgo(it) }
        times.take(4).forEachIndexed { i, time -> filter.isSpam(note(i, time), null) }
        assertEquals(emptyList(), filter.repeatedPosts(author))

        filter.isSpam(note(4, times[4]), null)
        // The same copy again, from another relay, is not one more.
        filter.isSpam(note(4, times[4]), null)

        val posts = filter.repeatedPosts(author)
        assertEquals(1, posts.size)
        assertEquals(text, posts[0].sample.content)
        assertEquals(times, posts[0].postedAt)
        assertEquals(emptyList(), filter.repeatedPosts("b".repeat(64)))
    }
}
