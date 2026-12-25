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

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PostingToolServerTest {
    private fun args(json: String) = Json.parseToJsonElement(json).jsonObject

    private val utc = "UTC"
    private val saoPaulo = "America/Sao_Paulo"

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
        assertEquals(
            listOf(
                CardText.Verbatim("https://x.com/b.png"),
                CardText.Text(CardKey.TOPICS, listOf(CardText.Verbatim("#Nostr #nostr"))),
                CardText.Text(CardKey.MARKED_SENSITIVE_BECAUSE, listOf(CardText.Verbatim("spoilers"))),
                CardText.Count(CardCountKey.EXPIRES_AFTER_HOURS, 24),
                CardText.Text(CardKey.TAGGED_PLACE, listOf(CardText.Verbatim("6gkz"))),
            ),
            options.cardLines(),
        )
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

    private val alice = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"

    @Test
    fun readsHowANoteGoesOut() {
        assertEquals(PostingToolServer.Companion.PostMode.Public, PostingToolServer.postModeOf(args("""{"text":"hi"}""")))
        assertEquals(PostingToolServer.Companion.PostMode.Anonymous, PostingToolServer.postModeOf(args("""{"text":"hi","anonymous":true}""")))
        val wrapped = PostingToolServer.postModeOf(args("""{"text":"hi","private_to":["$alice","nostr:$alice"]}"""))
        assertEquals(listOf(alice), (wrapped as PostingToolServer.Companion.PostMode.Private).recipients)
        assertTrue(PostingToolServer.postModeOf(args("""{"private_to":["$alice"],"anonymous":true}""")) is PostingToolServer.Companion.PostMode.Problem)
        assertTrue(PostingToolServer.postModeOf(args("""{"private_to":["bob"]}""")) is PostingToolServer.Companion.PostMode.Problem)
    }

    @Test
    fun picksPollOptions() {
        val options = listOf("a1" to "Yes", "b2" to "No", "c3" to "Maybe")
        assertEquals(listOf("b2"), PostingToolServer.pollChoices(options, listOf("no"), matchCodes = true, single = true).codes)
        assertEquals(listOf("c3"), PostingToolServer.pollChoices(options, listOf("3"), matchCodes = true, single = true).codes)
        assertEquals(listOf("a1"), PostingToolServer.pollChoices(options, listOf("a1"), matchCodes = true, single = true).codes)
        assertEquals(listOf("a1", "c3"), PostingToolServer.pollChoices(options, listOf("Yes", "Maybe"), matchCodes = true, single = false).codes)
        assertNotNull(PostingToolServer.pollChoices(options, listOf("Yes", "Maybe"), matchCodes = true, single = true).problem)
        assertNotNull(PostingToolServer.pollChoices(options, listOf("Perhaps"), matchCodes = true, single = true).problem)
        // A zap poll's codes are its indexes: a number is the option's place in the list, not its code.
        val zap = listOf("0" to "Red", "1" to "Blue")
        assertEquals(listOf("0"), PostingToolServer.pollChoices(zap, listOf("1"), matchCodes = false, single = true).codes)
        assertNull(PostingToolServer.pollChoices(zap, listOf("3"), matchCodes = false, single = true).codes)
    }

    @Test
    fun checksAZapPollsRange() {
        assertNull(PostingToolServer.zapPollProblem(null, null, null))
        assertNull(PostingToolServer.zapPollProblem(10, 100, 50))
        assertNotNull(PostingToolServer.zapPollProblem(100, 10, null))
        assertNotNull(PostingToolServer.zapPollProblem(0, null, null))
        assertNotNull(PostingToolServer.zapPollProblem(null, null, 101))
    }

    @Test
    fun readsARelayGroup() {
        val (relay, id) = PostingToolServer.groupRefOf("wss://groups.example.com", "pizza")!!
        assertEquals(RelayUrlNormalizer.normalizeOrNull("wss://groups.example.com"), relay)
        assertEquals("pizza", id)
        assertEquals("pizza", PostingToolServer.groupRefOf(null, "groups.example.com'pizza")?.second)
        assertNull(PostingToolServer.groupRefOf(null, "pizza"))
        assertNull(PostingToolServer.groupRefOf("wss://groups.example.com", " "))
    }

    @Test
    fun newPostingToolsAskEveryTime() {
        listOf("post_zap_poll", "vote_in_poll", "post_group_thread").forEach { assertTrue(it in PostingToolServer.ALWAYS_ASK, it) }
        // Drafts are private text: reading them sends it to the AI, so it asks every time.
        assertTrue(PostingToolServer.LIST_DRAFTS in PostingToolServer.ALWAYS_ASK)
    }

    @Test
    fun parsesTheIsoFormsAModelWrites() {
        // Seconds, a fraction, and offsets with and without the colon.
        assertEquals(1_798_102_830L, PostingToolServer.parseTime("2026-12-24T09:00:30.250Z", utc))
        assertEquals(1_798_102_800L, PostingToolServer.parseTime("2026-12-24T11:00+0200", utc))
        // Across a clock change: New York is UTC-4 in July and UTC-5 in December.
        assertEquals(1_784_120_400L, PostingToolServer.parseTime("2026-07-15T09:00", "America/New_York"))
        assertEquals(1_798_120_800L, PostingToolServer.parseTime("2026-12-24T09:00", "America/New_York"))
        // Not a real date or time, or an offset on a bare date.
        assertNull(PostingToolServer.parseTime("2026-02-30", utc))
        assertNull(PostingToolServer.parseTime("2026-12-24T24:00", utc))
        assertNull(PostingToolServer.parseTime("2026-12-24Z", utc))
        assertNull(PostingToolServer.parseTime("2026-12-24T09:00", "Not/AZone"))
    }

    @Test
    fun formatsInTheZoneWithItsOffset() {
        assertEquals("Thu 2026-12-24 09:00 UTC", PostingToolServer.formatTime(1_798_102_800L, utc))
        assertEquals("Thu 2026-12-24 06:00 UTC-3", PostingToolServer.formatTime(1_798_102_800L, saoPaulo))
        assertEquals("Thu 2026-12-24 14:30 UTC+5:30", PostingToolServer.formatTime(1_798_102_800L, "Asia/Kolkata"))
        assertEquals("Thu 1970-01-01 00:00 UTC", PostingToolServer.formatTime(0L, utc))
    }
}
