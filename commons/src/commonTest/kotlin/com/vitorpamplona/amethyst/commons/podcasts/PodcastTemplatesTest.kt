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
package com.vitorpamplona.amethyst.commons.podcasts

import com.vitorpamplona.quartz.nipXXPodcasting20.episode.Podcasting20EpisodeEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Podcasting-2.0 events the app's authoring screens and `amy podcast20` both build. */
class PodcastTemplatesTest {
    private val sig = "0".repeat(128)
    private val me = "1".repeat(64)

    @Test
    fun aNewEpisodeGetsAFreshDTagAndPubdate() {
        val template = PodcastTemplates.episode(PodcastTemplates.EpisodeDraft(title = " Ep 1 ", audioUrls = listOf(" https://x/a.mp3 ", ""), topics = listOf("#nostr")))
        val tags = template.tags
        assertTrue(tags.first { it[0] == "d" }[1].startsWith("episode-"))
        assertEquals("Ep 1", tags.first { it[0] == "title" }[1])
        assertEquals(listOf("https://x/a.mp3"), tags.filter { it[0] == "audio" }.map { it[1] })
        assertTrue(tags.any { it[0] == "pubdate" })
        assertEquals(listOf("nostr"), tags.filter { it[0] == "t" }.map { it[1] })
        assertEquals("", template.content)
    }

    @Test
    fun anEditKeepsWhatTheEditorDoesNotShow() {
        val existing =
            Podcasting20EpisodeEvent(
                "a".repeat(64),
                me,
                1,
                arrayOf(
                    arrayOf("d", "episode-1"),
                    arrayOf("title", "Old"),
                    arrayOf("audio", "https://x/old.mp3"),
                    arrayOf("audio", "https://x/old.ogg"),
                    arrayOf("pubdate", "Tue, 24 Jun 2025 12:00:00 GMT"),
                    arrayOf("person", "Alice", "host"),
                ),
                "show notes",
                sig,
            )
        val template = PodcastTemplates.episode(PodcastTemplates.EpisodeDraft(title = "New", audioUrls = listOf("https://x/new.mp3")), existing)
        val tags = template.tags
        assertEquals("episode-1", tags.first { it[0] == "d" }[1])
        assertEquals("Tue, 24 Jun 2025 12:00:00 GMT", tags.first { it[0] == "pubdate" }[1])
        assertEquals(listOf("https://x/new.mp3", "https://x/old.ogg"), tags.filter { it[0] == "audio" }.map { it[1] })
        assertEquals(listOf("Alice"), tags.filter { it[0] == "person" }.map { it[1] })
        assertEquals("show notes", template.content)
    }

    @Test
    fun aShowDropsBlankFields() {
        val template = PodcastTemplates.show(PodcastTemplates.ShowDraft(title = " My show ", description = "  ", categories = listOf(" Tech ", ""), explicit = false))
        assertTrue(template.content.contains("\"title\":\"My show\""), template.content)
        assertTrue(!template.content.contains("description"), template.content)
        assertTrue(!template.content.contains("explicit"), template.content)
        assertTrue(template.content.contains("Tech"), template.content)
    }

    @Test
    fun aTrailerTrimsAndDates() {
        val template = PodcastTemplates.trailer(title = "Teaser", url = " https://x/t.mp4 ", mimeType = " ", season = 2)
        val tags = template.tags
        assertTrue(tags.first { it[0] == "d" }[1].startsWith("trailer-"))
        assertTrue(tags.any { it.contains("https://x/t.mp4") })
        assertTrue(tags.none { it.contains(" ") && it[0] == "type" })
    }
}
