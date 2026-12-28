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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.amethyst.commons.dvms.actions.DvmTemplates
import com.vitorpamplona.amethyst.commons.edits.actions.EditTemplates
import com.vitorpamplona.amethyst.commons.goals.actions.ZapGoalTemplates
import com.vitorpamplona.amethyst.commons.lists.actions.ListTemplates
import com.vitorpamplona.amethyst.commons.moderation.actions.ReportTemplates
import com.vitorpamplona.amethyst.commons.music.actions.MusicTrackTemplates
import com.vitorpamplona.amethyst.commons.polls.actions.PollVoteTemplates
import com.vitorpamplona.amethyst.commons.softwareapps.actions.AppRecommendationTemplates
import com.vitorpamplona.amethyst.commons.webBookmarks.actions.WebBookmarkTemplates
import com.vitorpamplona.amethyst.commons.wiki.actions.WikiTemplates
import com.vitorpamplona.amethyst.commons.workouts.actions.WorkoutTemplates
import com.vitorpamplona.quartz.experimental.fitness.workout.tags.ExerciseType
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.EventBookmark
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nip54Wiki.WikiArticleEvent
import com.vitorpamplona.quartz.nip56Reports.ReportType
import com.vitorpamplona.quartz.nip75ZapGoals.ZapGoalEvent
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import com.vitorpamplona.quartz.nip88Polls.poll.tags.OptionTag
import com.vitorpamplona.quartz.nip88Polls.poll.tags.PollType
import com.vitorpamplona.quartz.nip89AppHandlers.recommendation.tags.RecommendationTag
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The events the app's composers and list states and the matching `amy` verbs both build. */
class SharedActionTemplatesTest {
    private val alice = "a".repeat(64)
    private val bob = "b".repeat(64)
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://relay.example.com")!!

    private fun tag(
        tags: Array<Array<String>>,
        name: String,
    ) = tags.firstOrNull { it[0] == name }?.getOrNull(1)

    @Test
    fun aWikiArticleNormalizesItsSlugAndTagsItsBody() {
        val template = WikiTemplates.article(title = " Nostr ", slug = "Nostr Protocol", body = "about #relays https://example.com")!!
        assertEquals(WikiArticleEvent.KIND, template.kind)
        assertEquals("nostr-protocol", tag(template.tags, "d"))
        assertEquals("Nostr", tag(template.tags, "title"))
        assertTrue(template.tags.any { it[0] == "t" && it[1] == "relays" })
        assertNull(WikiTemplates.article(title = "x", slug = "!!", body = "y"), "a slug with nothing left is no article")
        assertNull(WikiTemplates.article(title = "x", slug = "a", body = " "))
    }

    @Test
    fun aZapGoalCountsInMillisats() {
        val template = ZapGoalTemplates.goal("fund it", 21, listOf(relay), closedAt = 99, image = " ")!!
        assertEquals(ZapGoalEvent.KIND, template.kind)
        assertEquals("21000", tag(template.tags, "amount"))
        assertEquals("99", tag(template.tags, "closed_at"))
        assertNull(tag(template.tags, "image"))
        assertNull(ZapGoalTemplates.goal("x", 0, listOf(relay)))
        assertTrue(template.tags.none { it[0] == "content-warning" || it[0] == "expiration" })
    }

    @Test
    fun aZapGoalCarriesItsWarningAndExpirationApartFromItsDeadline() {
        val template = ZapGoalTemplates.goal("fund it", 21, listOf(relay), closedAt = 99, contentWarning = "graphic", expiration = 1_900_000_000L)!!
        assertEquals("99", tag(template.tags, "closed_at"))
        assertEquals("graphic", tag(template.tags, "content-warning"))
        assertEquals("1900000000", tag(template.tags, "expiration"))
    }

