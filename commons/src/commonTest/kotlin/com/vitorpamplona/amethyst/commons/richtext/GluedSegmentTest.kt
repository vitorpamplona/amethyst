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

import com.vitorpamplona.amethyst.commons.content.NostrInline
import com.vitorpamplona.amethyst.commons.content.NostrInlinePass
import com.vitorpamplona.amethyst.commons.content.Text
import com.vitorpamplona.amethyst.commons.model.EmptyTagList
import com.vitorpamplona.amethyst.commons.rendering.BodySpans
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The words with each [GluedSegment] replaced by its parts, for tests about what the parser detects. */
internal fun List<Segment>.unglued(): List<Segment> = flatMap { if (it is GluedSegment) it.parts else listOf(it) }

/** A link keeps the text glued to it: no front end may show a space the author did not type. */
class GluedSegmentTest {
    private val relays = "DM relay set. relay.ditto.pub, nos.lol, nostr.mom, relay.primal.net all work for DMs"

    private fun parse(text: String) = RichTextParser().parseText(text, EmptyTagList, null).paragraphs

    private fun words(text: String) = parse(text).flatMap { it.words }

    private fun shown(text: String) = parse(text).joinToString("\n") { p -> p.words.joinToString(" ") { it.segmentText } }

    @Test
    fun commaStaysOnTheLink() {
        assertEquals(relays, shown(relays))
        val glued = words(relays).filterIsInstance<GluedSegment>()
        assertEquals(listOf("relay.ditto.pub,", "nos.lol,", "nostr.mom,"), glued.map { it.segmentText })
        glued.forEach { assertIs<SchemelessUrlSegment>(it.parts.first()) }
        assertIs<SchemelessUrlSegment>(words(relays).single { it.segmentText == "relay.primal.net" })
    }

    @Test
    fun textIsShownAsTyped() {
        listOf(
            "see (https://example.com/a) now",
            "see:https://example.com/a.",
            "ask user@example.com, or wss://relay.damus.io.",
            "ああexample.comああ",
            "by (@npub1hgvtv4zn2l8l3ef34n87r4sf5s00xq3lhgr3mvwt7kn8gjxpjprqc89jnv), ok",
            "two https://example.com/a,https://example.com/b here",
        ).forEach { assertEquals(it, shown(it)) }
    }

    @Test
    fun mentionsAreShownAsTyped() {
        val npub = "nostr:npub1gcxzte5zlkncx26j68ez60fzkvtkm9e0vrwdcvsjakxf9mu9qewqlfnj5z"
        val nprofile = "nostr:nprofile1qqsyvrp9u6p0mfur9dfdru3d853tx9mdjuhkphxuxgfwmryja7zsvhqpz4mhxue69uhhyetvv9ujuerpd46hxtnfduhsq7vre5"

        listOf(npub, nprofile).forEach { mention ->
            listOf("hi M, ok", "hi M. Ok", "by (M), ok", "M's note", "\"M\" ok", "cc:M; ok", "M! M? M: ok", "M,M ok", "こんにちはMさん ok").forEach {
                val text = it.replace("M", mention)
                assertEquals(text, shown(text))
                assertTrue(words(text).unglued().any { word -> word is BechSegment }, "no mention found in `$text`")
            }
        }
    }

    @Test
    fun hashtagsAreShownAsTyped() {
        listOf(
            "hi #nostr, ok",
            "by (#nostr), ok",
            "#nostr's #nostr! #nostr? #nostr: #nostr; #nostr... ok",
            "#nostr,#bitcoin #nostr#bitcoin #nostr/#bitcoin ok",
            "nos.lol #nostr, ok",
            "nos.lol,#nostr, ok",
            "#nostr:https://example.com/a, ok",
            "https://example.com/a#nostr, ok",
            "こんにちは#nostrさん ok",
        ).forEach { assertEquals(it, shown(it)) }

        val glued = assertIs<GluedSegment>(words("#nostr:https://example.com/a, ok").first())
        assertEquals("nostr", assertIs<HashTagSegment>(glued.parts[0]).hashtag)
        assertIs<LinkSegment>(glued.parts[1])
    }

