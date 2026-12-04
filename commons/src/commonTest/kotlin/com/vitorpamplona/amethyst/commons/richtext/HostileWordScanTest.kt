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
package com.vitorpamplona.amethyst.commons.richtext

import com.vitorpamplona.amethyst.commons.model.ImmutableListOfLists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * The checks that run on every note in a feed, on the main thread, must stay about linear in the
 * note: the Markdown sniff looked ahead on the line from every opener (64 KB of `[` took 0.8 s),
 * and custom emoji were matched by asking each of the note's emoji tags about each word.
 *
 * As in `HostileInputTest`, a hostile input is timed against ordinary text of its length on the
 * same binary, so the check measures the shape, not the machine.
 */
class HostileWordScanTest {
    private var salt = 0

    /** A fresh copy of [text] each time: isMarkdown caches its answer by content. */
    private fun fresh(text: String) = text + " " + (salt++)

    private fun checkLinear(
        name: String,
        input: String,
        run: (String) -> Unit,
    ) {
        val ordinary = ORDINARY.repeat(input.length / ORDINARY.length + 1).take(input.length)
        repeat(2) {
            run(fresh(ordinary))
            run(fresh(input))
        }
        var ordinaryTook = Duration.INFINITE
        var took = Duration.INFINITE
        var budget = Duration.INFINITE
        var round = 0
        while (round++ < ROUNDS && took >= budget) {
            ordinaryTook = minOf(ordinaryTook, timed { run(fresh(ordinary)) })
            took = minOf(took, timed { run(fresh(input)) })
            budget = maxOf(FLOOR, ordinaryTook * SLOWER_THAN_ORDINARY)
        }
        assertTrue(took < budget, "$name: took $took, budget $budget (ordinary text took $ordinaryTook)")
    }

    private fun sniff(text: String) {
        CachedRichTextParser.isMarkdown(text)
    }

    @Test
    fun openBrackets() = checkLinear("brackets", "[".repeat(64_000), ::sniff)

    @Test
    fun bracketsWithOpenParens() = checkLinear("bracket parens", "[a](".repeat(16_000), ::sniff)

    @Test
    fun unclosedStars() = checkLinear("stars", "*a ".repeat(21_000), ::sniff)

    @Test
    fun unclosedUnderscores() = checkLinear("underscores", "_a ".repeat(21_000), ::sniff)

    @Test
    fun theSniffStillFindsMarkdown() {
        assertTrue(CachedRichTextParser.isMarkdown("see [the docs](https://example.com) here"))
        assertTrue(CachedRichTextParser.isMarkdown("[[a] [b](https://example.com)"))
        assertTrue(CachedRichTextParser.isMarkdown("*a *b* c"))
        assertTrue(CachedRichTextParser.isMarkdown("_a _b_ c"))
        assertTrue(CachedRichTextParser.isMarkdown("[a](b [c](d)"))
        assertFalse(CachedRichTextParser.isMarkdown("5 * 3 = 15 and [not a link]"))
        assertFalse(CachedRichTextParser.isMarkdown("[a] (b) [c]\n(d)"))
    }

    /** 10,000 emoji tags and 10,000 words with a colon: every word asked every tag. */
    @Test
    fun manyEmojiTags() {
        val tags = ImmutableListOfLists((1..10_000).map { arrayOf("emoji", "e$it", "https://example.com/$it.png") }.toTypedArray())
        val text = "a:b ".repeat(10_000)
        var ordinaryTook = Duration.INFINITE
        var took = Duration.INFINITE
        var round = 0
        RichTextParser().parseText(fresh(text), EMPTY, null)
        RichTextParser().parseText(fresh(text), tags, null)
        while (round++ < ROUNDS && (took >= maxOf(FLOOR, ordinaryTook * SLOWER_THAN_ORDINARY))) {
            ordinaryTook = minOf(ordinaryTook, timed { RichTextParser().parseText(fresh(text), EMPTY, null) })
            took = minOf(took, timed { RichTextParser().parseText(fresh(text), tags, null) })
        }
        assertTrue(took < maxOf(FLOOR, ordinaryTook * SLOWER_THAN_ORDINARY), "emoji: took $took, without tags $ordinaryTook")
    }

    @Test
    fun emojiAreStillFound() {
        val tags = ImmutableListOfLists(arrayOf(arrayOf("emoji", "soapbox", "https://example.com/s.png")))

        fun kinds(text: String) =
            RichTextParser()
                .parseText(text, tags, null)
                .paragraphs
                .flatMap { it.words }
                .map { it::class.simpleName }
        assertEquals(listOf("EmojiSegment"), kinds(":soapbox:"))
        assertEquals(listOf("EmojiSegment"), kinds("hi:soapbox:!"))
        assertEquals(listOf("EmojiSegment"), kinds(":nope:soapbox:"))
        assertFalse("EmojiSegment" in kinds(":soapboxes:"))
        assertFalse("EmojiSegment" in kinds("a:b:c"))
    }

    private companion object {
        const val SLOWER_THAN_ORDINARY = 10
        const val ROUNDS = 5
        val FLOOR = 100.milliseconds
        val EMPTY = ImmutableListOfLists<String>(emptyArray())
        const val ORDINARY = "Some ordinary words in a note, with a link https://example.com/a and a #hashtag.\n"

        fun timed(block: () -> Unit): Duration {
            val start = TimeSource.Monotonic.markNow()
            block()
            return start.elapsedNow()
        }
    }
}
