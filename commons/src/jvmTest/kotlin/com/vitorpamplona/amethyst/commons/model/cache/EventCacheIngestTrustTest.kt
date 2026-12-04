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
package com.vitorpamplona.amethyst.commons.model.cache

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.quartz.experimental.edits.TextNoteModificationEvent
import com.vitorpamplona.quartz.experimental.nipsOnNostr.NipTextEvent
import com.vitorpamplona.quartz.experimental.pressstr.issue.MagazineIssueEvent
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelCreateEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelMetadataEvent
import com.vitorpamplona.quartz.nip54Wiki.WikiArticleEvent
import com.vitorpamplona.quartz.nipA3PaymentTargets.PaymentTargetsEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * What an event whose signature does not check out may change in the cache: nothing. It must not
 * feed the anti-spam filter, create channels, credit relays, or make the cache send anything back.
 */
class EventCacheIngestTrustTest {
    private val alice = NostrSignerSync(KeyPair())
    private val bob = NostrSignerSync(KeyPair())
    private val relay = NormalizedRelayUrl("wss://attacker.example.com/")

    private val longText = "This is a long article body that goes well past the sixty characters the anti-spam filter skips."

    private fun randomHex() = Random.nextBytes(32).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    /** A copy of [event] that claims its author and content but carries a made-up id and signature. */
    private fun <T : Event> forge(
        event: T,
        createdAt: Long = event.createdAt,
        pubKey: String = event.pubKey,
    ): T = EventFactory.create(randomHex(), pubKey, createdAt, event.kind, event.tags, event.content, randomHex() + randomHex())

    @Test
    fun forgedCopiesDoNotGetTheRealArticleDroppedAsSpam() {
        val builders: List<(Long) -> Event> =
            listOf(
                { at -> alice.sign<LongFormContentEvent>(at, LongFormContentEvent.KIND, arrayOf(arrayOf("d", "post")), longText) },
                { at -> alice.sign<WikiArticleEvent>(at, WikiArticleEvent.KIND, arrayOf(arrayOf("d", "topic")), longText) },
                { at -> alice.sign<NipTextEvent>(at, NipTextEvent.KIND, arrayOf(arrayOf("d", "nip")), longText) },
                { at -> alice.sign<PaymentTargetsEvent>(at, PaymentTargetsEvent.KIND, arrayOf(arrayOf("d", "")), longText) },
            )

        builders.forEach { build ->
            val cache = EventCache()
            val real = build(1_000)
            // Unsigned copies under made-up keys, newer, so relays send them first.
            repeat(6) { cache.justConsume(forge(real, createdAt = 2_000L + it, pubKey = randomHex()), relay, false) }
            cache.justConsume(real, relay, false)

            val note = cache.getAddressableNoteIfExists((real as AddressableEvent).address())
            assertEquals(real.id, note?.event?.id, "kind ${real.kind}: the real version was dropped")
        }
    }

    @Test
    fun aSignedCloneByAnotherAuthorDoesNotDropTheOriginal() {
        val cache = EventCache()
        val original = alice.sign<TextNoteEvent>(1_000, TextNoteEvent.KIND, emptyArray(), longText)
        val clone = bob.sign<TextNoteEvent>(1_001, TextNoteEvent.KIND, emptyArray(), longText)

        cache.justConsume(clone, relay, false)
        cache.justConsume(original, relay, false)

        assertNotNull(cache.getNoteIfExists(original.id)?.event, "the original was dropped as the clone's duplicate")
        assertTrue(
            cache.antiSpam.spamMessages
                .snapshot()
                .values
                .none { it.pubkeyHex == alice.pubKey },
        )
    }

    @Test
    fun unsignedChannelEventsCreateNoChannel() {
        val cache = EventCache()
        val channelId = randomHex()
        val metadata = alice.sign<ChannelMetadataEvent>(1_000, ChannelMetadataEvent.KIND, arrayOf(arrayOf("e", channelId)), "{\"name\":\"x\"}")
        cache.justConsume(forge(metadata), relay, false)
        assertNull(cache.getPublicChatChannelIfExists(channelId), "a forged kind 41 created a channel")

        val create = alice.sign<ChannelCreateEvent>(1_000, ChannelCreateEvent.KIND, emptyArray(), "{\"name\":\"x\"}")
        val forgedCreate = forge(create)
        cache.justConsume(forgedCreate, relay, false)
        assertNull(cache.getPublicChatChannelIfExists(forgedCreate.id), "a forged kind 40 created a channel")
    }

    @Test
    fun forgedEventsCreditNoRelay() {
        val target = alice.sign<TextNoteEvent>(500, TextNoteEvent.KIND, emptyArray(), "target")
        val events: List<Event> =
            listOf(
                alice.sign<TextNoteEvent>(1_000, TextNoteEvent.KIND, emptyArray(), "hello"),
                alice.sign<RepostEvent>(1_000, RepostEvent.KIND, arrayOf(arrayOf("e", target.id), arrayOf("p", target.pubKey)), ""),
                alice.sign<DeletionRequestEvent>(1_000, DeletionRequestEvent.KIND, arrayOf(arrayOf("e", randomHex())), ""),
                alice.sign<TextNoteModificationEvent>(1_000, TextNoteModificationEvent.KIND, arrayOf(arrayOf("e", target.id)), "edited"),
                alice.sign<LongFormContentEvent>(1_000, LongFormContentEvent.KIND, arrayOf(arrayOf("d", "x")), "body"),
                alice.sign<PaymentTargetsEvent>(1_000, PaymentTargetsEvent.KIND, arrayOf(arrayOf("d", "")), ""),
            )

        events.forEach { real ->
            val cache = EventCache()
            val forged = forge(real)
            cache.justConsume(forged, relay, false)

            val used = cache.getUserIfExists(alice.pubKey)?.relayStateOrNull()?.allOrNull()
            assertFalse(used?.contains(relay) == true, "kind ${real.kind}: a forged event credited the relay to its claimed author")
            assertFalse(cache.getNoteIfExists(forged.id)?.hasRelay(relay) == true, "kind ${real.kind}: a forged event marked its note as seen on the relay")
            if (forged is AddressableEvent) {
                assertFalse(cache.getAddressableNoteIfExists(forged.address())?.hasRelay(relay) == true, "kind ${real.kind}: seen on relay")
            }
        }
    }