    @Test
    fun hashtagsNextToPunctuationAreFound() {
        mapOf(
            "by (#nostr), ok" to listOf("nostr"),
            "\"#nostr\" '#nostr' [#nostr] ok" to listOf("nostr", "nostr", "nostr"),
            "\u201C#nostr\u201D \u00AB#nostr\u00BB #nostr\u2019s ok" to listOf("nostr", "nostr", "nostr"),
            "#nostr,#bitcoin #nostr#bitcoin #nostr/#bitcoin ok" to listOf("nostr", "bitcoin", "nostr", "bitcoin", "nostr", "bitcoin"),
            "(#a,#b,#c) ok" to listOf("a", "b", "c"),
            "nos.lol,#nostr, ok" to listOf("nostr"),
            "(nos.lol),#nostr ok" to listOf("nostr"),
        ).forEach { (text, expected) ->
            assertEquals(text, shown(text))
            assertEquals(expected, words(text).unglued().filterIsInstance<HashTagSegment>().map { it.hashtag }, text)
        }

        val tags = words("(#a,#b)").unglued()
        assertEquals(listOf("(", "#a,", "#b)"), tags.map { it.segmentText })
    }

    /** Media stays a word of its own, and the pieces beside it still touch each other. */
    @Test
    fun piecesBesideMediaStayGlued() {
        val image = "https://example.com/a.jpg"
        mapOf(
            "(#nostr) and (#nostr)$image" to "(#nostr) and (#nostr) $image",
            "see nos.lol,$image ok" to "see nos.lol, $image ok",
            "nos.lol,$image, ok" to "nos.lol, $image , ok",
        ).forEach { (text, expected) -> assertEquals(expected, shown(text)) }
    }

    @Test
    fun otherHashSignsAreNotHashtags() {
        listOf("C#sharp ok", "tag:#nostr ok", "it&#39;s &#39; ok", "(#) (##a) ok", "(#[0]) ok", "a/#b ok", "nos.lol/#nostr ok", "https://example.com/a,#nostr ok").forEach { text ->
            assertEquals(text, shown(text))
            assertTrue(words(text).unglued().none { it is HashTagSegment }, text)
        }
    }

    @Test
    fun theSharedSpansHaveNoExtraSpace() {
        assertEquals(relays, BodySpans.parse(relays, emptyArray()).spans.joinToString("") { it.text })
    }

    @Test
    fun theMarkupPassHasNoExtraSpace() {
        val inlines = NostrInlinePass(EmptyTagList).inlines("a relay.ditto.pub, b")
        val link = inlines.indexOfFirst { it is NostrInline }
        assertEquals(", b", (inlines[link + 1] as Text).text)
    }

    @Test
    fun mediaStaysItsOwnWord() {
        val parsed = words("pic:https://example.com/a.jpg, nice")
        assertTrue(parsed.none { it is GluedSegment })
        assertEquals(1, parsed.count { it is ImageSegment })
    }

    @Test
    fun mathAndLinksGluedTogetherAreBothFound() {
        val parsed = words("\$x^2\$https://example.com/a").unglued()
        assertEquals(listOf("\$x^2\$", "https://example.com/a"), parsed.map { it.segmentText })
        assertIs<MathSegment>(parsed[0])
        assertIs<LinkSegment>(parsed[1])
    }

    @Test
    fun mathGluedAroundALinkIsStillDrawn() {
        val parsed = words("nos.lol(\$x\$)").unglued()
        assertIs<SchemelessUrlSegment>(parsed[0])
        assertEquals(")", assertIs<MathSegment>(parsed[1]).trailing)

        val suffixed = words("\$x\$(https://example.com/a)").unglued()
        assertIs<MathSegment>(suffixed[0])
        assertIs<LinkSegment>(suffixed[1])
    }

    @Test
    fun aDollarInFrontOfALinkDoesNotOpenMath() {
        val parsed = words("\$https://example.com/a costs 5\$ now").unglued()
        assertTrue(parsed.none { it is MathSegment })
        assertEquals("https://example.com/a", parsed.single { it is LinkSegment }.segmentText)
    }

    @Test
    fun theSeparatorInTheTextIsHarmless() {
        assertEquals("ab nos.lol, c", shown("a${MathParser.GLUE}b nos.lol, c"))
    }

    @Test
    fun blankLineBeforeAPreviewStillDrops() {
        assertEquals(2, dropBlankLinesAroundBlocks(parse("hi\n\nhttps://example.com/a, there"), canPreview = true).size)
        assertEquals(3, dropBlankLinesAroundBlocks(parse("hi\n\nhttps://example.com/a, there"), canPreview = false).size)
    }
}
