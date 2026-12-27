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
package com.vitorpamplona.amethyst.commons.softwareapps

import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.SoftwareApplicationEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SoftwareAppTextsTest {
    private val pageUrl = "https://games.iris.to/npub1plx5c2h6pu84s0c8r25jv8kpxm9mq2ckpe7k3arlrt8m2tl9lnjstxn5ng/mule-neon-colony"
    private val playUrl = "https://games.iris.to/#/npub1plx5c2h6pu84s0c8r25jv8kpxm9mq2ckpe7k3arlrt8m2tl9lnjstxn5ng/mule-neon-colony/play"

    private fun app(
        content: String,
        vararg tags: Array<String>,
    ) = SoftwareApplicationEvent(
        id = "0".repeat(64),
        pubKey = "1".repeat(64),
        createdAt = 0,
        tags = arrayOf(arrayOf("d", "app"), arrayOf("name", "App"), *tags),
        content = content,
        sig = "",
    )

    // The shape of an Iris Games "haps" package head: JSON manifest in content, markdown in a
    // `description` tag, links in `r` tags.
    private val irisGame =
        app(
            """{"schema":"haps.package-head.v1","description":"A colony game.","payload":"htree://nhash1","releases":[]}""",
            arrayOf("t", "haps"),
            arrayOf("r", pageUrl),
            arrayOf("summary", "A colony game."),
            arrayOf("description", "**M.U.L.E.: Neon Colony**\n\n### Controls\n- Space"),
            arrayOf("t", "iris-game"),
            arrayOf("r", playUrl),
        )

    @Test
    fun readsTheDescriptionTagWhenContentIsAJsonManifest() {
        assertEquals("**M.U.L.E.: Neon Colony**\n\n### Controls\n- Space", SoftwareAppTexts.description(irisGame))
    }

    @Test
    fun usesTheFirstWebReferenceAsTheWebsiteAndListsTheRest() {
        assertEquals(pageUrl, SoftwareAppTexts.website(irisGame))
        assertEquals(listOf(playUrl), SoftwareAppTexts.otherLinks(irisGame))
    }

    @Test
    fun keepsMarkdownContentAndTheUrlTag() {
        val a = app("# My app\nDoes things.", arrayOf("url", "https://example.com"), arrayOf("r", "https://example.com/docs"))
        assertEquals("# My app\nDoes things.", SoftwareAppTexts.description(a))
        assertEquals("https://example.com", SoftwareAppTexts.website(a))
        assertEquals(listOf("https://example.com/docs"), SoftwareAppTexts.otherLinks(a))
    }

    @Test
    fun prefersContentOverTheDescriptionTag() {
        val a = app("From content", arrayOf("description", "From tag"))
        assertEquals("From content", SoftwareAppTexts.description(a))
    }

    @Test
    fun hidesAJsonManifestWithNoDescriptionTag() {
        assertEquals("", SoftwareAppTexts.description(app("""{"schema":"x"}""")))
    }

    @Test
    fun doesNotPickTheRepositoryAsTheWebsite() {
        val repo = "https://github.com/owner/app"
        val a = app("", arrayOf("repository", repo), arrayOf("r", repo), arrayOf("r", "https://app.example.com"))
        assertEquals("https://app.example.com", SoftwareAppTexts.website(a))
        assertTrue(SoftwareAppTexts.otherLinks(a).isEmpty())
    }

    @Test
    fun ignoresNonWebReferences() {
        val a = app("", arrayOf("r", "wss://relay.example.com"))
        assertNull(SoftwareAppTexts.website(a))
        assertTrue(SoftwareAppTexts.otherLinks(a).isEmpty())
    }

    @Test
    fun markdownOpeningWithABraceIsNotJson() {
        assertFalse(SoftwareAppTexts.looksLikeJson("{Beta} build of the app {soon}"))
        assertTrue(SoftwareAppTexts.looksLikeJson("""{"a":1}"""))
    }
}