    @Test
    fun redeliveredSignedEventsStillCreditTheRelay() {
        val cache = EventCache()
        val note = alice.sign<TextNoteEvent>(1_000, TextNoteEvent.KIND, emptyArray(), "hello")
        cache.justConsume(note, null, false)
        cache.justConsume(note, relay, false)

        assertTrue(cache.getNoteIfExists(note.id)!!.hasRelay(relay))
        assertTrue(
            cache
                .getUserIfExists(alice.pubKey)!!
                .relayStateOrNull()!!
                .allOrNull()!!
                .contains(relay),
        )
    }

    @Test
    fun aForgedOlderVersionGetsNothingSentBack() {
        val cache = EventCache()
        val newer = alice.sign<LongFormContentEvent>(2_000, LongFormContentEvent.KIND, arrayOf(arrayOf("d", "post")), "v2")
        val older = alice.sign<LongFormContentEvent>(1_000, LongFormContentEvent.KIND, arrayOf(arrayOf("d", "post")), "v1")
        cache.justConsume(newer, null, true)

        val sent = mutableListOf<Event>()
        cache.justConsume(forge(older), relay, false) { event, _ -> sent.add(event) }
        assertTrue(sent.isEmpty(), "a forged event made the cache publish to its relay")

        cache.justConsume(older, relay, false) { event, _ -> sent.add(event) }
        assertEquals(listOf<Event>(newer), sent)
    }

    @Test
    fun aForgedCopyOfADeletedEventGetsNothingSentBack() {
        val cache = EventCache()
        val deleted = alice.sign<TextNoteEvent>(1_000, TextNoteEvent.KIND, emptyArray(), "oops")
        val deletion = alice.sign<DeletionRequestEvent>(2_000, DeletionRequestEvent.KIND, arrayOf(arrayOf("e", deleted.id)), "")
        cache.justConsume(deletion, null, true)

        val sent = mutableListOf<Event>()
        val forged: TextNoteEvent = EventFactory.create(deleted.id, deleted.pubKey, deleted.createdAt, deleted.kind, deleted.tags, "different", randomHex() + randomHex())
        cache.justConsume(forged, relay, false) { event, _ -> sent.add(event) }
        assertTrue(sent.isEmpty(), "a forged event made the cache publish to its relay")

        cache.justConsume(deleted, relay, false) { event, _ -> sent.add(event) }
        assertEquals(listOf<Event>(deletion), sent)
    }

    @Test
    fun aHintedAuthorCannotDeleteAPlaceholderNote() {
        val cache = EventCache()
        val missingId = randomHex()
        // A tag names bob as the author of a note the cache has not loaded yet.
        val placeholder = cache.checkGetOrCreateNote(ETag(missingId, null, bob.pubKey))!!
        val reply = alice.sign<TextNoteEvent>(1_000, TextNoteEvent.KIND, arrayOf(arrayOf("e", missingId, "", "root")), "reply")
        cache.justConsume(reply, null, false)
        assertEquals(bob.pubKey, placeholder.author?.pubkeyHex)

        val deletion = bob.sign<DeletionRequestEvent>(2_000, DeletionRequestEvent.KIND, arrayOf(arrayOf("e", missingId)), "")
        cache.justConsume(deletion, null, false)

        assertSame(placeholder, cache.getNoteIfExists(missingId), "the hinted author's kind 5 removed the placeholder")
        assertTrue(placeholder.replies.any { it.idHex == reply.id })
    }

    @Test
    fun anAddressDeletionRemovesEveryVersion() {
        val cache = EventCache()
        val v1 = alice.sign<LongFormContentEvent>(1_000, LongFormContentEvent.KIND, arrayOf(arrayOf("d", "post")), "v1")
        val v2 = alice.sign<LongFormContentEvent>(2_000, LongFormContentEvent.KIND, arrayOf(arrayOf("d", "post")), "v2")
        cache.justConsume(v1, null, false)
        cache.justConsume(v2, null, false)
        assertNotNull(cache.getNoteIfExists(v1.id)?.event)

        val deletion = alice.sign<DeletionRequestEvent>(3_000, DeletionRequestEvent.KIND, arrayOf(arrayOf("a", v1.addressTag())), "")
        cache.justConsume(deletion, null, false)

        assertNull(cache.getNoteIfExists(v1.id)?.event)
        assertNull(cache.getNoteIfExists(v2.id)?.event)
        assertNull(cache.getAddressableNoteIfExists(v1.address())?.event)
    }

    @Test
    fun aFuturePublishedAtDoesNotPinAnArticle() {
        val cache = EventCache()
        val article =
            alice.sign<MagazineIssueEvent>(
                1_000,
                MagazineIssueEvent.KIND,
                arrayOf(arrayOf("d", "issue"), arrayOf("published_at", "4102444800")),
                "body",
            )
        cache.justConsume(article, null, false)
        val note = cache.getAddressableNoteIfExists(article.address()) as AddressableNote
        assertEquals(1_000L, note.createdAt())
    }
}
