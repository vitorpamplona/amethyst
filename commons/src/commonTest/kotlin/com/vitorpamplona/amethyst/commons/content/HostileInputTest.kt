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
package com.vitorpamplona.amethyst.commons.content

import com.vitorpamplona.amethyst.commons.content.asciidoc.AsciiDocToDocument
import com.vitorpamplona.amethyst.commons.content.djot.DjotToDocument
import com.vitorpamplona.amethyst.commons.content.markdown.MarkdownToDocument
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * Text comes from strangers: whatever a note holds must parse without overflowing the stack and in
 * about linear time, and the document must stay shallow enough for the renderer to walk.
 *
 * "About linear" is checked against the same parser on ordinary text, on the same binary: a hostile
 * input may cost at most [SLOWER_THAN_ORDINARY] times what ordinary text of its length costs. A fixed
 * wall-clock budget measured the platform instead of the shape: a Kotlin/Native debug test binary
 * parses Markdown 10 to 25 times slower than the JVM, ordinary text included, so a 4 MB input that
 * takes 0.3 s on the JVM takes 5 s there, while a blow-up (quadratic in the input) still costs
 * thousands of times more than ordinary text on both.
 */
class HostileInputTest {
    private class Format(
        val name: String,
        val parse: (String) -> Document,
    )

    /** How deep [document] nests, blocks and inlines together, walked with a stack. */
    private fun depth(document: Document): Int {
        val stack = ArrayList<Pair<Any, Int>>()
        document.blocks.forEach { stack.add(it to 1) }
        var deepest = 0
        while (stack.isNotEmpty()) {
            val (node, level) = stack.removeAt(stack.size - 1)
            if (level > deepest) deepest = level
            val children: List<Any> =
                when (node) {
                    is ListBlock -> node.items.flatMap { it.blocks }
                    is Paragraph -> node.inlines
                    is Heading -> node.inlines
                    is BlockContainer -> node.blocks
                    is InlineContainer -> node.children
                    else -> emptyList()
                }
            children.forEach { stack.add(it to level + 1) }
        }
        return deepest
    }

    private fun check(
        name: String,
        input: String,
        mustKeep: String,
    ) {
        FORMATS.forEach { format ->
            // Untimed: these warm the JIT up on both sides' paths, and the first is the document
            // the shape checks look at.
            val document = format.parse(input)
            repeat(3) { format.parse(ORDINARY) }
            assertTrue(depth(document) <= Document.MAX_DEPTH * 3, "${format.name}, $name: nests ${depth(document)} deep")
            assertTrue(PlainText.of(document).contains(mustKeep), "${format.name}, $name: lost '$mustKeep'")

            // One sample of each side let a single GC pause, a cold JIT or a descheduled thread
            // on a busy CI box decide the comparison (Windows: markdown blank runs took 765 ms
            // against a 748 ms budget, when the same parse takes a ratio of 1.5 warm). Noise only
            // ever adds time, so each side keeps its best, and the two alternate so that a slow
            // stretch of the machine lands on both. A parse that fits its budget ends the loop, so
            // only a failing input pays for all [ROUNDS]; a blow-up fails every one of them.
            var ordinary = Duration.INFINITE
            var took = Duration.INFINITE
            var budget = Duration.INFINITE
            var round = 0
            while (round++ < ROUNDS && took >= budget) {
                ordinary = minOf(ordinary, timed { format.parse(ORDINARY) })
                took = minOf(took, timed { format.parse(input) })
                budget = maxOf(FLOOR, ordinary / ORDINARY.length * input.length * SLOWER_THAN_ORDINARY)
            }
            assertTrue(took < budget, "${format.name}, $name: took $took, budget $budget (best of $ROUNDS; ordinary text took $ordinary)")
        }
    }

    @Test
    fun deepQuotes() = check("quotes", "> ".repeat(20000) + "deep", "deep")

    @Test
    fun deepGluedQuotes() = check("glued quotes", ">".repeat(3000) + " deep", "deep")

