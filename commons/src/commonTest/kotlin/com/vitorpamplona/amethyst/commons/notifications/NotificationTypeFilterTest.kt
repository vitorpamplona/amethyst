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
package com.vitorpamplona.amethyst.commons.notifications

import com.vitorpamplona.amethyst.commons.feeds.Card
import com.vitorpamplona.amethyst.commons.model.CombinedZap
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.dock.DockLayout
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip58Badges.award.BadgeAwardEvent
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NotificationTypeFilterTest {
    private val pubKey = "a".repeat(64)
    private val me = "b".repeat(64)
    private val targetId = "1".repeat(64)

    private fun noteOf(
        id: String,
        event: Event,
        replyTo: List<Note>? = null,
    ): Note =
        Note(id).apply {
            this.event = event
            this.replyTo = replyTo
        }

    private fun textNote(
        id: String,
        createdAt: Long,
        tags: Array<Array<String>> = emptyArray(),
        replyTo: List<Note>? = null,
    ): Note = noteOf(id, TextNoteEvent(id, pubKey, createdAt, tags, "hello", ""), replyTo)

    private fun reactionNote(
        id: String,
        createdAt: Long,
    ): Note = noteOf(id, ReactionEvent(id, pubKey, createdAt, arrayOf(arrayOf("e", targetId)), "+", ""))

    private fun repostNote(
        id: String,
        createdAt: Long,
    ): Note = noteOf(id, RepostEvent(id, pubKey, createdAt, arrayOf(arrayOf("e", targetId)), "", ""))

    private fun zapPair(
        id: String,
        createdAt: Long,
    ): CombinedZap {
        val request = noteOf("req_$id", ZapRequestEvent("req_$id", pubKey, createdAt, emptyArray(), "", ""))
        val response = noteOf("res_$id", ZapReceiptEvent("res_$id", pubKey, createdAt, emptyArray(), "", ""))
        return CombinedZap(request, response)
    }

    private fun nutzapNote(
        id: String,
        createdAt: Long,
    ): Note = noteOf(id, NutzapEvent(id, pubKey, createdAt, emptyArray(), "", ""))

    @Test
    fun allFilterReturnsSameCardListUnmodified() {
        val parent = textNote("parent", 100)
        val cards =
            persistentListOf<Card>(
                NoteCard(textNote("mention", 200)),
                NoteCard(textNote("reply", 300, arrayOf(arrayOf("e", "parent", "", "reply")), listOf(parent))),
            )

        val filtered = filterNotificationCards(cards, NotificationTypeFilter.ALL, me)
        assertSame(cards, filtered)
    }

    @Test
    fun repliesIncludesRepliesCommentsAndMentionsAndExcludesOnchainZapsAndBadges() {
        val parent = textNote("parent", 100)
        val replyCard = NoteCard(textNote("reply", 300, arrayOf(arrayOf("e", "parent", "", "reply")), listOf(parent)))
        val uncachedParentReply = NoteCard(textNote("reply_e_only", 310, arrayOf(arrayOf("e", "b".repeat(64), "", "reply")), replyTo = null))
        val commentCard = NoteCard(noteOf("comment", CommentEvent("comment", pubKey, 320, emptyArray(), "nice", "")))
        val mentionCard = NoteCard(textNote("mention", 200, arrayOf(arrayOf("p", pubKey))))
        val onchainZapCard = NoteCard(noteOf("onchain", OnchainZapEvent("onchain", pubKey, 400, emptyArray(), "", "")))
        val badgeCard = BadgeCard(noteOf("badge", BadgeAwardEvent("badge", pubKey, 250, emptyArray(), "", "")))

        val all = persistentListOf<Card>(onchainZapCard, commentCard, uncachedParentReply, replyCard, badgeCard, mentionCard)

        assertEquals(
            listOf("comment", "reply_e_only", "reply", "mention"),
            filterNotificationCards(all, NotificationTypeFilter.REPLIES, me).map { it.id() },
        )
        assertEquals(
            listOf("onchain"),
            filterNotificationCards(all, NotificationTypeFilter.ZAPS, me).map { it.id() },
        )
    }

    @Test
    fun quoteOfMyNoteIsARepostNotAReply() {
        // The summary bar counts a post quoting one of my notes as a repost; the filters must agree.
        val myNoteId = "c".repeat(64)
        LocalCache
            .getOrCreateNote(myNoteId)
            .loadEvent(TextNoteEvent(myNoteId, me, 50, emptyArray(), "mine", ""), LocalCache.getOrCreateUser(me), emptyList())

        val quoteCard = NoteCard(noteOf("quote", TextNoteEvent("quote", pubKey, 300, arrayOf(arrayOf("e", myNoteId)), "look #[0]", "")))
        val mentionCard = NoteCard(textNote("mention", 200, arrayOf(arrayOf("p", me))))
        val all = persistentListOf<Card>(quoteCard, mentionCard)

        assertEquals(listOf("mention"), filterNotificationCards(all, NotificationTypeFilter.REPLIES, me).map { it.id() })
        assertEquals(listOf("quote"), filterNotificationCards(all, NotificationTypeFilter.REPOSTS, me).map { it.id() })
    }

    @Test
    fun multiSetCardIsSlicedPerTypeAndResortedByMatchingTimestamp() {
        val postA = textNote("postA", 100)
        val postB = textNote("postB", 100)

        // postA has a very recent like (500) and an older zap (200) + boost (350).
        val cardA =
            MultiSetCard(
                note = postA,
                boostEvents = persistentListOf(repostNote("boostA", 350)),
                likeEvents = persistentListOf(reactionNote("likeA", 500)),
                zapEvents = persistentListOf(zapPair("zapA", 200)),
            )
        // postB has a newer zap (400) and no likes or boosts.
        val cardB =
            MultiSetCard(
                note = postB,
                boostEvents = persistentListOf(),
                likeEvents = persistentListOf(),
                zapEvents = persistentListOf(zapPair("zapB", 400)),
            )
        val user = LocalCache.getOrCreateUser(pubKey)
        val userZap = ZapUserSetCard(user, persistentListOf(zapPair("userZap", 450)))
        val userNutzap = NutzapUserSetCard(user, persistentListOf(nutzapNote("userNutzap", 300)))

        val all = persistentListOf<Card>(cardA, userZap, cardB, userNutzap)

        // Filtering to ZAPS slices cardA to only its zap (t=200), so ordering becomes:
        // userZap (450), cardB (400), userNutzap (300), cardA (200).
        val zaps = filterNotificationCards(all, NotificationTypeFilter.ZAPS, me)
        assertEquals(listOf(450L, 400L, 300L, 200L), zaps.map { it.createdAt() })
        val slicedA = zaps.last() as MultiSetCard
        assertEquals(1, slicedA.zapEvents.size)
        assertTrue(slicedA.likeEvents.isEmpty())
        assertTrue(slicedA.boostEvents.isEmpty())

        // Filtering to REACTIONS keeps only cardA's likeEvents.
        val reactions = filterNotificationCards(all, NotificationTypeFilter.REACTIONS, me)
        assertEquals(1, reactions.size)
        val reactionCard = reactions.single() as MultiSetCard
        assertEquals(1, reactionCard.likeEvents.size)
        assertTrue(reactionCard.boostEvents.isEmpty())
        assertTrue(reactionCard.zapEvents.isEmpty())

        // Filtering to REPOSTS keeps only cardA's boostEvents.
        val reposts = filterNotificationCards(all, NotificationTypeFilter.REPOSTS, me)
        assertEquals(1, reposts.size)
        val repostCard = reposts.single() as MultiSetCard
        assertEquals(1, repostCard.boostEvents.size)
        assertTrue(repostCard.likeEvents.isEmpty())
        assertTrue(repostCard.zapEvents.isEmpty())
    }

    @Test
    fun pinnedNotificationColumnKeepsItsTypeAndReadsOlderJson() {
        val route = Route.Notification(typeFilter = NotificationTypeFilter.ZAPS)
        val encoded = DockLayout.encodeRoute(route)
        assertEquals(route, DockLayout.decodeRoute(encoded))

        // A notifications column pinned before typeFilter existed reads back as ALL.
        val older = DockLayout.encodeRoute(Route.Notification())
        assertTrue("typeFilter" !in older || "ALL" in older)
        val legacy = assertNotNull(DockLayout.decodeRoute(encoded.replace(Regex(",?\"typeFilter\":\"ZAPS\""), "")) as? Route.Notification)
        assertEquals(NotificationTypeFilter.ALL, legacy.typeFilter)
    }
}
