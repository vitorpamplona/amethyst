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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.amethyst.commons.model.HomeFeedType
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.IFeedTopNavFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.hashtag.HashtagTopNavFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.noteBased.author.AuthorsByOutboxTopNavFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.relay.RelayTopNavFilter
import com.vitorpamplona.amethyst.commons.moderation.notifications.effectiveAuthorPubKey
import com.vitorpamplona.amethyst.commons.service.zaps.ZapReceiptCheck
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip84Highlights.HighlightEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class OneShotReadsTest {
    private fun signer(n: Int) = NostrSignerInternal(KeyPair(n.toString(16).padStart(64, '0').hexToByteArray()))

    private val me = signer(0xa031)
    private val alice = signer(0xa032)
    private val bob = signer(0xa033)
    private val home = relay("reads-home")

    @Test
    fun aCoordinateNamesAnEvent() {
        val ref = EventRef.parse("30023:${alice.pubKey}:post")
        assertEquals(listOf(30023), ref.filter.kinds)
        assertEquals(listOf(alice.pubKey), ref.filter.authors)
        assertEquals(mapOf("d" to listOf("post")), ref.filter.tags)
        assertEquals(alice.pubKey, ref.author)
        assertFailsWith<IllegalArgumentException> { EventRef.parse("30023:nobody:post") }
    }

    // `search note CODE --relay URL` asked the hints and the bootstrap relays, and never URL.
    @Test
    fun aLookupOnNamedRelaysAsksThoseAndNoOthers() =
        runTest {
            val note = alice.sign(TextNoteEvent.build("a note", createdAt = 100))
            val access = FakeRelayAccess()
            access.publish(home, note)
            val ref = EventRef.parse(NEvent.create(note.id, alice.pubKey, 1, relay("hint")))

            assertNull(EventLocator.locate(access, ref, refresh = false, timeoutMs = 1))
            access.requests.clear()
            assertEquals(note.id, EventLocator.locate(access, ref, refresh = false, timeoutMs = 1, only = setOf(home))?.event?.id)
            assertEquals(listOf(setOf(home)), access.requests.map { it.keys })
        }

    @Test
    fun interactionsTellAnswersFromAnswersToAnswers() =
        runTest {
            val note = me.sign(TextNoteEvent.build("a note", createdAt = 100))
            val reply = alice.sign(TextNoteEvent.build("an answer", EventHintBundle(note, home), createdAt = 110))
            val deeper = bob.sign(TextNoteEvent.build("an answer to it", EventHintBundle(reply, home), createdAt = 120))
            val quote = bob.sign(EventTemplate<TextNoteEvent>(130, 1, arrayOf(arrayOf("q", note.id)), "look"))
            val like = alice.sign(ReactionEvent.build("+", EventHintBundle(note, home), createdAt = 140))
            val other = alice.sign(TextNoteEvent.build("unrelated", createdAt = 150))
            val access = FakeRelayAccess()
            access.publish(home, note, reply, deeper, quote, like, other)

            val found = InteractionsLoader.load(access, note, setOf(home), 10, 1) { ZapReceiptCheck.Verdict.Unverifiable("no provider") }

            assertEquals(listOf(reply.id), found.replies.map { it.id })
            assertEquals(listOf(quote.id), found.quotes.map { it.id })
            assertEquals(listOf(like.id), found.reactions.map { it.id })
            assertEquals(0, found.zaps.size)
        }

    /** The relay no longer serves what was deleted; the store still has it from an earlier read. */
    @Test
    fun aDeletionPublishedSinceTheLastReadTakesTheEventAway() =
        runTest {
            val note = me.sign(TextNoteEvent.build("a note", createdAt = 100))
            val like = alice.sign(ReactionEvent.build("+", EventHintBundle(note, home), createdAt = 140))
            val access = FakeRelayAccess()
            access.storeAll(note, like)
            assertEquals(listOf(like.id), access.withoutDeletions(listOf(like), setOf(home), 1).map { it.id })

            access.publish(home, alice.sign(DeletionRequestEvent.build(listOf(like), createdAt = 150)))

            assertEquals(emptyList(), access.withoutDeletions(listOf(like), setOf(home), 1))
        }

    @Test
    fun notificationsLeaveOutWhatIsHiddenAndNameTheRestByType() =
        runTest {
            val access = FakeRelayAccess()
            val mention = alice.sign(EventTemplate<TextNoteEvent>(100, 1, arrayOf(arrayOf("p", me.pubKey)), "hi"))
            val muted = bob.sign(EventTemplate<TextNoteEvent>(110, 1, arrayOf(arrayOf("p", me.pubKey)), "spam"))
            val highlight = alice.sign(EventTemplate<HighlightEvent>(120, 9802, arrayOf(arrayOf("p", me.pubKey)), "a line"))
            access.publish(home, mention, muted, highlight)

            suspend fun load(types: Set<String>) = NotificationsLoader.load(access, me.pubKey, setOf(home), setOf(home), 10, types = types, timeoutMs = 1) { it.effectiveAuthorPubKey == bob.pubKey }

            assertEquals(listOf(mention.id), load(NotificationsLoader.TYPES).map { it.event.id })
            assertEquals(listOf("highlight", "mention"), load(NotificationsLoader.ALL_TYPES).map { it.type })
        }

    @Test
    fun homeReadsTheChosenSelectionAndOnlyTheEnabledTypes() =
        runTest {
            val access = FakeRelayAccess()
            val note = alice.sign(EventTemplate<TextNoteEvent>(100, 1, arrayOf(arrayOf("t", "nostr")), "#nostr"))
            val article = alice.sign(EventTemplate<LongFormContentEvent>(110, 30023, arrayOf(arrayOf("d", "x"), arrayOf("title", "T"), arrayOf("t", "nostr")), "long"))
            val untagged = bob.sign(EventTemplate<TextNoteEvent>(120, 1, emptyArray(), "other"))
            access.publish(home, note, article, untagged)
            val loader = HomeFeedLoader(access, timeoutMs = 1)
            val hidden = loader.hiddenUsers(me.pubKey, null)

            suspend fun ids(
                selection: IFeedTopNavFilter,
                types: Set<HomeFeedType>,
            ) = loader.load(selection, hidden, 10, enabledTypes = types).threads.map { it.event?.id }

            val notes = HomeFeedType.entries.filter { TextNoteEvent.KIND in it.kinds }.toSet()
            val articles = HomeFeedType.entries.filter { LongFormContentEvent.KIND in it.kinds }.toSet()
            assertEquals(listOf<String?>(note.id), ids(HashtagTopNavFilter(setOf("nostr"), setOf(home)), notes))
            assertEquals(listOf<String?>(article.id), ids(HashtagTopNavFilter(setOf("nostr"), setOf(home)), articles))
            assertEquals(listOf<String?>(untagged.id, note.id), ids(RelayTopNavFilter(home), notes))
        }

    @Test
    fun aListOfPeopleWithNoRelayListIsLookedForOnTheGivenFallback() =
        runTest {
            val note = alice.sign(TextNoteEvent.build("hi", createdAt = 100))
            val access = FakeRelayAccess()
            access.publish(home, note)
            val loader = HomeFeedLoader(access, timeoutMs = 1)

            val loaded = loader.load(AuthorsByOutboxTopNavFilter(setOf(alice.pubKey), MutableStateFlow(emptySet()), setOf(home)), loader.hiddenUsers(me.pubKey, null), 10)

            assertEquals(listOf<String?>(note.id), loaded.threads.map { it.event?.id })
        }
}