    /**
     * Each level indents two more spaces, so the input grows with the square of the depth: 2,000
     * levels was 4 MB of spaces, which the Markdown parser alone took over 3 s to read in the
     * iOS simulator's debug build. 500 levels (250 KB) is still 15 times [Document.MAX_DEPTH].
     */
    @Test
    fun deepLists() = check("lists", (0 until 500).joinToString("\n") { "  ".repeat(it) + "- item$it" }, "item0")

    @Test
    fun deepEmphasis() = check("emphasis", "*_".repeat(5000) + "deep" + "_*".repeat(5000), "deep")

    @Test
    fun manyUnclosedMarks() = check("unclosed marks", "a *b _c `d <<e [[f footnote:[g ".repeat(3000) + "end", "end")

    @Test
    fun longBlankRunsInLists() = check("blank runs", "* a\n" + "\n".repeat(40000) + "* b", "b")

    /**
     * Quotes and list markers on one line nest as deep as quotes alone, but a cap that counted
     * only `>` let them through: 32 KB of `> - ` ran the Markdown parser out of a 512 MB heap.
     */
    @Test
    fun deepQuotedLists() = check("quoted lists", "> - ".repeat(8000) + "deep", "deep")

    @Test
    fun deepBulletLists() = check("bullet lists", "- ".repeat(8000) + "deep", "deep")

    @Test
    fun deepOrderedLists() = check("ordered lists", "1. ".repeat(6000) + "deep", "deep")

    @Test
    fun deepMixedMarkers() = check("mixed markers", "* + 2) > ".repeat(3000) + "deep", "deep")

    /** Tabs instead of spaces, after a carriage return, behind a code span that marks the note as Markdown. */
    @Test
    fun deepTabbedContainers() = check("tabbed containers", "Hi look npub1`\r" + ">\t-\t".repeat(8000) + "deep", "deep")

    /** Many lines, each as deep as the cap allows: the parser's work per line stays bounded. */
    @Test
    fun manyDeepLines() = check("many deep lines", ("> - 1. ".repeat(20) + "line\n").repeat(1500) + "deep", "deep")

    private companion object {
        /** How many times ordinary text's cost a hostile input may take; the worst measured, on the JVM and on iOS, is about 4. */
        const val SLOWER_THAN_ORDINARY = 10

        /** At most this many timed runs of each side, after an untimed warm-up; each side keeps its fastest. */
        const val ROUNDS = 5

        /**
         * Below this, the timer measures the scheduler, not the input's shape: the emphasis inputs
         * parse in 15-25 ms on the JVM, and with every core busy their best of five still reached
         * 70 ms, against an ordinary-text budget that slow work on a busy box does not inflate as
         * much. Kept under what a tenfold slowdown of the costlier inputs takes on the JVM
         * (blank runs: 25 ms warm, so 250 ms), so that the floor doesn't hide one.
         */
        val FLOOR = 100.milliseconds

        val FORMATS =
            listOf(
                Format("markdown") { text -> MarkdownToDocument().parse(text) },
                Format("djot") { text -> DjotToDocument().parse(text) },
                Format("asciidoc") { text -> AsciiDocToDocument().parse(text) },
            )

        /** About 20 KB of what notes usually hold: headings, prose with marks and links, lists, quotes. */
        val ORDINARY =
            buildString {
                repeat(64) { i ->
                    append("# Section $i\n\n")
                    append("Some ordinary *words* in a [link](https://example.com/$i), with `code` and _more_ words after them.\n")
                    append("A second line of the same paragraph, a little longer, so that the text dominates the marks.\n\n")
                    append("- first item\n- second item with **strong** text\n- third item\n\n")
                    append("> a quoted line\n> and another one\n\n")
                }
            }

        fun timed(block: () -> Unit): Duration {
            val start = TimeSource.Monotonic.markNow()
            block()
            return start.elapsedNow()
        }
    }
}