    @Test
    fun aWorkoutNeedsADurationAndSkipsEmptyMetrics() {
        assertNull(WorkoutTemplates.record(WorkoutTemplates.Workout(ExerciseType.RUNNING, durationSeconds = 0)))
        val template = WorkoutTemplates.record(WorkoutTemplates.Workout(ExerciseType.RUNNING, durationSeconds = 1800, steps = 0, avgHeartRate = 140))!!
        assertTrue(template.tags.none { it[0] == "steps" })
        assertTrue(template.tags.any { it.contains("140") })
    }

    @Test
    fun aMusicEditKeepsTheTracksAddress() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val track = MusicTrackTemplates.Track(title = "Song", artist = "Me", audioUrl = "https://example.com/a.mp3")
            val first = signer.sign(MusicTrackTemplates.track(track))
            val edit = MusicTrackTemplates.track(track.copy(title = "Song 2"), existing = first)
            assertEquals(first.dTag(), tag(edit.tags, "d"))
            assertEquals("Song 2", tag(edit.tags, "title"))
        }

    @Test
    fun anEditByAnotherUserNotifiesTheAuthor() =
        runTest {
            val author = NostrSignerInternal(KeyPair())
            val note: TextNoteEvent = author.sign(TextNoteEvent.build("hello"))
            assertNull(EditTemplates.notifyFor(note, author.pubKey))
            assertEquals(author.pubKey, EditTemplates.notifyFor(note, bob))
            val template = EditTemplates.edit(note, "hello!", notify = EditTemplates.notifyFor(note, bob))!!
            assertEquals(note.id, tag(template.tags, "e"))
            assertEquals(author.pubKey, tag(template.tags, "p"))
            assertNull(EditTemplates.edit(note, " "))
        }

    @Test
    fun aVoteKeepsOnlyThePollsOptions() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val single: PollEvent = signer.sign(PollEvent.build("?", listOf(OptionTag("a", "A"), OptionTag("b", "B")), null, listOf(relay)))
            val vote = PollVoteTemplates.vote(EventHintBundle(single), listOf("zz", "b", "a"))!!
            assertEquals(listOf("b"), vote.tags.filter { it[0] == "response" }.map { it[1] })
            assertNull(PollVoteTemplates.vote(EventHintBundle(single), listOf("zz")))

            val multi: PollEvent =
                signer.sign(PollEvent.build("?", listOf(OptionTag("a", "A"), OptionTag("b", "B")), null, listOf(relay), PollType.MULTI_CHOICE))
            val both = PollVoteTemplates.vote(EventHintBundle(multi), listOf("a", "b", "a"))!!
            assertEquals(
                setOf("a", "b"),
                both.tags
                    .filter { it[0] == "response" }
                    .map { it[1] }
                    .toSet(),
            )
            assertTrue(relay in PollVoteTemplates.relays(multi, emptySet()))
        }

    @Test
    fun aWebBookmarkEditKeepsItsFirstDate() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val first = signer.sign(WebBookmarkTemplates.bookmark("https://example.com/x", "X", "", now = 100))
            val again = WebBookmarkTemplates.bookmark("https://example.com/x", " ", "note", editing = first, now = 200)
            assertEquals("100", tag(again.tags, "published_at"))
            assertNull(tag(again.tags, "title"))
            assertTrue(!WebBookmarkTemplates.leavesOldBehind(first, first.dTag()))
            assertTrue(WebBookmarkTemplates.leavesOldBehind(first, "other"))
        }

    @Test
    fun reportsAndLabelsNameWhatTheyAreAbout() =
        runTest {
            assertEquals(ReportType.SPAM, ReportTemplates.parseType(" SPAM "))
            assertNull(ReportTemplates.parseType("bogus"))
            val user = ReportTemplates.reportUser(alice, ReportType.IMPERSONATION, " fake ")
            assertEquals(alice, tag(user.tags, "p"))
            assertEquals("fake", user.content)

            val note: TextNoteEvent = NostrSignerInternal(KeyPair()).sign(TextNoteEvent.build("hello"))
            val report = ReportTemplates.report(note, ReportType.SPAM)
            assertEquals(note.id, tag(report.tags, "e"))
            assertNull(ReportTemplates.hashtagLabel(EventHintBundle(note), " # "))
            assertNotNull(ReportTemplates.hashtagLabel(EventHintBundle(note), "#art"))
        }

    @Test
    fun aDvmRequestGoesToItsInboxElseWhereItWasSeen() {
        val other = RelayUrlNormalizer.normalizeOrNull("wss://other.example.com")!!
        assertEquals(setOf(relay), DvmTemplates.requestRelays(listOf(relay), listOf(other), listOf(other)))
        assertEquals(setOf(other, relay), DvmTemplates.requestRelays(emptyList(), listOf(other), listOf(relay)))
        val template = DvmTemplates.contentDiscovery(alice, bob, setOf(relay))
        assertEquals(alice, tag(template.tags, "p"))
    }

    @Test
    fun anAppIsRecommendedOnce() {
        val app = Address(31990, alice, "app")
        val added = AppRecommendationTemplates.recommend("1", emptyList(), app, null, 10)!!
        assertTrue(added.tags.any { it[0] == "a" && it[1] == app.toValue() })
        val current = listOf(RecommendationTag(app, null, "android"))
        assertNull(AppRecommendationTemplates.recommend("1", current, app, null, 10))
        assertNotNull(AppRecommendationTemplates.unrecommend("1", current, app, 10))
        assertNull(AppRecommendationTemplates.unrecommend("1", emptyList(), app, 10))
    }

    @Test
    fun aBookmarkNamesAnAddressableByItsAddress() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val note: TextNoteEvent = signer.sign(TextNoteEvent.build("hello"))
            assertIs<EventBookmark>(ListTemplates.bookmarkIdTag(note))
            val set = FollowSetEvent.create("friends", listOf(UserTag(alice)), signer = signer)
            assertIs<AddressBookmark>(ListTemplates.bookmarkIdTag(set))
        }

    @Test
    fun pinsAreAddedAndRemoved() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val first = ListTemplates.addPin(null, EventBookmark("1".repeat(64)), signer)
            val second = ListTemplates.addPin(first, EventBookmark("2".repeat(64)), signer)
            assertEquals(2, second.tags.count { it[0] == "e" })
            val removed = ListTemplates.removePin(second, EventBookmark("1".repeat(64)), signer)!!
            assertEquals(listOf("2".repeat(64)), removed.tags.filter { it[0] == "e" }.map { it[1] })
            assertNull(ListTemplates.removePin(null, EventBookmark("1".repeat(64)), signer))
        }

    @Test
    fun aPeopleListAddsOnlyWhoItLacks() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val set = FollowSetEvent.create("friends", publicMembers = listOf(UserTag(alice)), signer = signer)
            val privateTags = set.privateTags(signer) ?: emptyArray()
            assertEquals(listOf(bob), ListTemplates.peopleToAdd(set.tags, privateTags, listOf(alice, bob, bob)))
            assertTrue(ListTemplates.holdsAny(set.tags, privateTags, listOf(alice)))

            val public = ListTemplates.addPeople(set, privateTags, listOf(UserTag(bob)), isPrivate = false, signer)!!
            assertEquals(set.dTag(), public.event.dTag())
            assertEquals(
                setOf(alice, bob),
                public.event.tags
                    .filter { it[0] == "p" }
                    .map { it[1] }
                    .toSet(),
            )

            val private = ListTemplates.addPeople(set, privateTags, listOf(UserTag(bob)), isPrivate = true, signer)!!
            assertTrue(private.event.tags.none { it[0] == "p" && it[1] == bob })
            assertTrue(private.event.privateTags(signer)!!.any { it[0] == "p" && it[1] == bob })
            assertNull(ListTemplates.addPeople(set, privateTags, emptyList(), isPrivate = false, signer))
        }
}
