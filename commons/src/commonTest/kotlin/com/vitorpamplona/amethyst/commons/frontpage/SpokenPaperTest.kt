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
package com.vitorpamplona.amethyst.commons.frontpage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpokenPaperTest {
    private val cite = "https://jumble.social/notes/nevent1qqsabc"

    private fun source(text: String = "Source") = "<a href=\"$cite\" target=\"_blank\">$text</a>"

    private fun read(body: String) = spokenPaper("<!doctype html><html lang=\"pt-BR\"><head><title>The Nostr Observer</title><style id=\"house\">p > a { color: red }</style></head><body>$body</body></html>", code = "64CA67")

    @Test
    fun aFrontPageIsReadStoryByStoryWithoutItsFurniture() {
        val paper =
            read(
                """
                <!-- sections: The Diary · Long Reads -->
                <div class="sheet">
                <div class="folio"><span>Vol. I · No. 48</span><span>Friday</span></div>
                <header class="masthead"><h1><span class="the">The</span> Nostr Observer</h1><p class="motto">All of it</p></header>
                <div class="dateline"><span>554 of 11,106 events</span></div>
                <section class="fold"><div class="col">
                  <p class="kicker">Relays</p>
                  <h2 class="lead-head">Relay answers<br>in three seconds</h2>
                  <figure class="lead-art"><img src="https://img.example/a.jpg" alt="A relay"><figcaption>Not said</figcaption></figure>
                  <p>Alice &amp; Bob tried it. <q>Then it went quiet</q> (${source()}).</p>
                  <p>It came back.</p>
                </div></section>
                <section class="band"><div class="band-head"><h2>The Diary</h2></div>
                  <h3>Good morning</h3><p>Nine people said it.</p>
                </section>
                <div class="agate"><div class="cell"><div class="box-head">On air</div><div class="wire-item">FIERCE is live</div></div></div>
                <footer>Set in Georgia</footer>
                <p>This edition Vol. I · No. 48, made from the reading coded 64CA67.</p>
                </div>
                """,
            )
        assertEquals("pt-BR", paper.language)
        assertEquals(
            listOf(
                SpokenStory("Relay answers in three seconds", listOf("Relay answers in three seconds", "Alice & Bob tried it. Then it went quiet.", "It came back.")),
                SpokenStory("Good morning", listOf("The Diary", "Good morning", "Nine people said it.")),
                SpokenStory("On air", listOf("On air", "FIERCE is live")),
            ),
            paper.stories,
        )
    }

    @Test
    fun theSourceLinkIsLeftOutInAnyLanguageButACitedTitleIsNot() {
        val said = read("<p>Um ${source("Fonte")} dois ${source("Fonte")} três ${source("Fonte")} e ${source("River meetup")}</p>").stories.single().passages
        assertEquals(listOf("Um dois três e River meetup"), said)
    }

    @Test
    fun whatAVoiceWouldSpellOutIsShortened() {
        val said =
            read("<p>See https://www.example.com/a/b?c=d. By npub1sg6plzptd64u62a878hep2kev88swjh3tw00gjsfl8f237lmu63q0uf63m · today</p>")
                .stories
                .single()
                .passages
        assertEquals(listOf("See example.com By, today"), said)
    }

    @Test
    fun whatTheSourceLinkLeavesBehindIsTidied() {
        fun said(p: String) =
            read("<p>$p</p>")
                .stories
                .single()
                .passages
                .single()
        assertEquals("a responsible disclosure.", said("<q>a responsible disclosure.</q> (${source()})."))
        assertEquals("needs?", said("<q>needs?</q> (${source()})."))
        assertEquals("(Before: 1,068 H/s, After: 1,401 H/s)", said("(<q>Before: 1,068 H/s, After: 1,401 H/s</q>, ${source()})"))
        assertEquals("well... then", said("well... then"))
    }

    @Test
    fun aQuoteKeepsTheNameUnderIt() {
        fun said(html: String) = read(html).stories.flatMap { it.passages }
        assertEquals(listOf("We are closing.", "Alice"), said("<blockquote><p>We are closing.</p><footer>Alice</footer></blockquote><footer>Set in Georgia</footer>"))
        assertEquals(
            listOf("We are closing.", "Alice"),
            said("<figure><blockquote>We are closing.</blockquote><figcaption>Alice</figcaption></figure><figure><img src='a'><figcaption>A door</figcaption></figure>"),
        )
    }

    @Test
    fun tableCellsArePausesAndRowsAreParagraphs() {
        val said = read("<table><tr><th>Day</th><th>High</th></tr><tr><td>Friday</td><td>65</td></tr></table>").stories.single().passages
        assertEquals(listOf("Day, High", "Friday, 65"), said)
    }

    @Test
    fun aHeadlineWithNothingUnderItIsStillSaid() {
        assertEquals(listOf(SpokenStory("Quiet day", listOf("Quiet day"))), read("<h2>Quiet day</h2>").stories)
        assertEquals(emptyList(), read("").stories)
    }

    @Test
    fun brokenMarkupNeverThrows() {
        for (html in listOf("", "<", "<p", "a < b <p title=\"x", "<!-- open", "<p>1 < 2</p>", "</p></div>text", "<style>p{}", "<a href=\"note1x\">x")) spokenPaper(html)
        assertEquals(listOf("1 < 2"), spokenPaper("<p>1 < 2</p>").stories.single().passages)
    }

    @Test
    fun passagesBreakBetweenSentencesAndLoseNothing() {
        val sentence = "This is a sentence of the paper that says something. "
        val long = sentence.repeat(20).trim()
        val passages = passagesOf(long)
        assertTrue(passages.size > 1)
        assertTrue(passages.all { it.length <= 280 && it.endsWith(".") })
        assertEquals(long, passages.joinToString(" "))

        // No sentence end at all: cut at a space, never mid-word.
        val endless = "word ".repeat(1000).trim()
        assertTrue(passagesOf(endless).all { it.length <= 900 && it.startsWith("word") && it.endsWith("word") })
        // Japanese ends a sentence without a space.
        assertEquals(2, passagesOf("今日は良い天気です。".repeat(50)).size)
    }
}
