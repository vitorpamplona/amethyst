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

import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import com.vitorpamplona.quartz.nipXXPodcasting20.episode.Podcasting20EpisodeEvent
import com.vitorpamplona.quartz.nipXXPodcasting20.metadata.Podcasting20PodcastMetadata
import com.vitorpamplona.quartz.podcasts.PodcastValue
import kotlinx.serialization.json.Json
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

    @Test
    fun savingAnEpisodeDraftUntouchedKeepsTheEpisode() {
        val tags =
            arrayOf(
                arrayOf("d", "episode-1"),
                arrayOf("title", "One"),
                arrayOf("audio", "https://x/1.mp3", "audio/mpeg"),
                arrayOf("audio", "https://x/1.ogg"),
                arrayOf("pubdate", "Tue, 24 Jun 2025 12:00:00 GMT"),
                arrayOf("description", "about"),
                arrayOf("image", "https://x/1.png"),
                arrayOf("season", "2"),
                arrayOf("t", "nostr"),
            )
        val existing = Podcasting20EpisodeEvent("a".repeat(64), me, 1, tags, "show notes", sig)
        val template = PodcastTemplates.episode(PodcastTemplates.draftOf(existing), existing)
        val kept = template.tags.map { it.toList() }.toSet()
        for (tag in tags) assertTrue(tag.toList() in kept, "lost ${tag.toList()}")
        assertEquals("show notes", template.content)
        assertTrue(template.createdAt > existing.createdAt)
    }

    @Test
    fun savingAShowDraftUntouchedKeepsTheShow() {
        val draft =
            PodcastTemplates.ShowDraft(
                title = "Show",
                description = "about",
                author = "Ann",
                email = "a@x.example",
                categories = listOf("Tech"),
                explicit = true,
                funding = listOf("https://x/pay"),
                locked = true,
                type = "serial",
                guid = "g-1",
                value = PodcastValue(enabled = true, amount = 10),
            )
        val template = PodcastTemplates.show(draft)
        val event = AppSpecificDataEvent("a".repeat(64), me, 1, template.tags, template.content, sig)
        val reopened = PodcastTemplates.draftOf(Podcasting20PodcastMetadata.parse(event)!!)
        // PodcastValue has no equality of its own.
        assertEquals(draft.copy(value = null), reopened.copy(value = null))
        assertEquals(10, reopened.value?.amount)
        assertEquals(true, reopened.value?.enabled)
    }

    @Test
    fun editingAShowKeepsWhatOnlyAnotherClientKnows() {
        val content = """{"title":"Show","description":"about","explicit":true,"medium":"music","value":{"enabled":true,"amount":10,"x-split":"y"},"podroll":["a"]}"""
        val tags = arrayOf(arrayOf("d", "podcast-metadata"), arrayOf("client", "other"))
        val existing = Podcasting20PodcastMetadata.parse(AppSpecificDataEvent("a".repeat(64), me, 1, tags, content, sig))!!
        val template = PodcastTemplates.show(PodcastTemplates.draftOf(existing).copy(description = null, author = "Ann"), existing)
        assertEquals(tags.map { it.toList() }, template.tags.map { it.toList() })
        val expected = """{"title":"Show","explicit":true,"medium":"music","value":{"enabled":true,"amount":10,"x-split":"y"},"podroll":["a"],"author":"Ann"}"""
        assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(template.content))
        assertTrue(template.createdAt > 1)
    }
}
