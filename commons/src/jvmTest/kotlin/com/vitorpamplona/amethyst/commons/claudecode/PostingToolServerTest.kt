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
package com.vitorpamplona.amethyst.commons.claudecode

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PostingToolServerTest {
    private fun args(json: String) = Json.parseToJsonElement(json).jsonObject

    private val utc = ZoneId.of("UTC")
    private val saoPaulo = ZoneId.of("America/Sao_Paulo")

    @Test
    fun everyToolIsEitherReadOnlyOrAsks() {
        val names = PostingToolServer.TOOLS.map { it.name }
        assertEquals(names.size, names.toSet().size)
        assertEquals(names.toSet(), PostingToolServer.ALWAYS_ASK + PostingToolServer.READ_ONLY_TOOLS)
        assertTrue(PostingToolServer.ALWAYS_ASK.none { it in PostingToolServer.READ_ONLY_TOOLS })
        assertEquals(PostingToolServer.NAME, PostingToolServer.SPEC.name)
    }

    @Test
    fun noToolNameClashesWithTheOtherServers() {
        val others = (AccountToolServer.TOOLS + NavigationToolServer.TOOLS + SettingsToolServer.TOOLS).map { it.name }.toSet()
        assertTrue(PostingToolServer.TOOLS.none { it.name in others }, PostingToolServer.TOOLS.filter { it.name in others }.toString())
    }

    @Test
    fun timesParseFromWhatAModelWrites() {
        assertEquals(1_798_102_800L, PostingToolServer.parseTime("2026-12-24T09:00:00Z", saoPaulo))
        assertEquals(1_798_102_800L, PostingToolServer.parseTime("2026-12-24T06:00-03:00", utc))
        assertEquals(1_798_113_600L, PostingToolServer.parseTime("2026-12-24T09:00", saoPaulo))
        assertEquals(1_798_113_600L, PostingToolServer.parseTime("2026-12-24 09:00", saoPaulo))
        assertEquals(1_798_070_400L, PostingToolServer.parseTime("2026-12-24", utc))
        assertEquals(1_798_102_800L, PostingToolServer.parseTime("1798102800", utc))
        assertEquals(1_798_102_800L, PostingToolServer.parseTime("1798102800000", utc))
        assertNull(PostingToolServer.parseTime("next tuesday", utc))
        assertNull(PostingToolServer.parseTime("", utc))
    }

    @Test
    fun aScheduleIsInMinutesOrAtATime() {
        assertEquals(1_000L + 90 * 60, PostingToolServer.scheduleTimeOf(args("""{"in_minutes":90}"""), now = 1_000L, zone = utc))
        assertEquals(1_798_102_800L, PostingToolServer.scheduleTimeOf(args("""{"at":"2026-12-24T09:00"}"""), now = 1_000L, zone = utc))
        assertEquals(1_798_102_800L, PostingToolServer.scheduleTimeOf(args("""{"at":1798102800}"""), now = 1_000L, zone = utc))
        assertNull(PostingToolServer.scheduleTimeOf(args("""{"at":"soon"}"""), now = 1_000L, zone = utc))
        assertNull(PostingToolServer.scheduleTimeOf(args("""{}"""), now = 1_000L, zone = utc))
    }

    @Test
    fun noteOptionsReadTheComposerOptions() {
        val options =
            PostingToolServer.NoteOptions.of(
                args(
                    """{"text":" Hello https://x.com/a.jpg ","content_warning":"spoilers","expires_in_hours":24,"geohash":"6GKZ","hashtags":["#Nostr","nostr","two words"],"media":["https://x.com/a.jpg","https://x.com/b.png"]}""",
                ),
            )
        assertEquals("Hello https://x.com/a.jpg", options.text)
        assertEquals("spoilers", options.contentWarning)
        assertEquals(24L, options.expiresInHours)
        assertEquals("6gkz", options.geohash)
        assertEquals(listOf("Nostr", "nostr"), options.hashtags)
        assertNull(options.problem())
        // A file already linked in the text isn't linked twice.
        assertEquals("Hello https://x.com/a.jpg\nhttps://x.com/b.png", options.textWithMedia())
        val card = options.describeExtras()
        assertTrue("https://x.com/b.png" in card && "spoilers" in card && "24 hours" in card && "6gkz" in card, card)
        assertFalse("a.jpg" in card, card)
    }

    @Test
    fun badOptionsSayWhatToDo() {
        assertNotNull(PostingToolServer.NoteOptions.of(args("""{"text":"x","media":["/home/me/a.jpg"]}""")).problem())
        assertNotNull(PostingToolServer.NoteOptions.of(args("""{"text":"x","geohash":"ail"}""")).problem())
        assertNotNull(PostingToolServer.NoteOptions.of(args("""{"text":"x","expires_in_hours":0}""")).problem())
        // A list sent as one string still reads.
        assertEquals(listOf("https://a", "https://b"), PostingToolServer.NoteOptions.of(args("""{"text":"x","media":"https://a\nhttps://b"}""")).media)
    }

    @Test
    fun pollsNeedDistinctOptions() {
        assertNull(PostingToolServer.pollProblem(listOf("Yes", "No")))
        assertNotNull(PostingToolServer.pollProblem(listOf("Yes")))
        assertNotNull(PostingToolServer.pollProblem(listOf("Yes", "yes")))
        assertNotNull(PostingToolServer.pollProblem((1..21).map { "o$it" }))
    }

    @Test
    fun hashtagsAndGeohashesAreChecked() {
        assertEquals("nostr", PostingToolServer.normalizeHashtag(" #nostr "))
        assertNull(PostingToolServer.normalizeHashtag("#"))
        assertNull(PostingToolServer.normalizeHashtag("two words"))
        assertTrue(PostingToolServer.isGeohash("u4pruydqqvj"))
        assertFalse(PostingToolServer.isGeohash("abc"))
    }
}
