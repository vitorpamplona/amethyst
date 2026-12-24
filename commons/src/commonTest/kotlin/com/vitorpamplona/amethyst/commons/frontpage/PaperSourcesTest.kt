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

import com.vitorpamplona.amethyst.commons.frontpage.Fixtures.ALICE
import com.vitorpamplona.amethyst.commons.frontpage.Fixtures.BOB
import com.vitorpamplona.amethyst.commons.frontpage.Fixtures.event
import com.vitorpamplona.amethyst.commons.frontpage.Fixtures.id
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PaperSourcesTest {
    private val links = PaperLinkSet.JUMBLE
    private val note = event(1, content = "a post")
    private val stream = event(4, 30311, pubkey = BOB, tags = arrayOf(arrayOf("d", "show")))

    @Test
    fun anEditionsCitationsAndBylinesAreItsSources() {
        val html =
            """
            <p>From posts by <a href="${links.profile(ALICE)}">Alice</a>.</p>
            <a href="${links.citation(note)}" target="_blank">Source</a>
            <a href='${links.citation(stream)}'>Watch</a>
            <a href="${links.citation(note)}">Source again</a>
            <a href="https://example.com/notes">elsewhere</a>
            """.trimIndent()
        val sources = PaperSources.of(html, listOf(links))

        assertEquals(listOf(id(1)), sources.events.map { it.id })
        // The link names the author, so the post is asked for on their relays.
        assertEquals(ALICE, sources.events.single().author)
        assertEquals(listOf("30311:$BOB:show"), sources.addresses.map { it.aTag() })
        assertEquals(listOf(ALICE, BOB), sources.people)
    }

    @Test
    fun anOlderPapersIdOnlyCitationHasNoAuthor() {
        val sources = PaperSources.of("<a href=\"${links.citeBase}${toNevent(id(7))}\">Source</a>", listOf(links))
        assertEquals(listOf(id(7)), sources.events.map { it.id })
        assertEquals(null, sources.events.single().author)
        assertTrue(sources.people.isEmpty())
    }

    @Test
    fun aLinksRelaysAreNeverKept() {
        val relay = NormalizedRelayUrl("wss://evil.example/")
        val hinted = NEvent.create(id(1), ALICE, 1, listOf(relay))
        val naddr = links.citation(stream).removePrefix(links.citeBase)
        val sources = PaperSources.of("<a href=\"${links.citeBase}$hinted\">x</a><a href=\"${links.citeBase}$naddr\">y</a>", listOf(links))
        assertEquals(id(1), sources.events.single().id)
        assertTrue(sources.addresses.all { it.relay.isEmpty() })
    }

    @Test
    fun theAssistantsPaperCitesWithBrainstormsLinks() {
        val brainstorm = PaperLinkSet.BRAINSTORM
        val html = "<a href=\"${brainstorm.citation(note)}\">Source</a> <a href=\"${brainstorm.profile(BOB)}\">Bob</a> <a href=\"https://brainstorm.world/about\">about</a>"
        val sources = PaperSources.of(html)
        assertEquals(listOf(id(1)), sources.events.map { it.id })
        assertEquals(listOf(ALICE, BOB), sources.people)
    }

    @Test
    fun aPageCitingNothingHasNoSources() {
        assertSame(PaperSources.EMPTY, PaperSources.of("<p>Nothing to see</p>", listOf(links)))
    }
}
