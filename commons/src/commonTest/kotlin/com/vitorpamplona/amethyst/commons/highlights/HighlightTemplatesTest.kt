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
package com.vitorpamplona.amethyst.commons.highlights

import com.vitorpamplona.amethyst.commons.highlights.actions.HighlightTemplates
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The highlights the app's highlight composer and `amy highlight` both build. */
class HighlightTemplatesTest {
    private val author = "1".repeat(64)
    private val friend = "2".repeat(64)

    @Test
    fun aHighlightOfAnArticleNamesItAndItsAuthor() {
        val template =
            HighlightTemplates.highlight(
                HighlightTemplates.Source(quote = "  a line  ", address = "30023:$author:post", author = author),
                comment = "so true #quotes https://example.com",
                mentions = listOf(PTag(friend)),
            )!!
        assertEquals(9802, template.kind)
        assertEquals("a line", template.content)
        assertTrue(template.tags.any { it[0] == "a" && it[1] == "30023:$author:post" })
        assertTrue(template.tags.any { it[0] == "p" && it[1] == author })
        assertTrue(template.tags.any { it[0] == "p" && it[1] == friend })
        assertTrue(template.tags.any { it[0] == "comment" && it[1] == "so true #quotes https://example.com" })
        assertTrue(template.tags.any { it[0] == "t" && it[1] == "quotes" })
        assertTrue(template.tags.any { it[0] == "r" && it[1].startsWith("https://example.com") })
    }

    @Test
    fun aBlankQuoteOrCommentIsDropped() {
        assertNull(HighlightTemplates.highlight(HighlightTemplates.Source(quote = "  ")))
        val template = HighlightTemplates.highlight(HighlightTemplates.Source(quote = "q", url = " https://site.example/page "), comment = "  ")!!
        assertTrue(template.tags.none { it[0] == "comment" })
        assertTrue(template.tags.any { it[0] == "r" && it[1] == "https://site.example/page" })
    }

    /** NIP-84: without the marker a reader takes the comment's link for the source and its mention for the author. */
    @Test
    fun whatTheCommentCitesIsMarkedAMention() {
        val template = HighlightTemplates.highlight(HighlightTemplates.Source(quote = "q", url = "https://site.example/page"), "see https://other.example", listOf(PTag(friend)))!!
        assertTrue(template.tags.single { it[0] == "p" }.last() == "mention")
        assertTrue(template.tags.single { it[0] == "r" && "other.example" in it[1] }.last() == "mention")
        assertTrue(template.tags.single { it[0] == "r" && "site.example" in it[1] }.last() != "mention")
    }

    @Test
    fun aHighlightCarriesItsContentWarningAndExpiration() {
        val template =
            HighlightTemplates.highlight(
                HighlightTemplates.Source(quote = "q", url = "https://site.example/page"),
                contentWarning = "spoiler",
                expiration = 1_900_000_000L,
            )!!
        assertTrue(template.tags.any { it[0] == "content-warning" && it[1] == "spoiler" })
        assertTrue(template.tags.any { it[0] == "expiration" && it[1] == "1900000000" })

        val plain = HighlightTemplates.highlight(HighlightTemplates.Source(quote = "q"))!!
        assertTrue(plain.tags.none { it[0] == "content-warning" || it[0] == "expiration" })
    }
}
